package com.example.micam

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.util.Base64
import org.json.JSONObject

class SpeakerReceiver(private val onPlaybackError: () -> Unit) {
    private var enabled = false
    private var active = false
    private var track: AudioTrack? = null

    @Synchronized
    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) releaseTrack()
    }

    @Synchronized
    fun close() {
        enabled = false
        active = false
        releaseTrack()
    }

    private fun releaseTrack() {
        val output = track ?: return
        track = null
        runCatching { output.pause() }
        runCatching { output.flush() }
        runCatching { output.release() }
    }

    @Synchronized
    fun accept(line: String) {
        require(line.length <= 4096)
        val message = JSONObject(line)
        when (message.getString("type")) {
            "speaker-start" -> {
                require(message.getInt("rate") == SAMPLE_RATE && message.getInt("channels") == 1 &&
                    message.getString("format") == "s16le")
                active = true
                releaseTrack()
            }
            "speaker-stop" -> {
                active = false
                releaseTrack()
            }
            "speaker-pcm" -> {
                val encoded = message.getString("data")
                require(encoded.length in 4..3072)
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                require(bytes.size in 2..2048 && bytes.size % 2 == 0)
                if (enabled && active) play(bytes)
            }
            else -> throw IllegalArgumentException("Unexpected media message")
        }
    }

    private fun play(bytes: ByteArray) {
        try {
            val initial = track == null
            val output = track ?: createTrack()
            // Drop samples that do not fit. Waiting here builds up old audio on the network thread.
            check(output.write(bytes, 0, bytes.size, AudioTrack.WRITE_NON_BLOCKING) >= 0)
            if (initial) output.play()
        } catch (_: Exception) {
            enabled = false
            releaseTrack()
            onPlaybackError()
        }
    }

    private fun createTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        require(minimum > 0)
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val builder = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimum, SAMPLE_RATE * 2 * 40 / 1000))
        if (Build.VERSION.SDK_INT >= 26) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val output = builder.build()
        track = output
        check(output.state == AudioTrack.STATE_INITIALIZED)
        if (Build.VERSION.SDK_INT >= 31) {
            output.startThresholdInFrames = minOf(output.bufferSizeInFrames, SAMPLE_RATE * 32 / 1000)
        }
        return output
    }

    private companion object {
        const val SAMPLE_RATE = 16000
    }
}
