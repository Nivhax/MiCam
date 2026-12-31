package com.example.micam
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
class MainActivity : AppCompatActivity() {
    private val lock = Any()
    private var epoch = 0
    private var socket: SSLSocket? = null
    private lateinit var status: TextView
    private lateinit var code: EditText
    private var paired = false
    private var mic: MicrophoneStreamer? = null
    private lateinit var micState: TextView
    private lateinit var micButton: Button
    private var speaker: SpeakerReceiver? = null
    private var speakerOn = false
    private lateinit var speakerButton: Button
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        layout.addView(TextView(this).apply { text = "MiCam - local pairing prototype"; textSize = 24f })
        status = TextView(this).apply { text = "Disconnected"; textSize = 18f }
        layout.addView(status)
        layout.addView(TextView(this).apply { text = "Paste the one-use code from the Windows app. Share it only over a trusted channel." })
        code = EditText(this).apply { hint = "MiCam1:..."; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; minLines = 4; maxLines = 6 }
        layout.addView(code, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layout.addView(Button(this).apply { text = "Connect"; setOnClickListener { requestPair(code.text.toString().trim()) } })
        layout.addView(Button(this).apply { text = "Disconnect"; setOnClickListener { disconnect() } })
        micState = TextView(this).apply { text = "Microphone OFF" }; layout.addView(micState)
        micButton = Button(this).apply { text = "Microphone ON"; isEnabled = false; setOnClickListener { toggleMicrophone() } }; layout.addView(micButton); speakerButton = Button(this).apply { text = "Speaker ON"; isEnabled = false; setOnClickListener { speakerOn = !speakerOn; speaker?.setEnabled(speakerOn); speakerButton.text = if (speakerOn) "Speaker OFF" else "Speaker ON" } }; layout.addView(speakerButton)
        layout.addView(TextView(this).apply { text = "Experimental microphone and speaker streaming. Camera, QR scanning and reconnect are not implemented yet." })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
    private fun resetMicrophone() {
        paired = false; mic?.stop(); mic = null; speakerOn = false; speaker?.close(); speaker = null; speakerButton.text = "Speaker ON"; speakerButton.isEnabled = false
        micState.text = "Microphone OFF"; micButton.text = "Microphone ON"; micButton.isEnabled = false
    }
    private fun toggleMicrophone() {
        if (mic != null) { mic?.stop(); micState.text = "Stopping microphone..."; micButton.isEnabled = false; return }
        if (!paired) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 101); return
        }
        startMicrophone()
    }
    private fun startMicrophone() {
        if (!paired || mic != null) return
        val active = synchronized(lock) { socket } ?: return
        lateinit var stream: MicrophoneStreamer
        stream = MicrophoneStreamer(active, { runOnUiThread { if (mic === stream && paired && micButton.isEnabled) micState.text = "Microphone ON" } }) { error -> runOnUiThread {
            if (mic === stream) {
                mic = null; micState.text = error ?: "Microphone OFF"
                micButton.text = "Microphone ON"; micButton.isEnabled = paired
            }
        } }
        mic = stream; micState.text = "Microphone ON (starting)"; micButton.text = "Microphone OFF"
        stream.start()
    }
    private fun report(id: Int, value: String) { runOnUiThread { if (synchronized(lock) { id == epoch }) status.text = value } }
    private fun disconnect() {
        resetMicrophone()
        val old = synchronized(lock) { epoch++; val s = socket; socket = null; s }
        try { old?.close() } catch (_: Exception) {}
        status.text = "Disconnected"
    }
    override fun onStop() { disconnect(); super.onStop() }
    private fun privateIp(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } }) return false
        val n = parts.map { it.toInt() }
        return n.all { it in 0..255 } && (n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) || (n[0] == 169 && n[1] == 254))
    }
    private var pendingCode: String? = null
    private fun requestPair(raw: String) {
        if (android.os.Build.VERSION.SDK_INT >= 37 && checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingCode = raw
            requestPermissions(arrayOf("android.permission.ACCESS_LOCAL_NETWORK"), 100)
        } else connect(raw)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) { if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && paired) startMicrophone() else micState.text = "Microphone unavailable"; return }
        if (requestCode == 100) {
            val raw = pendingCode; pendingCode = null
            if (raw != null && grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) connect(raw)
            else status.text = "Local network permission is needed to pair"
        }
    }
    private fun connect(raw: String) {
        disconnect()
        val id = synchronized(lock) { epoch }
        status.text = "Connecting..."
        thread(name = "MiCam pairing") {
            var s: SSLSocket? = null
            try {
                require(raw.startsWith("MiCam1:") && raw.length <= 3000)
                val data = JSONObject(String(Base64.decode(raw.substring(7), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8))
                val host = data.getString("host"); val port = data.getInt("port"); val pin = data.getString("fp"); val secret = data.getString("secret")
                require(privateIp(host) && port in 1..65535 && pin.matches(Regex("[0-9a-f]{64}")) && secret.matches(Regex("[0-9a-f]{64}")))
                // Windows enforces expiry using the clock that issued the code.
                val expected = pin.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val trust = object : X509TrustManager {
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) { throw CertificateException("Not a client") }
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                        val cert = chain?.firstOrNull() ?: throw CertificateException("No certificate")
                        val actual = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
                        if (!MessageDigest.isEqual(expected, actual)) throw CertificateException("Pin mismatch")
                    }
                }
                val context = SSLContext.getInstance("TLS"); context.init(null, arrayOf(trust), null)
                val current = context.socketFactory.createSocket() as SSLSocket
                s = current
                synchronized(lock) { if (id != epoch) { current.close(); return@thread }; socket = current }
                current.tcpNoDelay = true
                current.keepAlive = true
                current.connect(InetSocketAddress(host, port), 10000)
                current.soTimeout = 10000
                current.startHandshake()
                current.soTimeout = 70000
                val request = JSONObject().put("type", "pair").put("secret", secret).put("name", "Android device").toString() + "\n"
                current.outputStream.write(request.toByteArray(Charsets.UTF_8)); current.outputStream.flush()
                report(id, "Waiting for approval on Windows")
                val receiver = SpeakerReceiver(); val reader = current.inputStream.bufferedReader(Charsets.UTF_8)
                require(JSONObject(reader.readLine() ?: "").optString("type") == "approved")
                current.soTimeout = 0; runOnUiThread { if (synchronized(lock) { id == epoch && socket === current }) { paired = true; speaker = receiver; speakerButton.isEnabled = true; micButton.isEnabled = true; status.text = "Paired" } }
                while (true) { val line = StringBuilder(); while (true) { val c = reader.read(); if (c < 0) throw java.io.EOFException(); if (c == 10) break; require(line.length < 4096); line.append(c.toChar()) }; receiver.accept(line.toString()) }
                report(id, "Disconnected")
            } catch (_: java.net.SocketTimeoutException) {
                report(id, "Connection timed out. Check the selected Windows network, firewall, and approval prompt.")
            } catch (_: java.net.ConnectException) {
                report(id, "Could not reach MiCam. Check the selected Windows network and create a new code.")
            } catch (_: Exception) {
                report(id, "Session ended. Create a new Windows pairing code to connect.")
            }
            finally { try { s?.close() } catch (_: Exception) {}; synchronized(lock) { if (id == epoch) socket = null }; runOnUiThread { if (synchronized(lock) { id == epoch }) resetMicrophone() } }
        }
    }
}
