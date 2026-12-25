package com.zlo.mobile.feature.connect

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.math.abs
import kotlin.math.max

/**
 * The back camera into [view], and the text of the first QR code in it to [onText], once, on the main
 * thread. A camera that can't be opened leaves the view dark: the address field is one step back.
 */
internal class QrCamera(private val context: Context, private val view: TextureView, private val onText: (String) -> Unit) {
    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var frames: ImageReader? = null
    private var told = false

    fun start() {
        if (thread != null || told) return
        val worker = HandlerThread("qr").also { it.start() }
        thread = worker
        val handler = Handler(worker.looper)
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = open(handler)
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
        if (view.isAvailable) open(handler)
    }

    fun stop() {
        view.surfaceTextureListener = null
        val worker = thread ?: return
        thread = null
        // Closed behind whatever its thread still does, so that nothing reads a frame that is gone.
        Handler(worker.looper).post {
            runCatching { device?.close() }
            runCatching { frames?.close() }
            device = null
            frames = null
            worker.quitSafely()
        }
    }

    @SuppressLint("MissingPermission") // the panel shows this only once it is granted
    private fun open(handler: Handler) {
        val manager = context.getSystemService(CameraManager::class.java) ?: return
        runCatching {
            val id = manager.cameraIdList.let { all ->
                all.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
                    ?: all.firstOrNull()
            } ?: return
            val facts = manager.getCameraCharacteristics(id)
            val sizes = facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888) ?: return
            // Enough for a code across a room, little enough to decode every frame.
            val size = sizes.minByOrNull { abs(it.width * it.height - 1280 * 720) } ?: return
            fill(size)
            val texture = view.surfaceTexture ?: return
            texture.setDefaultBufferSize(size.width, size.height)
            val shown = Surface(texture)
            val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            val decoder = QrDecoder()
            reader.setOnImageAvailableListener({ r ->
                val text = runCatching { r.acquireLatestImage()?.use(decoder::decode) }.getOrNull()
                if (text != null) view.post {
                    if (!told && thread != null) {
                        told = true
                        onText(text)
                    }
                }
            }, handler)
            frames = reader
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (thread == null) return camera.close()
                    device = camera
                    runCatching { stream(camera, shown, reader.surface, facts, handler) }
                }

                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) = camera.close()
            }, handler)
        }
    }

    @Suppress("DEPRECATION") // its replacement needs Android 9
    private fun stream(camera: CameraDevice, shown: Surface, read: Surface, facts: CameraCharacteristics, handler: Handler) {
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(shown)
            addTarget(read)
            val focus = facts.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
            if (CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in focus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }.build()
        camera.createCaptureSession(listOf(shown, read), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                runCatching { session.setRepeatingRequest(request, null, handler) }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) = Unit
        }, handler)
    }

    /** The picture covers the square, whichever way the phone is held. */
    private fun fill(size: Size) = view.post {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w == 0f || h == 0f) return@post
        val turn = view.display?.rotation ?: Surface.ROTATION_0
        val whole = RectF(0f, 0f, w, h)
        val matrix = Matrix()
        if (turn == Surface.ROTATION_90 || turn == Surface.ROTATION_270) {
            val buffer = RectF(0f, 0f, size.height.toFloat(), size.width.toFloat())
            buffer.offset(whole.centerX() - buffer.centerX(), whole.centerY() - buffer.centerY())
            matrix.setRectToRect(whole, buffer, Matrix.ScaleToFit.FILL)
            val scale = max(h / size.height, w / size.width)
            matrix.postScale(scale, scale, whole.centerX(), whole.centerY())
            matrix.postRotate(90f * (turn - 2), whole.centerX(), whole.centerY())
        } else {
            val scale = max(w / size.height, h / size.width)
            matrix.setScale(size.height * scale / w, size.width * scale / h, whole.centerX(), whole.centerY())
            if (turn == Surface.ROTATION_180) matrix.postRotate(180f, whole.centerX(), whole.centerY())
        }
        view.setTransform(matrix)
    }
}

/** A QR code in the brightness plane of a frame. */
private class QrDecoder {
    private val reader = QRCodeReader()
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)
    private var data = ByteArray(0)

    fun decode(image: Image): String? {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        if (data.size != w * h) data = ByteArray(w * h)
        val buffer = plane.buffer
        for (y in 0 until h) {
            buffer.position(y * plane.rowStride)
            buffer.get(data, y * w, w)
        }
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false))), hints).text
        } catch (_: ReaderException) {
            null
        }
    }
}
