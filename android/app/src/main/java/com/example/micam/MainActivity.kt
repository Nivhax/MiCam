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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject
import java.io.BufferedReader
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID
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
    private val scanPairing = registerForActivityResult(ScanContract()) { result ->
        val raw = result.contents
        if (raw != null) {
            if (raw.startsWith("MiCam1:")) requestPair(raw)
            else status.text = "That QR code is not a MiCam pairing code"
        }
    }
    private val settings by lazy { getSharedPreferences("device_settings", MODE_PRIVATE) }
    private val localDeviceId by lazy {
        settings.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            settings.edit().putString("device_id", it).apply()
        }
    }
    private val deviceIdPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private var windowsDeviceId: String? = null
    private var cameraSupported = false
    private var cameraControls = false
    private var cameraQuality = 0
    private var frontCamera = false
    private lateinit var restoreButton: Button
    private var paired = false
    private var mic: MicrophoneStreamer? = null
    private lateinit var micState: TextView
    private lateinit var micButton: Button
    private var speaker: SpeakerReceiver? = null
    private var camera: CameraStreamer? = null
    private lateinit var cameraButton: Button
    private lateinit var flipButton: Button
    private lateinit var cameraState: TextView
    private var speakerOn = false
    private lateinit var speakerButton: Button
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        layout.addView(TextView(this).apply { text = "MiCam - local pairing prototype"; textSize = 24f })
        status = TextView(this).apply { text = "Disconnected"; textSize = 18f }
        layout.addView(status)
        layout.addView(TextView(this).apply { text = "Scan the Windows QR code or enter the six-digit code." })
        code = EditText(this).apply { hint = "Six-digit code or full pairing code"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; minLines = 1; maxLines = 3 }
        layout.addView(code, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layout.addView(Button(this).apply {
            text = "Scan QR code"
            setOnClickListener {
                scanPairing.launch(ScanOptions().setCaptureActivity(QrScanActivity::class.java)
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("Scan the MiCam code on Windows").setBeepEnabled(false))
            }
        })
        layout.addView(Button(this).apply { text = "Connect"; setOnClickListener { requestPair(code.text.toString().trim()) } })
        layout.addView(Button(this).apply { text = "Disconnect"; setOnClickListener { disconnect() } })
        restoreButton = Button(this).apply {
            text = "Restore last settings"
            visibility = android.view.View.GONE
            setOnClickListener { restoreMedia() }
        }
        layout.addView(restoreButton)
        micState = TextView(this).apply { text = "Microphone OFF" }; layout.addView(micState)
        micButton = Button(this).apply { text = "Microphone ON"; isEnabled = false; setOnClickListener { toggleMicrophone() } }; layout.addView(micButton); speakerButton = Button(this).apply { text = "Speaker ON"; isEnabled = false; setOnClickListener { setSpeaker(!speakerOn); saveChoice("speaker", speakerOn) } }; layout.addView(speakerButton)
        cameraState = TextView(this).apply { text = "Camera off" }
        layout.addView(cameraState)
        cameraButton = Button(this).apply {
            text = "Start camera"
            isEnabled = false
            setOnClickListener {
                if (camera != null) { saveChoice("camera", false); stopCameraAfterDrain() }
                else if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) startCamera()
                else requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 102)
            }
        }
        layout.addView(cameraButton)
        flipButton = Button(this).apply {
            text = "Switch front/rear camera"
            isEnabled = false
            setOnClickListener {
                flipCamera()
            }
        }
        layout.addView(flipButton)
        setContentView(ScrollView(this).apply { addView(layout) })
    }
    private fun flipCamera() {
        val active = camera ?: return
        if (!flipButton.isEnabled) return
        frontCamera = !frontCamera
        saveChoice("front", frontCamera)
        active.flip()
    }

    private fun setCameraQuality(quality: Int) {
        if (quality !in listOf(0, 480, 720, 1080)) return
        cameraQuality = quality
        windowsDeviceId?.let { settings.edit().putInt("$it.camera_quality", quality).apply() }
        camera?.setQuality(quality)
    }

    private fun setSpeaker(enabled: Boolean) {
        speakerOn = enabled
        speaker?.setEnabled(enabled)
        speakerButton.text = if (enabled) "Speaker OFF" else "Speaker ON"
    }

    private fun savedChoice(key: String): Boolean =
        windowsDeviceId?.let { settings.getBoolean("$it.$key", false) } ?: false

    private fun saveChoice(key: String, value: Boolean) {
        val peer = windowsDeviceId ?: return
        settings.edit().putBoolean("$peer.$key", value).putBoolean("$peer.has_preset", true).apply()
        restoreButton.visibility = android.view.View.VISIBLE
    }

    private fun restoreMedia() {
        if (!paired || windowsDeviceId == null || !savedChoice("has_preset")) return
        setSpeaker(savedChoice("speaker"))
        if (!savedChoice("mic")) mic?.stop()
        if (!savedChoice("camera") && camera != null) stopCameraAfterDrain()
        val permissions = mutableListOf<String>()
        if (savedChoice("mic") && mic == null) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startMicrophone()
            } else permissions.add(android.Manifest.permission.RECORD_AUDIO)
        }
        if (cameraSupported && savedChoice("camera") && camera == null) {
            if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startCamera()
            } else permissions.add(android.Manifest.permission.CAMERA)
        }
        if (permissions.isNotEmpty()) requestPermissions(permissions.toTypedArray(), 103)
    }

    @Suppress("DEPRECATION")
    private fun startCamera() {
        if (!paired || !cameraSupported || camera != null) return
        val active = synchronized(lock) { socket } ?: return
        val rotation = when (windowManager.defaultDisplay.rotation) {
            android.view.Surface.ROTATION_90 -> 90
            android.view.Surface.ROTATION_180 -> 180
            android.view.Surface.ROTATION_270 -> 270
            else -> 0
        }
        lateinit var stream: CameraStreamer
        stream = CameraStreamer(active, rotation, frontCamera, cameraControls, cameraQuality) { message ->
            runOnUiThread {
                if (camera === stream) {
                    cameraState.text = message
                    if (cameraButton.isEnabled && message.endsWith("camera streaming")) saveChoice("camera", true)
                }
            }
        }
        camera = stream
        cameraState.text = "Starting camera"
        cameraButton.text = "Stop camera"
        flipButton.isEnabled = true
        stream.start()
    }

    private fun stopCameraAfterDrain() {
        val stream = camera ?: return
        cameraButton.isEnabled = false
        flipButton.isEnabled = false
        cameraState.text = "Stopping camera"
        stream.stop {
            runOnUiThread {
                if (camera === stream) {
                    clearCameraControls()
                    cameraButton.isEnabled = paired && cameraSupported
                }
            }
        }
    }

    private fun stopCamera() {
        camera?.stop()
        clearCameraControls()
    }

    private fun clearCameraControls() {
        camera = null
        cameraState.text = "Camera off"
        cameraButton.text = "Start camera"
        flipButton.isEnabled = false
    }

    private fun resetMedia() {
        windowsDeviceId = null
        cameraSupported = false
        cameraControls = false
        cameraQuality = 0
        frontCamera = false
        restoreButton.visibility = android.view.View.GONE
        stopCamera()
        cameraButton.isEnabled = false
        paired = false; mic?.stop(); mic = null; speakerOn = false; speaker?.close(); speaker = null; speakerButton.text = "Speaker ON"; speakerButton.isEnabled = false
        micState.text = "Microphone OFF"; micButton.text = "Microphone ON"; micButton.isEnabled = false
    }
    private fun toggleMicrophone() {
        if (mic != null) { saveChoice("mic", false); mic?.stop(); micState.text = "Stopping microphone..."; micButton.isEnabled = false; return }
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
        stream = MicrophoneStreamer(active, { runOnUiThread { if (mic === stream && paired && micButton.isEnabled) { micState.text = "Microphone ON"; saveChoice("mic", true) } } }) { error -> runOnUiThread {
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
        resetMedia()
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
        } else openPairing(raw)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 103) {
            if (paired && savedChoice("mic") &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startMicrophone()
            if (paired && savedChoice("camera") &&
                checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) startCamera()
            return
        }
        if (requestCode == 102) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startCamera()
            else cameraState.text = "Camera permission denied"
            return
        }
        if (requestCode == 101) { if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && paired) startMicrophone() else micState.text = "Microphone unavailable"; return }
        if (requestCode == 100) {
            val raw = pendingCode; pendingCode = null
            if (raw != null && grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) openPairing(raw)
            else status.text = "Local network permission is needed to pair"
        }
    }
    private fun openPairing(raw: String) {
        when {
            raw.matches(Regex("[0-9]{6}")) -> connectWithPin(raw)
            raw.startsWith("MiCam1:") -> connect(raw)
            else -> status.text = "Enter six digits or scan the MiCam QR code"
        }
    }

    private fun connectWithPin(pin: String) {
        disconnect()
        val id = synchronized(lock) { epoch }
        status.text = "Looking for MiCam on the local network"
        thread(name = "MiCam discovery") {
            try {
                val endpoint = discoverPairingEndpoint(::privateIp)
                val verification = endpoint.getString("fp").take(16).uppercase().chunked(4).joinToString(" ")
                runOnUiThread {
                    if (synchronized(lock) { id != epoch }) return@runOnUiThread
                    status.text = "Verify the Windows pairing window"
                    AlertDialog.Builder(this)
                        .setTitle("Verify Windows")
                        .setMessage("Continue only if Windows shows the same verification text.\n\n$verification")
                        .setPositiveButton("Matches") { _, _ ->
                            if (synchronized(lock) { id == epoch }) connect("", pin, endpoint)
                        }
                        .setNegativeButton("Cancel") { _, _ -> disconnect() }
                        .setOnCancelListener { disconnect() }
                        .show()
                }
            } catch (_: Exception) {
                report(id, "Windows MiCam wasn't found. Check the Wi-Fi connection or scan its QR code.")
            }
        }
    }

    private fun connect(raw: String, shortPin: String? = null, endpoint: JSONObject? = null) {
        disconnect()
        val id = synchronized(lock) { epoch }
        status.text = "Connecting..."
        thread(name = "MiCam pairing") {
            try {
                val data = endpoint ?: run {
                    require(raw.startsWith("MiCam1:") && raw.length <= 3000)
                    JSONObject(String(Base64.decode(raw.substring(7), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8))
                }
                val host = data.getString("host")
                val port = data.getInt("port")
                val pin = data.getString("fp")
                require(privateIp(host) && port in 1..65535 && pin.matches(Regex("[0-9a-f]{64}")))
                val request = JSONObject().put("name", "Android device").put("reconnect", true).put("deviceId", localDeviceId).put("cameraControls", true)
                if (shortPin == null) {
                    val secret = data.getString("secret")
                    require(secret.matches(Regex("[0-9a-f]{64}")))
                    request.put("type", "pair").put("secret", secret)
                } else {
                    request.put("type", "pair-pin").put("pin", shortPin)
                }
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
                var token: String? = null
                var retryUntil = 0L
                while (synchronized(lock) { id == epoch }) {
                    val reconnecting = token != null
                    val current = context.socketFactory.createSocket() as SSLSocket
                    synchronized(lock) {
                        if (id != epoch) { current.close(); return@thread }
                        socket = current
                    }
                    var established = false
                    try {
                        current.tcpNoDelay = true
                        current.keepAlive = true
                        current.connect(InetSocketAddress(host, port), if (reconnecting) 2000 else 10000)
                        current.soTimeout = if (reconnecting) 2000 else 10000
                        current.startHandshake()
                        current.soTimeout = if (reconnecting) 2000 else 70000
                        if (reconnecting) {
                            sendSessionMessage(current, JSONObject().put("type", "resume").put("token", token))
                        } else {
                            sendSessionMessage(current, request)
                            report(id, "Waiting for approval on Windows")
                        }
                        val reader = current.inputStream.bufferedReader(Charsets.UTF_8)
                        val approval = JSONObject(readSessionLine(reader))
                        require(approval.optString("type") == "approved")
                        token = approval.optString("resumeToken").takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                        current.soTimeout = if (token == null) 0 else 12000
                        established = true
                        val receiver = createSpeakerReceiver()
                        runOnUiThread {
                            if (synchronized(lock) { id == epoch && socket === current }) {
                                paired = true
                                windowsDeviceId = approval.optString("deviceId").takeIf { deviceIdPattern.matches(it) }
                                cameraSupported = approval.optBoolean("camera")
                                cameraControls = approval.optBoolean("cameraControls")
                                cameraQuality = windowsDeviceId?.let { settings.getInt("$it.camera_quality", 0) } ?: 0
                                frontCamera = savedChoice("front")
                                restoreButton.visibility = if (savedChoice("has_preset")) android.view.View.VISIBLE else android.view.View.GONE
                                cameraButton.isEnabled = cameraSupported
                                speaker = receiver
                                speakerButton.isEnabled = true
                                micButton.isEnabled = true
                                status.text = if (reconnecting) "Reconnected" else "Paired"
                            }
                        }
                        try {
                            while (true) {
                                when (val line = readSessionLine(reader)) {
                                    "{\"type\":\"session-end\"}" -> {
                                        report(id, "Disconnected by Windows")
                                        return@thread
                                    }
                                    "{\"type\":\"ping\"}" -> sendSessionMessage(current, JSONObject().put("type", "pong"))
                                    else -> {
                                        if (line.startsWith("{\"type\":\"camera-control\",")) {
                                            val command = JSONObject(line)
                                            runOnUiThread {
                                                if (synchronized(lock) { id == epoch && socket === current } && cameraControls) {
                                                    when (command.optString("command")) {
                                                        "quality" -> setCameraQuality(command.optInt("quality", -1))
                                                        "flip" -> flipCamera()
                                                    }
                                                }
                                            }
                                        } else receiver.accept(line)
                                    }
                                }
                            }
                        } finally {
                            receiver.close()
                        }
                    } catch (error: IOException) {
                        if (token == null) throw error
                        if (established) retryUntil = android.os.SystemClock.elapsedRealtime() + 30000
                    } finally {
                        runCatching { current.close() }
                        synchronized(lock) { if (socket === current) socket = null }
                        runOnUiThread { if (synchronized(lock) { id == epoch }) resetMedia() }
                    }
                    if (android.os.SystemClock.elapsedRealtime() >= retryUntil) break
                    report(id, "Connection lost. Reconnecting...")
                    Thread.sleep(1000)
                }
                report(id, "Disconnected. Create a new Windows pairing code to connect.")
            } catch (_: java.net.SocketTimeoutException) {
                report(id, "Connection timed out. Check the selected Windows network, firewall, and approval prompt.")
            } catch (_: java.net.ConnectException) {
                report(id, "Could not reach MiCam. Check the selected Windows network and create a new code.")
            } catch (_: Exception) {
                report(id, "Session ended. Create a new Windows pairing code to connect.")
            }
        }
    }
    private fun createSpeakerReceiver(): SpeakerReceiver {
        lateinit var receiver: SpeakerReceiver
        receiver = SpeakerReceiver {
            runOnUiThread {
                if (speaker === receiver) {
                    speakerOn = false
                    speakerButton.text = "Speaker ON"
                    android.widget.Toast.makeText(this, "Phone speaker stopped. Tap Speaker ON to retry.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        return receiver
    }

    private fun readSessionLine(reader: BufferedReader): String {
        val line = StringBuilder()
        while (true) {
            val character = reader.read()
            if (character < 0) throw EOFException()
            if (character == 10) return line.toString()
            require(line.length < 4096)
            line.append(character.toChar())
        }
    }

}
