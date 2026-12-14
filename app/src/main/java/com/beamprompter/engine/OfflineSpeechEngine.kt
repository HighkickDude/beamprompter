package com.beamprompter.engine

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Properties
import kotlin.math.sqrt

data class SpeechUpdate(
    val text: String,
    val isEndpoint: Boolean,
    val rmsLevel: Float,
    /** Decoding time divided by audio time. Below 1.0 means the model keeps up with speech. */
    val realTimeFactor: Float
)

/** Describes the bundled model, from assets/model/model.properties (written by scripts/fetch-deps.sh). */
data class ModelInfo(val label: String, val modelType: String)

/**
 * Streams 16 kHz mono audio from the microphone (or a USB-C / wireless lavalier) into a streaming
 * transducer running fully on-device through sherpa-onnx.
 *
 * Each listening session runs in its own coroutine and only ever stops itself, so stopping and
 * immediately restarting (for example when switching sync modes) can't cancel the new session.
 */
class OfflineSpeechEngine(private val assetManager: AssetManager) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionLock = Mutex()

    @Volatile private var recognizer: OnlineRecognizer? = null
    @Volatile private var recordingJob: Job? = null

    var modelInfo: ModelInfo? = null
        private set

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SAMPLES = 1600 // 100 ms
        private const val MODEL_DIR = "model"
        private const val NUM_THREADS = 4 // the four fastest cores on the Snapdragon 8 Gen 1
    }

    suspend fun initialize(): Result<ModelInfo> = withContext(Dispatchers.IO) {
        runCatching {
            modelInfo?.let { if (recognizer != null) return@runCatching it }

            val props = Properties().apply {
                assetManager.open("$MODEL_DIR/model.properties").use { load(it) }
            }
            val info = ModelInfo(
                label = props.getProperty("label", "Offline speech model"),
                modelType = props.getProperty("modelType", "")
            )

            val config = OnlineRecognizerConfig(
                // The feature settings of NeMo models (Nemotron) are read from the model itself.
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "$MODEL_DIR/encoder.onnx",
                        decoder = "$MODEL_DIR/decoder.onnx",
                        joiner = "$MODEL_DIR/joiner.onnx"
                    ),
                    tokens = "$MODEL_DIR/tokens.txt",
                    numThreads = NUM_THREADS,
                    debug = false,
                    provider = "cpu",
                    modelType = info.modelType
                ),
                decodingMethod = "greedy_search",
                enableEndpoint = true,
                endpointConfig = EndpointConfig(
                    rule1 = EndpointRule(false, 2.4f, 0.0f),
                    rule2 = EndpointRule(true, 1.0f, 0.0f), // close an utterance after a 1 s pause
                    rule3 = EndpointRule(false, 0.0f, 20.0f)
                )
            )

            recognizer = OnlineRecognizer(assetManager = assetManager, config = config)
            modelInfo = info
            info
        }
    }

    val isListening: Boolean get() = recordingJob?.isActive == true

    @SuppressLint("MissingPermission")
    fun startListening(onUpdate: (SpeechUpdate) -> Unit, onError: (String) -> Unit) {
        val activeRecognizer = recognizer ?: run {
            onError("The speech model hasn't finished loading yet.")
            return
        }
        val previous = recordingJob
        recordingJob = scope.launch(Dispatchers.IO) {
            // Wait for any earlier session to release the microphone first.
            previous?.cancelAndJoin()
            sessionLock.withLock {
                runSession(activeRecognizer, onUpdate, onError)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runSession(
        activeRecognizer: OnlineRecognizer,
        onUpdate: (SpeechUpdate) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBufferBytes, CHUNK_SAMPLES * 2 * 8)
            )
        } catch (e: Exception) {
            onError("Couldn't open the microphone: ${e.message}")
            return@withContext
        }
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            onError("Couldn't open the microphone.")
            return@withContext
        }

        val stream = activeRecognizer.createStream()
        val shortBuffer = ShortArray(CHUNK_SAMPLES)
        val floatBuffer = FloatArray(CHUNK_SAMPLES)
        var lastText = ""
        var rtf = 0f

        try {
            audioRecord.startRecording()
            while (isActive) {
                val read = audioRecord.read(shortBuffer, 0, shortBuffer.size)
                if (read <= 0) continue

                var sumSq = 0.0
                for (i in 0 until read) {
                    val s = shortBuffer[i] / 32768.0f
                    floatBuffer[i] = s
                    sumSq += s * s
                }
                val rms = (sqrt(sumSq / read).toFloat() * 4.5f).coerceIn(0f, 1f)
                val samples = if (read == floatBuffer.size) floatBuffer else floatBuffer.copyOf(read)

                val started = SystemClock.elapsedRealtimeNanos()
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (activeRecognizer.isReady(stream)) activeRecognizer.decode(stream)
                val text = activeRecognizer.getResult(stream).text.trim()
                val isEndpoint = activeRecognizer.isEndpoint(stream)

                // Smoothed real-time factor: decode time / audio time.
                val decodeSec = (SystemClock.elapsedRealtimeNanos() - started) / 1e9f
                val chunkRtf = decodeSec / (read.toFloat() / SAMPLE_RATE)
                rtf = if (rtf == 0f) chunkRtf else rtf * 0.9f + chunkRtf * 0.1f

                if (text != lastText || isEndpoint || rms > 0.02f) {
                    onUpdate(SpeechUpdate(text, isEndpoint, rms, rtf))
                    lastText = text
                }
                if (isEndpoint) {
                    activeRecognizer.reset(stream)
                    lastText = ""
                }
            }
        } catch (e: Exception) {
            if (isActive) onError(e.message ?: "Audio capture error")
        } finally {
            runCatching { audioRecord.stop() }
            audioRecord.release()
            stream.release()
        }
    }

    fun stopListening() {
        recordingJob?.cancel()
    }

    /** Stops listening, waits for decoding to finish, then frees the native model. */
    fun release() {
        val job = recordingJob
        val toRelease = recognizer
        recognizer = null
        CoroutineScope(Dispatchers.IO).launch {
            job?.cancelAndJoin()
            toRelease?.release()
            scope.cancel()
        }
    }
}
