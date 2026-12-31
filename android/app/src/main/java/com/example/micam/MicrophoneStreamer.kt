package com.example.micam

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

class MicrophoneStreamer(private val socket: SSLSocket, private val started: () -> Unit, private val finished: (String?) -> Unit) {
    private val gate = Any()
    @Volatile private var running = true
    private var recorder: AudioRecord? = null
    fun stop() {
        running = false
        synchronized(gate) { try { recorder?.stop() } catch (_: Exception) {} }
    }
    @SuppressLint("MissingPermission")
    fun start() {
        thread(name = "MiCam microphone") {
            var sentStart = false
            var error: String? = null
            try {
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(min > 0)
                val r = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 1280))
                synchronized(gate) {
                    if (!running) { r.release(); return@thread }
                    recorder = r
                    check(r.state == AudioRecord.STATE_INITIALIZED)
                    r.startRecording()
                    check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                }
                if (running) {
                    sendSessionMessage(socket, JSONObject().put("type", "mic-start").put("rate", 16000).put("channels", 1).put("format", "s16le"))
                    sentStart = true; started()
                    val buffer = ByteArray(640)
                    while (running) {
                        val n = r.read(buffer, 0, buffer.size)
                        if (!running) break
                        if (n == 0) continue
                        check(n > 0 && n % 2 == 0)
                        sendSessionMessage(socket, JSONObject().put("type", "pcm").put("data", Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP)))
                    }
                }
            } catch (_: IOException) {
                if (running) {
                    error = "Microphone connection failed"
                    runCatching { socket.close() }
                }
            } catch (_: Exception) {
                if (running) error = "Phone microphone unavailable"
            } finally {
                running = false
                synchronized(gate) {
                    try { recorder?.stop() } catch (_: Exception) {}
                    runCatching { recorder?.release() }; recorder = null
                }
                if (sentStart) { try { sendSessionMessage(socket, JSONObject().put("type", "mic-stop")) } catch (_: Exception) {} }
                finished(error)
            }
        }
    }
}

internal fun sendSessionMessage(socket: SSLSocket, message: JSONObject) {
    val bytes = (message.toString() + "\n").toByteArray(Charsets.UTF_8)
    synchronized(socket) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }
}
