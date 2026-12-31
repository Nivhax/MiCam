package com.example.micam

import android.annotation.SuppressLint
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.hardware.Camera
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import javax.net.ssl.SSLSocket

@Suppress("DEPRECATION")
class CameraStreamer(
    private val socket: SSLSocket,
    private val displayRotation: Int,
    useFrontCamera: Boolean,
    private val advanced: Boolean,
    initialQuality: Int,
    private val status: (String) -> Unit
) {
    private val thread = HandlerThread("MiCam camera").apply { start() }
    private val handler = Handler(thread.looper)
    private var camera: Camera? = null
    private var texture: SurfaceTexture? = null
    private var streaming = false
    private var quality = initialQuality
    private var autoHeight = 720
    private var facing = if (useFrontCamera) Camera.CameraInfo.CAMERA_FACING_FRONT else Camera.CameraInfo.CAMERA_FACING_BACK
    @Volatile private var stopped = false

    fun start() { handler.post { open() } }

    fun setQuality(value: Int) {
        handler.post {
            if (!stopped && quality != value) {
                quality = value
                autoHeight = 720
                open()
            }
        }
    }

    fun flip() {
        handler.post {
            if (!stopped) {
                facing = if (facing == Camera.CameraInfo.CAMERA_FACING_BACK)
                    Camera.CameraInfo.CAMERA_FACING_FRONT else Camera.CameraInfo.CAMERA_FACING_BACK
                open()
            }
        }
    }

    fun stop(onStopped: () -> Unit = {}) {
        stopped = true
        handler.post {
            close()
            thread.quitSafely()
            onStopped()
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        close()
        if (stopped) return
        try {
            val info = Camera.CameraInfo()
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info)
                info.facing == facing
            } ?: throw IllegalStateException("Camera unavailable")
            val device = Camera.open(id)
            camera = device
            val parameters = device.parameters
            val sizes = parameters.supportedPreviewSizes
            val height = if (!advanced) 480 else if (quality == 0) autoHeight else quality
            val width = if (!advanced) 640 else when (height) {
                1080 -> 1920
                720 -> 1280
                else -> 864
            }
            val size = sizes.filter { it.width <= width && it.height <= height }
                .maxByOrNull { it.width * it.height } ?: sizes.minBy { it.width * it.height }
            parameters.setPreviewSize(size.width, size.height)
            parameters.previewFormat = ImageFormat.NV21
            device.parameters = parameters
            val front = facing == Camera.CameraInfo.CAMERA_FACING_FRONT
            val rotation = (info.orientation + if (front) displayRotation else 360 - displayRotation) % 360
            val preview = SurfaceTexture(0)
            texture = preview
            device.setPreviewTexture(preview)
            val rect = Rect(0, 0, size.width, size.height)
            val jpeg = ByteArrayOutputStream(24 * 1024)
            val interval = when {
                size.height > 720 -> 500
                size.height > 480 -> 333
                else -> 250
            }
            var lastFrame = 0L
            var slowFrames = 0
            device.setPreviewCallbackWithBuffer { bytes, source ->
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (!stopped && now - lastFrame >= interval) {
                        lastFrame = now
                        val frame = YuvImage(bytes, ImageFormat.NV21, size.width, size.height, null)
                        val sent = sendFrame(frame, rect, jpeg)
                        val slow = !sent || SystemClock.elapsedRealtime() - now > 180
                        slowFrames = if (slow) slowFrames + 1 else 0
                        if (advanced && quality == 0 && autoHeight > 480 && slowFrames >= 3) {
                            autoHeight = 480
                            handler.post { if (!stopped && camera === source) open() }
                        }
                    }
                    if (!stopped && camera === source) source.addCallbackBuffer(bytes)
                } catch (_: Exception) {
                    close()
                    status("Camera stream interrupted")
                }
            }
            repeat(2) { device.addCallbackBuffer(ByteArray(size.width * size.height * 3 / 2)) }
            val start = JSONObject().put("type", "camera-start").put("rotation", rotation)
            if (advanced) start.put("width", size.width).put("height", size.height).put("quality", quality).put("front", front)
            sendSessionMessage(socket, start)
            streaming = true
            device.startPreview()
            status(if (front) "Front camera streaming" else "Rear camera streaming")
        } catch (_: Exception) {
            close()
            status("Camera unavailable")
        }
    }

    private fun sendFrame(frame: YuvImage, rect: Rect, jpeg: ByteArrayOutputStream): Boolean {
        val limit = if (advanced) 192 * 1024 else 32768
        val compression = if (advanced) listOf(65, 42, 25) else listOf(45)
        for (level in compression) {
            if (stopped) return false
            jpeg.reset()
            if (!frame.compressToJpeg(rect, level, jpeg) || jpeg.size() > limit) continue
            val encoded = Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
            if (!advanced) {
                sendSessionMessage(socket, JSONObject().put("type", "camera-frame").put("data", encoded))
            } else {
                for (offset in encoded.indices step 12288) {
                    if (stopped) return false
                    val end = minOf(offset + 12288, encoded.length)
                    sendSessionMessage(socket, JSONObject().put("type", "camera-chunk")
                        .put("index", offset / 12288).put("last", end == encoded.length)
                        .put("data", encoded.substring(offset, end)))
                }
            }
            return true
        }
        return false
    }

    private fun close() {
        val device = camera
        camera = null
        if (device != null) {
            runCatching { device.setPreviewCallbackWithBuffer(null) }
            runCatching { device.stopPreview() }
            runCatching { device.release() }
        }
        texture?.release()
        texture = null
        if (streaming) {
            streaming = false
            runCatching { sendSessionMessage(socket, JSONObject().put("type", "camera-stop")) }
        }
    }
}
