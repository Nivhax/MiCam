package com.example.micam
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.InputFilter
import android.util.Base64
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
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
    private lateinit var pairingControls: LinearLayout
    private lateinit var disconnectButton: Button
    private lateinit var preview: TextureView
    private lateinit var previewHint: TextView
    private var previewWidth = 0
    private var previewHeight = 0
    private var previewRotation = 0
    private var waitingForPreview = false
    private val scanPairing = registerForActivityResult(ScanContract()) { result ->
        val raw = result.contents
        if (raw != null) {
            if (raw.startsWith("MiCam1:") || raw.startsWith("MiCam2:")) requestPair(raw)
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
    private var cameraPower = false
    private var cameraPermissionPending = false
    private var cameraQuality = 0
    private val qualityOptions = intArrayOf(0, 480, 720, 1080)
    private var cameraRotationControls = false
    private var cameraRotation = 0
    private lateinit var qualitySpinner: Spinner
    private lateinit var rotateButton: Button
    private var frontCamera = false
    private var foreground = false
    private var backgroundControl = false
    private var backgroundRequest: ResultReceiver? = null
    private var retainedPreview: SurfaceTexture? = null
    private var cameraStartRequest: ResultReceiver? = null
    private var cameraInForegroundService = false
    private lateinit var backgroundButton: Button
    private var paired = false
    private var mic: MicrophoneStreamer? = null
    private var micControls = false
    private var micPermissionPending = false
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
        val root = LinearLayout(this).apply {
            isFocusableInTouchMode = true
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
        }
        val header = row()
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.micam_orbit)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        header.addView(label("MiCam", 29f, bold = true), LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(11)
        })
        root.addView(header, fullWidth(bottom = 18))

        status = label("Disconnected", 13f, bold = true, muted = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = surface(R.color.micam_field, radius = 14)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        header.addView(status, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        status.maxWidth = dp(140)
        pairingControls = panel(root, "Connect to Windows")
        pairingControls.addView(action("Scan QR code", primary = true) {
            scanPairing.launch(
                ScanOptions().setCaptureActivity(QrScanActivity::class.java)
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("Scan the MiCam code on Windows").setBeepEnabled(false)
            )
        }, fullWidth(top = 12))
        val pinRow = row()
        code = EditText(this).apply {
            hint = "Six-digit code"
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
            filters = arrayOf(InputFilter.LengthFilter(6))
            setSingleLine(true)
            setTextColor(getColor(R.color.micam_text))
            setHintTextColor(getColor(R.color.micam_muted))
            setTextSize(15f)
            background = surface(R.color.micam_field, outlined = true)
            setPadding(dp(12), 0, dp(10), 0)
            minHeight = dp(48)
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_GO) {
                    requestPair(text.toString().trim())
                    true
                } else false
            }
        }
        pinRow.addView(code, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        pinRow.addView(action("Connect") { requestPair(code.text.toString().trim()) })
        pairingControls.addView(pinRow, fullWidth(top = 8))

        val video = panel(root, "Camera")
        cameraState = label("Camera off", 13f, muted = true)
        video.addView(cameraState, fullWidth(top = 6))
        val previewFrame = FrameLayout(this).apply {
            background = surface(R.color.micam_field, radius = 13, outlined = true)
            clipToOutline = true
        }
        preview = TextureView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    val retained = retainedPreview
                    if (retained != null) {
                        preview.post {
                            if (retainedPreview === retained && preview.surfaceTexture === texture) {
                                preview.setSurfaceTexture(retained)
                                retainedPreview = null
                                updatePreviewTransform()
                            }
                        }
                    } else if (waitingForPreview) startCamera()
                }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                    updatePreviewTransform()
                }
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    waitingForPreview = false
                    if (backgroundControl || cameraInForegroundService || cameraStartRequest != null) {
                        retainedPreview = texture
                        return false
                    }
                    if (camera != null) stopCamera()
                    return true
                }
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                    if (camera != null && previewWidth > 0) previewHint.visibility = View.GONE
                }
            }
        }
        previewHint = label("Camera preview appears here", 14f, muted = true).apply {
            gravity = Gravity.CENTER
            background = surface(R.color.micam_field, radius = 13, outlined = true)
            setPadding(dp(12), 0, dp(12), 0)
        }
        previewFrame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        previewFrame.addView(previewHint, FrameLayout.LayoutParams(-1, -1))
        video.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(204)).apply { topMargin = dp(12) })
        cameraButton = action("Start camera") { setCameraPower(camera == null && !cameraPermissionPending && cameraStartRequest == null) }
            .apply { isEnabled = false }
        video.addView(cameraButton, fullWidth(top = 8))
        val qualityRow = row().apply {
            background = surface(R.color.micam_field, outlined = true)
            setPadding(dp(12), 0, dp(8), 0)
        }
        val qualityLabel = label("Camera quality", 14f, muted = true)
        qualitySpinner = Spinner(this).apply {
            id = View.generateViewId()
            isEnabled = false
            minimumHeight = dp(48)
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                qualityOptions.map { if (it == 0) "Auto" else "${it}p" }
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (paired && cameraControls) setCameraQuality(qualityOptions[position])
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        qualityLabel.labelFor = qualitySpinner.id
        qualityRow.addView(qualityLabel, LinearLayout.LayoutParams(0, -2, 1f))
        qualityRow.addView(qualitySpinner, LinearLayout.LayoutParams(dp(114), -2))
        video.addView(qualityRow, fullWidth(top = 8))
        val cameraActions = row()
        flipButton = action("Switch camera") { flipCamera() }.apply { isEnabled = false }
        rotateButton = action("Rotate preview") { rotateCamera() }.apply { isEnabled = false }
        addActions(cameraActions, flipButton, rotateButton)
        video.addView(cameraActions, fullWidth(top = 8))
        val audio = panel(root, "Audio")
        micState = label("Microphone OFF", 13f, muted = true)
        audio.addView(micState, fullWidth(top = 6))
        val audioActions = row()
        micButton = action("Microphone ON") { toggleMicrophone() }.apply { isEnabled = false }
        speakerButton = action("Speaker ON") { setSpeaker(!speakerOn) }.apply { isEnabled = false }
        addActions(audioActions, micButton, speakerButton)
        audio.addView(audioActions, fullWidth(top = 8))
        disconnectButton = action("Disconnect") { disconnect() }.apply { visibility = View.GONE }
        backgroundButton = action("Enable background control") { toggleBackgroundControl() }
            .apply { visibility = View.GONE }
        root.addView(backgroundButton, fullWidth(bottom = 8))
        root.addView(disconnectButton, fullWidth(bottom = 12))
        root.addView(label("MiCam by NIKHIL", 12f, muted = true), fullWidth(top = 3))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(getColor(R.color.micam_background_tint), getColor(R.color.micam_background))
            )
            addView(root)
        }
        setContentView(scroll)
        root.requestFocus()
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val edges = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(scroll)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun fullWidth(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
        bottomMargin = dp(bottom)
    }

    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    private fun label(value: String, size: Float, bold: Boolean = false, muted: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(getColor(if (muted) R.color.micam_muted else R.color.micam_text))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun surface(color: Int, radius: Int = 11, outlined: Boolean = false) =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(getColor(color))
            if (outlined) setStroke(dp(1), getColor(R.color.micam_outline))
        }

    private fun panel(root: LinearLayout, title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(14), dp(15), dp(13))
        background = surface(R.color.micam_panel, radius = 17, outlined = true)
        addView(label(title, 18f, bold = true))
        root.addView(this, fullWidth(bottom = 12))
    }

    private fun action(title: String, primary: Boolean = false, listener: () -> Unit): Button =
        MaterialButton(this).apply {
            text = title
            isAllCaps = false
            cornerRadius = dp(11)
            minimumHeight = dp(48)
            minHeight = dp(48)
            setTextColor(getColor(if (primary) R.color.micam_on_accent else R.color.micam_text))
            backgroundTintList = ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(getColor(R.color.micam_field), getColor(if (primary) R.color.micam_accent else R.color.micam_outline))
            )
            if (!primary) setTextColor(ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(getColor(R.color.micam_muted), getColor(R.color.micam_text))
            ))
            setOnClickListener { listener() }
        }

    private fun addActions(row: LinearLayout, first: Button, second: Button) {
        row.addView(first, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(second, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun updatePreviewTransform() {
        if (previewWidth == 0 || previewHeight == 0 || preview.width == 0 || preview.height == 0) return
        val rotated = previewRotation % 180 != 0
        val contentWidth = if (rotated) previewHeight else previewWidth
        val contentHeight = if (rotated) previewWidth else previewHeight
        val fit = minOf(preview.width.toFloat() / contentWidth, preview.height.toFloat() / contentHeight)
        preview.setTransform(Matrix().apply {
            postTranslate(-preview.width / 2f, -preview.height / 2f)
            postScale(previewWidth.toFloat() / preview.width, previewHeight.toFloat() / preview.height)
            postRotate(previewRotation.toFloat())
            postScale(fit, fit)
            postTranslate(preview.width / 2f, preview.height / 2f)
        })
    }

    private fun flipCamera() {
        val active = camera ?: return
        if (!flipButton.isEnabled) return
        frontCamera = !frontCamera
        windowsDeviceId?.let { settings.edit().putBoolean("$it.front", frontCamera).apply() }
        active.flip()
    }

    private fun setCameraQuality(quality: Int) {
        val index = qualityOptions.indexOf(quality)
        if (index < 0 || cameraQuality == quality) return
        cameraQuality = quality
        if (qualitySpinner.selectedItemPosition != index) qualitySpinner.setSelection(index)
        windowsDeviceId?.let { settings.edit().putInt("$it.camera_quality", quality).apply() }
        camera?.setQuality(quality)
    }

    private fun rotateCamera() {
        val active = camera ?: return
        if (!rotateButton.isEnabled || !cameraRotationControls) return
        cameraRotation = (cameraRotation + 90) % 360
        windowsDeviceId?.let { settings.edit().putInt("$it.camera_rotation", cameraRotation).apply() }
        active.setRotation(cameraRotation)
    }

    private fun setSpeaker(enabled: Boolean) {
        windowsDeviceId?.let { settings.edit().putBoolean("$it.speaker_on", enabled).apply() }
        speakerOn = enabled
        speaker?.setEnabled(enabled)
        speakerButton.text = if (enabled) "Speaker OFF" else "Speaker ON"
    }

    private fun setCameraPower(enabled: Boolean) {
        if (!paired || !cameraSupported) return
        if (!enabled) {
            cameraPermissionPending = false
            waitingForPreview = false
            if (camera != null) stopCameraAfterDrain() else {
                clearCameraControls()
                sendCameraEvent("camera-stop")
            }
            return
        }
        if (!foreground && !backgroundControl) { sendCameraEvent("camera-request-error", "foreground"); return }
        if (camera != null || cameraPermissionPending) return
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!foreground) { sendCameraEvent("camera-request-error", "permission"); return }
            cameraPermissionPending = true
            requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 102)
            return
        }
        startCamera()
    }

    private val remotePermissions = arrayOf(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)

    private fun toggleBackgroundControl() {
        if (!paired || !foreground || backgroundRequest != null) return
        if (backgroundControl) {
            backgroundControl = false
            stopCameraAfterDrain()
            setMicrophone(false, remember = false)
            runCatching { startService(Intent(this, LinkService::class.java).setAction("disarm")) }
            updateBackgroundButton()
        } else if (remotePermissions.any { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(remotePermissions, 103)
        } else {
            armBackgroundControl()
        }
    }

    private fun armBackgroundControl() {
        if (remotePermissions.any { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            status.text = "Camera and microphone permissions are required for background control"
            return
        }
        val request = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (backgroundRequest !== this) return
                backgroundRequest = null
                backgroundControl = resultCode == 1 && paired
                if (!backgroundControl) status.text = "Could not enable background control"
                updateBackgroundButton()
            }
        }
        backgroundRequest = request
        try {
            androidx.core.content.ContextCompat.startForegroundService(this,
                Intent(this, LinkService::class.java).setAction("arm").putExtra("media_result", request))
        } catch (_: RuntimeException) {
            backgroundRequest = null
            status.text = "Could not enable background control"
        }
    }

    private fun updateBackgroundButton() {
        backgroundButton.text = if (backgroundControl) "Disable background control" else "Enable background control"
    }

    private fun sendCameraEvent(type: String, reason: String? = null) {
        if (!cameraPower) return
        sendControlEvent(type, reason)
    }

    @Suppress("DEPRECATION")
    private fun startCamera() {
        if ((!foreground && !backgroundControl && !cameraInForegroundService) || !paired || !cameraSupported || camera != null) return
        val active = synchronized(lock) { socket } ?: return
        val texture = retainedPreview ?: preview.surfaceTexture
        waitingForPreview = texture == null
        if (texture == null) return
        if (!backgroundControl && !cameraInForegroundService) {
            if (cameraStartRequest != null) return
            val request = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    if (cameraStartRequest !== this) return
                    cameraStartRequest = null
                    if (!paired || synchronized(lock) { socket !== active }) return
                    if (resultCode == 1) {
                        cameraInForegroundService = true
                        startCamera()
                    } else {
                        cameraState.text = "Could not start background camera"
                        sendCameraEvent("camera-request-error", "capture")
                    }
                }
            }
            cameraStartRequest = request
            try {
                androidx.core.content.ContextCompat.startForegroundService(this,
                    Intent(this, LinkService::class.java).setAction("camera").putExtra("media_result", request))
            } catch (_: RuntimeException) {
                cameraStartRequest = null
                cameraState.text = "Could not start background camera"
                sendCameraEvent("camera-request-error", "capture")
            }
            return
        }
        val rotation = when (windowManager.defaultDisplay.rotation) {
            android.view.Surface.ROTATION_90 -> 90
            android.view.Surface.ROTATION_180 -> 180
            android.view.Surface.ROTATION_270 -> 270
            else -> 0
        }
        lateinit var stream: CameraStreamer
        stream = CameraStreamer(
            active, rotation, frontCamera, cameraControls, cameraQuality, cameraRotation, texture,
            { width, height, angle ->
                runOnUiThread {
                    if (camera === stream) {
                        previewWidth = width
                        previewHeight = height
                        previewRotation = angle
                        updatePreviewTransform()
                    }
                }
            }
        ) { message ->
            runOnUiThread {
                if (camera === stream) {
                    cameraState.text = message
                    if (message == "Camera unavailable" || message == "Camera stream interrupted") {
                        stopCamera()
                        cameraButton.isEnabled = paired && cameraSupported
                        cameraState.text = message
                        sendCameraEvent("camera-request-error", "capture")
                    }
                }
            }
        }
        camera = stream
        cameraState.text = "Starting camera"
        cameraButton.text = "Stop camera"
        flipButton.isEnabled = true
        rotateButton.isEnabled = cameraRotationControls
        stream.start()
    }

    private fun stopCameraAfterDrain() {
        val stream = camera ?: return
        cameraButton.isEnabled = false
        flipButton.isEnabled = false
        rotateButton.isEnabled = false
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
        if (cameraInForegroundService || cameraStartRequest != null) {
            cameraInForegroundService = false
            cameraStartRequest = null
            updateLinkNotification("camera-stop")
        }
        waitingForPreview = false
        previewWidth = 0
        previewHeight = 0
        previewHint.visibility = View.VISIBLE
        camera = null
        cameraState.text = "Camera off"
        cameraButton.text = "Start camera"
        flipButton.isEnabled = false
        rotateButton.isEnabled = false
    }

    private fun resetMedia() {
        pairingControls.visibility = View.VISIBLE
        disconnectButton.visibility = View.GONE
        backgroundButton.visibility = View.GONE
        status.setTextColor(getColor(R.color.micam_muted))
        micControls = false
        micStartRequest = null
        micPermissionPending = false
        windowsDeviceId = null
        cameraSupported = false
        cameraControls = false
        cameraPower = false
        cameraPermissionPending = false
        cameraRotationControls = false
        qualitySpinner.isEnabled = false
        cameraQuality = 0
        cameraRotation = 0
        frontCamera = false
        stopCamera()
        cameraButton.isEnabled = false
        paired = false; mic?.stop(); mic = null; speakerOn = false; speaker?.close(); speaker = null; speakerButton.text = "Speaker ON"; speakerButton.isEnabled = false
        micState.text = "Microphone OFF"; micButton.text = "Microphone ON"; micButton.isEnabled = false
    }
    private fun toggleMicrophone() {
        setMicrophone(mic == null && !micPermissionPending)
    }

    private var micStartRequest: ResultReceiver? = null

    private fun setMicrophone(enabled: Boolean, remember: Boolean = true) {
        if (!paired) return
        if (!enabled || foreground || backgroundControl) {
            if (remember) windowsDeviceId?.let { settings.edit().putBoolean("$it.mic_on", enabled).apply() }
        }
        if (!enabled) {
            micPermissionPending = false
            if (micStartRequest != null) {
                micStartRequest = null
                updateLinkNotification()
            }
            val stream = mic
            if (stream == null) {
                sendMicEvent("mic-stop")
            } else {
                micButton.isEnabled = false
                micState.text = "Stopping microphone..."
                stream.stop()
            }
            return
        }
        if (!foreground && !backgroundControl) {
            sendMicEvent("mic-request-error", "foreground")
            return
        }
        if (mic != null || micPermissionPending) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!foreground) { sendMicEvent("mic-request-error", "permission"); return }
            micPermissionPending = true
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        startMicrophone()
    }

    private fun sendMicEvent(type: String, reason: String? = null) {
        if (micControls) sendControlEvent(type, reason)
    }

    private fun sendControlEvent(type: String, reason: String?) {
        val current = synchronized(lock) { socket } ?: return
        val message = JSONObject().put("type", type)
        if (reason != null) message.put("reason", reason)
        thread(name = "MiCam control status") {
            if (synchronized(lock) { socket === current }) runCatching { sendSessionMessage(current, message) }
        }
    }
    private fun startMicrophone() {
        if ((!foreground && !backgroundControl) || !paired || mic != null) return
        if (micStartRequest != null) return
        val active = synchronized(lock) { socket } ?: return
        if (backgroundControl) {
            beginMicrophoneCapture(active)
            return
        }
        val request = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (micStartRequest !== this) return
                micStartRequest = null
                if (!paired || synchronized(lock) { socket !== active }) return
                if (resultCode == 1) beginMicrophoneCapture(active) else microphoneStartFailed()
            }
        }
        micStartRequest = request
        try {
            androidx.core.content.ContextCompat.startForegroundService(
                this, Intent(this, LinkService::class.java).setAction("mic").putExtra("media_result", request)
            )
        } catch (_: RuntimeException) {
            micStartRequest = null
            microphoneStartFailed()
        }
    }

    private fun microphoneStartFailed() {
        micState.text = "Could not start microphone"
        sendMicEvent("mic-request-error", "capture")
    }

    private fun updateLinkNotification(action: String = "mic-stop") {
        if (paired) runCatching { startService(Intent(this, LinkService::class.java).setAction(action)) }
    }

    private fun beginMicrophoneCapture(active: SSLSocket) {
        lateinit var stream: MicrophoneStreamer
        stream = MicrophoneStreamer(active, { runOnUiThread { if (mic === stream && paired && micButton.isEnabled) micState.text = "Microphone ON" } }) { error -> runOnUiThread {
            if (mic === stream) {
                mic = null; micState.text = error ?: "Microphone OFF"
                updateLinkNotification()
                micButton.text = "Microphone ON"; micButton.isEnabled = paired
                if (error != null) sendMicEvent("mic-request-error", "capture")
            }
        } }
        mic = stream; micState.text = "Microphone ON (starting)"; micButton.text = "Microphone OFF"
        stream.start()
    }
    private fun report(id: Int, value: String) { runOnUiThread { if (synchronized(lock) { id == epoch }) status.text = value } }
    private fun disconnect() {
        backgroundControl = false
        backgroundRequest = null
        stopService(Intent(this, LinkService::class.java))
        resetMedia()
        val old = synchronized(lock) { epoch++; val s = socket; socket = null; s }
        try { old?.close() } catch (_: Exception) {}
        status.text = "Disconnected"
    }
    override fun onStart() {
        super.onStart()
        foreground = true
        restoreMicrophone()
    }

    private fun restoreMicrophone() {
        if (!foreground || !paired ||
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (windowsDeviceId?.let { settings.getBoolean("$it.mic_on", false) } == true) {
            setMicrophone(true, remember = false)
        }
    }

    override fun onStop() {
        foreground = false
        waitingForPreview = false
        cameraPermissionPending = false
        micPermissionPending = false
        super.onStop()
    }

    override fun onDestroy() {
        disconnect()
        retainedPreview?.release()
        retainedPreview = null
        super.onDestroy()
    }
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
            if (foreground && paired) armBackgroundControl()
            return
        }
        if (requestCode == 102) {
            if (!cameraPermissionPending) return
            cameraPermissionPending = false
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startCamera()
            } else {
                cameraState.text = "Camera permission denied"
                sendCameraEvent("camera-request-error", "permission")
            }
            return
        }
        if (requestCode == 101) {
            if (!micPermissionPending) return
            micPermissionPending = false
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (foreground && paired) startMicrophone()
            } else {
                micState.text = "Microphone unavailable"
                sendMicEvent("mic-request-error", "permission")
            }
            return
        }
        if (requestCode == 100) {
            val raw = pendingCode; pendingCode = null
            if (raw != null && grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) openPairing(raw)
            else status.text = "Local network permission is needed to pair"
        }
    }
    private fun openPairing(raw: String) {
        when {
            raw.matches(Regex("[0-9]{6}")) -> connectWithPin(raw)
            raw.startsWith("MiCam1:") || raw.startsWith("MiCam2:") -> connect(raw)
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
                val data = endpoint ?: decodePairingQr(raw)
                val host = data.getString("host")
                val port = data.getInt("port")
                val pin = data.getString("fp")
                require(privateIp(host) && port in 1..65535 && pin.matches(Regex("[0-9a-f]{64}")))
                val request = JSONObject().put("name", "Android device").put("reconnect", true).put("deviceId", localDeviceId).put("cameraControls", true).put("cameraRotation", true).put("microphoneControl", true).put("cameraPower", true)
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
                                backgroundButton.visibility = if (approval.optBoolean("camera")) View.VISIBLE else View.GONE
                                updateBackgroundButton()
                                if (foreground) runCatching {
                                    androidx.core.content.ContextCompat.startForegroundService(
                                        this, Intent(this, LinkService::class.java)
                                    )
                                }
                                windowsDeviceId = approval.optString("deviceId").takeIf { deviceIdPattern.matches(it) }
                                micControls = approval.optBoolean("microphoneControl")
                                cameraSupported = approval.optBoolean("camera")
                                cameraControls = approval.optBoolean("cameraControls")
                                cameraPower = approval.optBoolean("cameraPower")
                                cameraRotationControls = approval.optBoolean("cameraRotation")
                                val preferred = windowsDeviceId?.let { settings.getInt("$it.camera_quality", 0) }
                                cameraQuality = preferred?.takeIf { it in qualityOptions } ?: 0
                                qualitySpinner.setSelection(qualityOptions.indexOf(cameraQuality))
                                qualitySpinner.isEnabled = cameraControls
                                cameraRotation = if (cameraRotationControls) windowsDeviceId?.let {
                                    settings.getInt("$it.camera_rotation", 0)
                                } ?: 0 else 0
                                frontCamera = windowsDeviceId?.let { settings.getBoolean("$it.front", false) } ?: false
                                cameraButton.isEnabled = cameraSupported
                                speaker = receiver
                                setSpeaker(windowsDeviceId?.let { settings.getBoolean("$it.speaker_on", false) } == true)
                                restoreMicrophone()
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
                                        if (line.startsWith("{\"type\":\"mic-control\",")) {
                                            val enabled = JSONObject(line).getBoolean("enabled")
                                            runOnUiThread {
                                                if (synchronized(lock) { id == epoch && socket === current } && micControls) {
                                                    setMicrophone(enabled)
                                                }
                                            }
                                        } else if (line.startsWith("{\"type\":\"camera-control\",")) {
                                            val command = JSONObject(line)
                                            runOnUiThread {
                                                if (synchronized(lock) { id == epoch && socket === current } && cameraControls) {
                                                    when (command.optString("command")) {
                                                        "quality" -> setCameraQuality(command.optInt("quality", -1))
                                                        "flip" -> flipCamera()
                                                        "rotate" -> rotateCamera()
                                                        "power" -> if (cameraPower) setCameraPower(command.getBoolean("enabled"))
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
                        android.util.Log.i("MiCamLink", "Session socket closed: " + error.javaClass.simpleName)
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
            } finally {
                runOnUiThread {
                    if (synchronized(lock) { id == epoch }) {
                        backgroundControl = false
                        backgroundRequest = null
                        stopService(Intent(this, LinkService::class.java))
                    }
                }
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

    private fun decodePairingQr(raw: String): JSONObject {
        require(raw.length <= 3000)
        val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        if (raw.startsWith("MiCam1:")) {
            return JSONObject(String(Base64.decode(raw.substring(7), flags), Charsets.UTF_8))
        }
        require(raw.startsWith("MiCam2:") && raw.length == 101)
        val data = Base64.decode(raw.substring(7), flags)
        require(data.size == 70)
        fun unsigned(index: Int) = data[index].toInt() and 255
        fun hex(start: Int) = (start until start + 32).joinToString("") { "%02x".format(unsigned(it)) }
        return JSONObject()
            .put("host", (0..3).joinToString(".") { unsigned(it).toString() })
            .put("port", (unsigned(4) shl 8) or unsigned(5))
            .put("fp", hex(6))
            .put("secret", hex(38))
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
