package com.beamprompter.recording

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A single take. Owns the temporary camera stream and PCM until CameraX delivers Finalize. */
internal class VideoTake(
    private val context: Context,
    private val onStarted: () -> Unit,
    private val onInterrupted: () -> Unit,
    private val onResult: (String) -> Unit
) {
    private val name = "BeamPrompter-${System.currentTimeMillis()}"
    private val video = File(context.cacheDir, "$name.mp4")
    private val audio = File(context.cacheDir, "$name.pcm")
    private var stream: OutputStream? = null
    private var recording: Recording? = null
    private var firstSampleNs = 0L
    private var stoppedNs = 0L

    fun start(recorder: Recorder) {
        try {
            stream = audio.outputStream().buffered()
            val output = FileOutputOptions.Builder(video).build()
            recording = recorder.prepareRecording(context, output).start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> if (stoppedNs == 0L) onStarted()
                    is VideoRecordEvent.Finalize -> {
                        if (stoppedNs == 0L) onInterrupted()
                        finish(event)
                    }
                }
            }
        } catch (e: Exception) {
            stream?.close()
            cleanUp()
            throw e
        }
    }

    /** Called only by the microphone capture coroutine. */
    @Synchronized
    fun accept(samples: ShortArray) {
        val output = stream ?: return
        if (stoppedNs != 0L) return
        if (firstSampleNs == 0L) {
            firstSampleNs = System.nanoTime() - samples.size * 1_000_000_000L / SAMPLE_RATE
        }
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(samples)
        output.write(bytes.array())
    }

    @Synchronized
    fun stop() {
        if (stoppedNs != 0L) return
        stoppedNs = System.nanoTime()
        recording?.stop()
        recording = null
    }

    private fun finish(event: VideoRecordEvent.Finalize) {
        // Saving continues after the operator leaves the prompter.
        CoroutineScope(Dispatchers.IO).launch {
            val result = runCatching {
                synchronized(this@VideoTake) {
                    stream?.close()
                    stream = null
                }
                check(!event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE) {
                    "Camera stopped (error ${event.error}). Check storage and camera access."
                }
                check(video.length() > 0 && firstSampleNs > 0) { "Take too short or microphone unavailable." }
                saveToGallery()
            }
            cleanUp()
            withContext(Dispatchers.Main) {
                onResult(result.fold(
                    onSuccess = { "Saved $name.mp4 to your gallery." },
                    onFailure = { "Video couldn’t be saved. ${it.message.orEmpty()}" }
                ))
            }
        }
    }

    private fun saveToGallery() {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/BeamPrompter")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "BeamPrompter")
                check(folder.isDirectory || folder.mkdirs()) { "Movies folder is unavailable." }
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(folder, "$name.mp4").absolutePath)
            }
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openFileDescriptor(uri, "rw")).use {
                writeMovie(video, audio, (stoppedNs - firstSampleNs) / 1000, it.fileDescriptor)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                check(resolver.update(uri, values, null, null) > 0)
            }
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }

    private fun cleanUp() {
        video.delete()
        audio.delete()
    }
}
