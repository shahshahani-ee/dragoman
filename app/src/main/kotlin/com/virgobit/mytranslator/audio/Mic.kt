package com.virgobit.mytranslator.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException

/** Rate of all audio in the app, mono: what the recognizer hears. */
const val SAMPLE_RATE = 16_000

/** Where a recording comes from; tests give a file instead of the microphone. */
interface Mic {
    fun start()

    fun stop()

    /** Fills [block], waiting for the audio. */
    fun read(block: ShortArray)

    fun release()
}

/** Needs the permission to record. [onSilenced] hears when Android gives the microphone to another app, such as a call. */
class PhoneMic(private val onSilenced: (Boolean) -> Unit) : Mic {
    private val record = open()
    private val watcher: AudioManager.AudioRecordingCallback? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watch() else null

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        val smallest = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // two seconds, so that nothing is lost when the phone is busy
        val bytes = maxOf(smallest, SAMPLE_RATE * 2 * Short.SIZE_BYTES)
        val record =
            try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bytes)
            } catch (e: IllegalArgumentException) {
                throw IOException("microphone", e)
            }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("microphone not available")
        }
        return record
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun watch(): AudioManager.AudioRecordingCallback {
        val callback =
            object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                    onSilenced(configs.any { it.clientAudioSessionId == record.audioSessionId && it.isClientSilenced })
                }
            }
        record.registerAudioRecordingCallback(Runnable::run, callback)
        return callback
    }

    override fun start() {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("microphone did not start")
    }

    override fun stop() = record.stop()

    override fun read(block: ShortArray) {
        var at = 0
        while (at < block.size) {
            val n = record.read(block, at, block.size - at)
            if (n <= 0) throw IOException("microphone read: $n")
            at += n
        }
    }

    override fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watcher?.let(record::unregisterAudioRecordingCallback)
        record.release()
    }
}
