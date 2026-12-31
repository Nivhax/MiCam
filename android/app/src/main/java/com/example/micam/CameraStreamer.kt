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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket

@Suppress("DEPRECATION")
class CameraStreamer(
    private val socket: SSLSocket,
    private val displayRotation: Int,
    useFrontCamera: Boolean,
    private val advanced: Boolean,
    initialQuality: Int,
    initialRotation: Int,
    private val preview: SurfaceTexture,
    private val previewGeometry: (Int, Int, Int) -> Unit,
    private val status: (String) -> Unit
) {
    private val thread = HandlerThread("MiCam camera").apply { start() }
    private val handler = Handler(thread.looper)
    private var camera: Camera? = null
    private var streaming = false
    private var quality = initialQuality
    private var sensorRotation = 0
    private var previewWidth = 0
    private var previewHeight = 0
    private var rotationOffset = initialRotation

    fun setRotation(offset: Int) {
        handler.post {
            if (!stopped) {
                rotationOffset = offset
                if (streaming) {
                    val rotation = (sensorRotation + rotationOffset) % 360
                    previewGeometry(previewWidth, previewHeight, rotation)
                    runCatching {
                        writeCameraMessage(generation, JSONObject().put("type", "camera-rotation")
                            .put("rotation", rotation))
                    }
                }
            }
        }
    }
    private val sender = Executors.newSingleThreadExecutor()
    private val sending = AtomicBoolean()
    @Volatile private var generation = 0
    @Volatile private var sendDuration = 0L
    private var facing = if (useFrontCamera) Camera.CameraInfo.CAMERA_FACING_FRONT else Camera.CameraInfo.CAMERA_FACING_BACK
    @Volatile private var stopped = false

    fun start() { handler.post { open() } }

    fun setQuality(value: Int) {
        handler.post {
            if (!stopped && quality != value) {
                quality = value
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
            sender.shutdown()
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
            val height = if (!advanced || quality == 0) 480 else quality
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
            sensorRotation = (info.orientation + if (front) displayRotation else 360 - displayRotation) % 360
            previewWidth = size.width
            previewHeight = size.height
            preview.setDefaultBufferSize(size.width, size.height)
            device.setPreviewTexture(preview)
            previewGeometry(previewWidth, previewHeight, (sensorRotation + rotationOffset) % 360)
            val rect = Rect(0, 0, size.width, size.height)
            val jpeg = ByteArrayOutputStream(24 * 1024)
            val interval = when {
                !advanced -> 250
                size.height > 720 -> 200
                size.height > 480 -> 125
                else -> 83
            }
            val limit = when {
                !advanced -> 32768
                size.height > 720 -> 144 * 1024
                size.height > 480 -> 100 * 1024
                else -> 52 * 1024
            }
            val levels = if (advanced) intArrayOf(62, 39, 23) else intArrayOf(45)
            val current = generation
            sendDuration = 0L
            var lastFrame = 0L
            device.setPreviewCallbackWithBuffer { bytes, source ->
                if (!stopped && generation == current && camera === source) {
                    try {
                        val now = SystemClock.elapsedRealtime()
                        val pacing = if (quality == 0) maxOf(interval.toLong(), sendDuration + 20) else interval.toLong()
                        if (now - lastFrame >= pacing && sending.compareAndSet(false, true)) {
                            lastFrame = now
                            val frame = YuvImage(bytes, ImageFormat.NV21, size.width, size.height, null)
                            val encoded = encodeFrame(frame, rect, jpeg, limit, levels)
                            if (encoded == null) {
                                sending.set(false)
                            } else {
                                sender.execute {
                                    val startedAt = SystemClock.elapsedRealtime()
                                    try {
                                        writeFrame(encoded, current)
                                        if (generation == current) {
                                            sendDuration = (sendDuration * 3 + SystemClock.elapsedRealtime() - startedAt) / 4
                                        }
                                    } catch (_: Exception) {
                                        handler.post {
                                            if (generation == current && !stopped) {
                                                close()
                                                status("Camera stream interrupted")
                                            }
                                        }
                                    } finally {
                                        sending.set(false)
                                    }
                                }
                            }
                        }
                        if (!stopped && generation == current) source.addCallbackBuffer(bytes)
                    } catch (_: Exception) {
                        sending.set(false)
                        close()
                        status("Camera stream interrupted")
                    }
                }
            }
            repeat(2) { device.addCallbackBuffer(ByteArray(size.width * size.height * 3 / 2)) }
            val start = JSONObject().put("type", "camera-start").put("rotation", (sensorRotation + rotationOffset) % 360)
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

    private fun encodeFrame(
        frame: YuvImage, rect: Rect, jpeg: ByteArrayOutputStream, limit: Int, levels: IntArray
    ): String? {
        for (level in levels) {
            if (stopped) return null
            jpeg.reset()
            if (frame.compressToJpeg(rect, level, jpeg) && jpeg.size() <= limit) {
                return Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
            }
        }
        return null
    }

    private fun writeFrame(encoded: String, current: Int) {
        if (!advanced) {
            writeCameraMessage(current, JSONObject().put("type", "camera-frame").put("data", encoded))
            return
        }
        for (offset in encoded.indices step 12288) {
            val end = minOf(offset + 12288, encoded.length)
            val message = JSONObject().put("type", "camera-chunk")
                .put("index", offset / 12288).put("last", end == encoded.length)
                .put("data", encoded.substring(offset, end))
            if (!writeCameraMessage(current, message)) return
        }
    }

    private fun writeCameraMessage(current: Int, message: JSONObject): Boolean = synchronized(socket) {
        if (stopped || generation != current) return@synchronized false
        sendSessionMessage(socket, message)
        true
    }

    private fun close() {
        generation++
        val device = camera
        camera = null
        if (device != null) {
            runCatching { device.setPreviewCallbackWithBuffer(null) }
            runCatching { device.stopPreview() }
            runCatching { device.release() }
        }
        if (streaming) {
            streaming = false
            runCatching { sendSessionMessage(socket, JSONObject().put("type", "camera-stop")) }
        }
    }
}
