package com.beamprompter.recording

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer

internal const val SAMPLE_RATE = 16_000

/** Both streams share a stop request but can take different times to open. */
internal class AudioTiming(videoDurationUs: Long, microphoneDurationUs: Long) {
    private val offsetUs = videoDurationUs - microphoneDurationUs
    val skipBytes = (-offsetUs).coerceAtLeast(0) * SAMPLE_RATE / 1_000_000 * 2
    fun presentationUs(sample: Long) = offsetUs.coerceAtLeast(0) + sample * 1_000_000 / SAMPLE_RATE
}

/**
 * CameraX records video only. Interleave its compressed frames with AAC encoded from the
 * very same PCM heard by the recognizer. No screen pixels or second microphone are involved.
 */
internal fun writeMovie(video: File, pcm: File, soundDurationUs: Long, destination: FileDescriptor) {
    val source = MediaExtractor()
    try {
        source.setDataSource(video.absolutePath)
        val index = (0 until source.trackCount).first {
            source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        }
        source.selectTrack(index)
        val format = source.getTrackFormat(index)
        val durationUs = format.getLong(MediaFormat.KEY_DURATION)
        val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        val movie = MediaMuxer(destination, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            movie.setOrientationHint(rotation)
            val videoTrack = movie.addTrack(format)
            val frame = ByteBuffer.allocateDirect(
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                else 4 * 1024 * 1024
            )
            val info = MediaCodec.BufferInfo()
            val firstVideoTime = source.sampleTime
            fun writeFramesUntil(untilUs: Long) {
                while (source.sampleTime >= 0 && source.sampleTime - firstVideoTime <= untilUs) {
                    val size = source.readSampleData(frame, 0)
                    check(size > 0) { "Could not read the recorded video." }
                    val sync = source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, size, source.sampleTime - firstVideoTime, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    movie.writeSampleData(videoTrack, frame, info)
                    frame.clear()
                    source.advance()
                }
            }

            // The mic and camera can take different times to open. Their common stop time
            // and the video duration tell us how much leading audio to trim or delay.
            val timing = AudioTiming(durationUs, soundDurationUs)
            var audioTrack = -1
            encodeAudio(pcm, timing, onFormat = {
                audioTrack = movie.addTrack(it)
                movie.start()
            }) { bytes, audio ->
                writeFramesUntil(audio.presentationTimeUs)
                movie.writeSampleData(audioTrack, bytes, audio)
            }
            writeFramesUntil(Long.MAX_VALUE)
            movie.stop()
        } finally {
            movie.release()
        }
    } finally {
        source.release()
    }
}

private fun encodeAudio(
    pcm: File,
    timing: AudioTiming,
    onFormat: (MediaFormat) -> Unit,
    onFrame: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
) {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 64000)
    }
    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    try {
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        pcm.inputStream().channel.use { input ->
            val trim = timing.skipBytes
            check(trim < input.size()) { "No microphone samples recorded." }
            input.position(trim)
            val info = MediaCodec.BufferInfo()
            var samples = 0L
            var ended = false
            var idle = 0
            while (true) {
                if (!ended) {
                    val slot = encoder.dequeueInputBuffer(5_000)
                    if (slot >= 0) {
                        val bytes = input.read(checkNotNull(encoder.getInputBuffer(slot)))
                        ended = bytes < 0
                        val timestamp = timing.presentationUs(samples)
                        encoder.queueInputBuffer(slot, 0, maxOf(0, bytes), timestamp,
                            if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        samples += maxOf(0, bytes) / 2
                        idle = 0
                    }
                }
                val out = encoder.dequeueOutputBuffer(info, 5_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onFormat(encoder.outputFormat)
                    out >= 0 -> {
                        // Some AAC encoders emit a priming frame before time zero.
                        if (info.size > 0 && info.presentationTimeUs >= 0 &&
                            info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            onFrame(checkNotNull(encoder.getOutputBuffer(out)), info)
                        }
                        encoder.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        idle = 0
                    }
                    else -> check(++idle < 1000) { "Audio encoder timed out." }
                }
            }
        }
        encoder.stop()
    } finally {
        encoder.release()
    }
}
