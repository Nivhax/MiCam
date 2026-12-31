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
    private val status: (String) -> Unit
) {
    private val thread = HandlerThread("MiCam camera").apply { start() }
    private val handler = Handler(thread.looper)
    private var camera: Camera? = null
    private var texture: SurfaceTexture? = null
    private var streaming = false
    private var facing = if (useFrontCamera) Camera.CameraInfo.CAMERA_FACING_FRONT else Camera.CameraInfo.CAMERA_FACING_BACK
    @Volatile private var stopped = false

    fun start() { handler.post { open() } }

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
            val size = sizes.filter { it.width <= 640 && it.height <= 480 }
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
            var lastFrame = 0L
            device.setPreviewCallbackWithBuffer { bytes, source ->
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (!stopped && now - lastFrame >= 250) {
                        lastFrame = now
                        jpeg.reset()
                        if (YuvImage(bytes, ImageFormat.NV21, size.width, size.height, null)
                                .compressToJpeg(rect, 45, jpeg) && jpeg.size() <= 32768) {
                            val data = Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
                            sendSessionMessage(socket, JSONObject().put("type", "camera-frame").put("data", data))
                        }
                    }
                    if (!stopped) source.addCallbackBuffer(bytes)
                } catch (_: Exception) {
                    close()
                    status("Camera stream interrupted")
                }
            }
            repeat(2) { device.addCallbackBuffer(ByteArray(size.width * size.height * 3 / 2)) }
            sendSessionMessage(socket, JSONObject().put("type", "camera-start").put("rotation", rotation))
            streaming = true
            device.startPreview()
            status(if (front) "Front camera streaming" else "Rear camera streaming")
        } catch (_: Exception) {
            close()
            status("Camera unavailable")
        }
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
