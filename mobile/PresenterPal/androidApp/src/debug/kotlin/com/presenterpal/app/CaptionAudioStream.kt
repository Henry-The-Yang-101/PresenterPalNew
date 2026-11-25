package com.presenterpal.app

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlin.concurrent.thread

/** A microphone stream owned by the app for the lifetime of a segmented recognition request. */
internal class CaptionAudioStream private constructor(
    private val recorder: AudioRecord,
    val source: ParcelFileDescriptor,
    private val writer: ParcelFileDescriptor,
) {
    @Volatile private var closed = false
    private var started = false

    fun start(onFailure: () -> Unit) {
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        thread(name = "caption-microphone") {
            try {
                val buffer = ByteArray(640) // 20 ms of mono PCM at 16 kHz.
                while (!closed) {
                    val bytes = recorder.read(buffer, 0, buffer.size)
                    check(bytes >= 0) { "Microphone read failed ($bytes)" }
                    var sent = 0
                    while (!closed && sent < bytes) {
                        try {
                            sent += Os.write(writer.fileDescriptor, buffer, sent, bytes - sent)
                        } catch (error: ErrnoException) {
                            if (error.errno != OsConstants.EAGAIN) throw error
                            Thread.sleep(10)
                        }
                    }
                }
            } catch (_: Exception) {
                if (!closed) onFailure()
            } finally {
                releaseWriter()
            }
        }
        started = true
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { source.close() }
        if (!started) releaseWriter()
    }

    private fun releaseWriter() {
        runCatching { recorder.stop() }
        recorder.release()
        runCatching { writer.close() }
    }

    companion object {
        const val SampleRate = 16_000
        const val Encoding = AudioFormat.ENCODING_PCM_16BIT

        @SuppressLint("MissingPermission") // Called after the activity grants RECORD_AUDIO.
        fun open(): CaptionAudioStream {
            val channel = AudioFormat.CHANNEL_IN_MONO
            val minimum = AudioRecord.getMinBufferSize(SampleRate, channel, Encoding)
            check(minimum > 0)
            val recorder = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SampleRate)
                    .setChannelMask(channel).setEncoding(Encoding).build())
                .setBufferSizeInBytes(maxOf(minimum, 3_200))
                .build()
            var pipe: Array<ParcelFileDescriptor>? = null
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                val descriptors = ParcelFileDescriptor.createPipe()
                pipe = descriptors
                // A service that stalls or ignores the supplied audio must not strand the capture thread.
                val fd = descriptors[1].fileDescriptor
                val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
                Os.fcntlInt(fd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
                return CaptionAudioStream(recorder, descriptors[0], descriptors[1])
            } catch (error: Exception) {
                pipe?.forEach { runCatching { it.close() } }
                recorder.release()
                throw error
            }
        }
    }
}
