package com.example.micam
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONObject
class SpeakerReceiver {
    private var enabled = false
    private var active = false
    private var track: AudioTrack? = null
    @Synchronized fun setEnabled(value: Boolean) { enabled = value; if (!value) releaseTrack() }
    @Synchronized fun close() { enabled = false; active = false; releaseTrack() }
    private fun releaseTrack() { try { track?.pause(); track?.flush(); track?.release() } catch (_: Exception) {}; track = null }
    @Synchronized fun accept(line: String) {
        require(line.length <= 4096)
        val msg = JSONObject(line)
        when (msg.getString("type")) {
            "speaker-start" -> { require(msg.getInt("rate") == 16000 && msg.getInt("channels") == 1 && msg.getString("format") == "s16le"); active = true; releaseTrack() }
            "speaker-stop" -> { active = false; releaseTrack() }
            "speaker-pcm" -> {
                val encoded = msg.getString("data")
                require(encoded.length in 4..3072)
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                require(bytes.size in 2..2048 && bytes.size % 2 == 0)
                if (!enabled || !active) return
                if (track == null) {
                    val min = AudioTrack.getMinBufferSize(16000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    require(min > 0)
                    val format = AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
                    val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                    track = AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format).setBufferSizeInBytes(maxOf(min, 4096)).setTransferMode(AudioTrack.MODE_STREAM).build()
                    check(track?.state == AudioTrack.STATE_INITIALIZED)
                    track?.play()
                }
                track?.write(bytes, 0, bytes.size, AudioTrack.WRITE_NON_BLOCKING)
            }
            else -> throw IllegalArgumentException("Unexpected media message")
        }
    }
}
