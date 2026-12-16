package com.beamprompter.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.beamprompter.engine.MicDevices.Companion.isBluetooth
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

data class SpeechUpdate(
    val text: String,
    val isEndpoint: Boolean,
    val rmsLevel: Float,
    /** Decoding time divided by audio time. Below 1.0 means the model keeps up with speech. */
    val realTimeFactor: Float
)

/** Which microphone to record from and how Android should process it. */
data class MicSelection(val device: AudioDeviceInfo?, val audioSource: Int)

/**
 * Streams 16 kHz mono audio from the chosen microphone into a streaming transducer running fully
 * on-device through sherpa-onnx.
 *
 * Each listening session runs in its own coroutine and only ever stops itself, so stopping and
 * immediately restarting (for example when switching sync modes) can't cancel the new session.
 */
class OfflineSpeechEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionLock = Mutex()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile private var recognizer: OnlineRecognizer? = null
    @Volatile private var recordingJob: Job? = null
    @Volatile private var recognitionJob: Job? = null

    var loaded: ModelLocation? = null
        private set

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SAMPLES = 1600 // 100 ms
        private const val NUM_THREADS = 4 // the four fastest cores on the Snapdragon 8 Gen 1

        // Nemotron 3.5 adds the detected language, like <en-US>, to its text.
        private val LANGUAGE_TAG = Regex("<[^>]*>")
    }

    /** Loads [location], replacing any model loaded before. */
    suspend fun load(location: ModelLocation): Result<ModelLocation> = withContext(Dispatchers.IO) {
        runCatching {
            if (loaded == location && recognizer != null) return@runCatching location

            // A model finishing its download must not cancel a fixed-speed camera take.
            recognitionJob?.cancelAndJoin()
            recognizer?.release()
            recognizer = null
            loaded = null

            val (prefix, assets) = when (location) {
                is ModelLocation.Bundled -> "model" to context.assets
                is ModelLocation.Downloaded -> location.dir.absolutePath to null
            }
            val config = OnlineRecognizerConfig(
                // The feature settings of NeMo models (Nemotron) are read from the model itself.
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "$prefix/encoder.onnx",
                        decoder = "$prefix/decoder.onnx",
                        joiner = "$prefix/joiner.onnx"
                    ),
                    tokens = "$prefix/tokens.txt",
                    numThreads = NUM_THREADS,
                    debug = false,
                    provider = "cpu",
                    modelType = location.modelType
                ),
                decodingMethod = "greedy_search",
                enableEndpoint = true,
                endpointConfig = EndpointConfig(
                    rule1 = EndpointRule(false, 2.4f, 0.0f),
                    rule2 = EndpointRule(true, 1.0f, 0.0f), // close an utterance after a 1 s pause
                    rule3 = EndpointRule(false, 0.0f, 20.0f)
                )
            )

            recognizer = OnlineRecognizer(assetManager = assets, config = config)
            loaded = location
            location
        }
    }

    val isReady: Boolean get() = recognizer != null

    /**
     * Recognizes speech from [mic] and reports the running transcript. [language] is a hint for
     * models that take one (Nemotron 3.5); null lets the model detect it.
     */
    fun startListening(
        mic: MicSelection,
        language: String?,
        recordAudio: ((ShortArray) -> Unit)? = null,
        onUpdate: (SpeechUpdate) -> Unit,
        onError: (String) -> Unit
    ) {
        val activeRecognizer = recognizer ?: run {
            onError("The speech model isn't loaded yet.")
            return
        }
        launchSession(mic, activeRecognizer, language, onUpdate, onError, recordAudio)
    }

    /** Used by the mic test and by fixed-speed filming, neither of which needs a speech model. */
    fun captureMicrophone(
        mic: MicSelection,
        onLevel: (Float) -> Unit,
        onError: (String) -> Unit,
        recordAudio: ((ShortArray) -> Unit)? = null
    ) {
        launchSession(mic, null, null, { onLevel(it.rmsLevel) }, onError, recordAudio)
    }

    private fun launchSession(
        mic: MicSelection,
        activeRecognizer: OnlineRecognizer?,
        language: String?,
        onUpdate: (SpeechUpdate) -> Unit,
        onError: (String) -> Unit,
        recordAudio: ((ShortArray) -> Unit)?
    ) {
        val previous = recordingJob
        recordingJob = scope.launch(Dispatchers.IO) {
            // Wait for any earlier session to release the microphone first.
            previous?.cancelAndJoin()
            sessionLock.withLock {
                runSession(mic, activeRecognizer, language, onUpdate, onError, recordAudio)
            }
        }
        if (activeRecognizer != null) recognitionJob = recordingJob
    }

    @SuppressLint("MissingPermission")
    private suspend fun runSession(
        mic: MicSelection,
        activeRecognizer: OnlineRecognizer?,
        language: String?,
        onUpdate: (SpeechUpdate) -> Unit,
        onError: (String) -> Unit,
        recordAudio: ((ShortArray) -> Unit)?
    ) = withContext(Dispatchers.IO) {
        val bluetooth = mic.device?.isBluetooth() == true
        if (bluetooth) routeBluetooth(mic.device!!)

        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val audioRecord = try {
            AudioRecord(
                // Bluetooth headset mics only carry audio on the call path.
                if (bluetooth) MediaRecorder.AudioSource.VOICE_COMMUNICATION else mic.audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBufferBytes, CHUNK_SAMPLES * 2 * 8)
            )
        } catch (e: Exception) {
            if (bluetooth) unrouteBluetooth()
            onError("Couldn't open the microphone: ${e.message}")
            return@withContext
        }
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            if (bluetooth) unrouteBluetooth()
            onError("Couldn't open the microphone. Try another one in Settings → Microphone.")
            return@withContext
        }
        mic.device?.let { audioRecord.setPreferredDevice(it) }

        val stream = activeRecognizer?.createStream()
        if (stream != null && language != null) runCatching { stream.setOption("language", language) }
        val floatBuffer = FloatArray(CHUNK_SAMPLES)
        var lastText = ""
        var rtf = 0f

        try {
            audioRecord.startRecording()
            check(audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone unavailable." }
            // A slow recognition model must never cause gaps in the saved audio. Capture continuously
            // on a separate coroutine and bound only the backlog waiting for speech recognition.
            consumeMicrophone(audioRecord, recordAudio) { shortBuffer ->
                val read = shortBuffer.size

                var sumSq = 0.0
                for (i in 0 until read) {
                    val s = shortBuffer[i] / 32768.0f
                    floatBuffer[i] = s
                    sumSq += s * s
                }
                val rms = (sqrt(sumSq / read).toFloat() * 4.5f).coerceIn(0f, 1f)

                if (activeRecognizer == null || stream == null) {
                    onUpdate(SpeechUpdate("", false, rms, 0f))
                    return@consumeMicrophone
                }
                val samples = if (read == floatBuffer.size) floatBuffer else floatBuffer.copyOf(read)

                val started = SystemClock.elapsedRealtimeNanos()
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (activeRecognizer.isReady(stream)) activeRecognizer.decode(stream)
                val text = activeRecognizer.getResult(stream).text.replace(LANGUAGE_TAG, " ").trim()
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
            stream?.release()
            if (bluetooth) unrouteBluetooth()
        }
    }

    private suspend fun consumeMicrophone(
        microphone: AudioRecord,
        recordAudio: ((ShortArray) -> Unit)?,
        decode: (ShortArray) -> Unit
    ) = coroutineScope {
        val queue = Channel<ShortArray>(20, BufferOverflow.DROP_OLDEST)
        launch(Dispatchers.IO) {
            try {
                while (isActive) {
                    val buffer = ShortArray(CHUNK_SAMPLES)
                    val read = microphone.read(buffer, 0, buffer.size)
                    if (!isActive) break
                    check(read > 0) { "The microphone stopped responding." }
                    val samples = if (read == buffer.size) buffer else buffer.copyOf(read)
                    recordAudio?.invoke(samples)
                    queue.trySend(samples)
                }
            } finally {
                queue.close()
            }
        }
        for (samples in queue) {
            if (!isActive) break
            decode(samples)
        }
    }

    @Suppress("DEPRECATION")
    private fun routeBluetooth(device: AudioDeviceInfo) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val target = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == device.type && it.productName == device.productName
                } ?: audioManager.availableCommunicationDevices.firstOrNull { it.isBluetooth() }
                target?.let { audioManager.setCommunicationDevice(it) }
            } else {
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun unrouteBluetooth() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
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
