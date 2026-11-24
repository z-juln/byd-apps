package com.supershot.app

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mirrors the screen, but only copies a bitmap when a screenshot is requested.
 * The frame after the floating button hides is the one that gets saved.
 */
class ScreenGrabber(
    private val projection: MediaProjection,
    private val main: Handler,
) {
    private val thread = HandlerThread("supershot-grab").apply { start() }
    private val background = Handler(thread.looper)
    private val lock = Any()
    private val request = AtomicInteger(0)
    private val delivered = AtomicInteger(0)

    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var latest: Bitmap? = null
    private var frameWidth = 0
    private var frameHeight = 0

    fun start(width: Int, height: Int, dpi: Int) {
        background.post { open(width, height, dpi) }
    }

    fun resize(width: Int, height: Int, dpi: Int) {
        background.post { open(width, height, dpi) }
    }

    fun capture(done: (Bitmap?) -> Unit) {
        main.postDelayed({
            val target = request.incrementAndGet()
            attempt(target, 12, done)
        }, 120)
    }

    fun release() {
        background.post {
            display?.release()
            display = null
            reader?.close()
            reader = null
            synchronized(lock) {
                latest?.recycle()
                latest = null
            }
            thread.quitSafely()
        }
    }

    private fun attempt(target: Int, remaining: Int, done: (Bitmap?) -> Unit) {
        if (!thread.isAlive) {
            main.post { done(null) }
            return
        }
        val posted = runCatching {
            background.post {
                val ready = delivered.get() == target
                val copy = if (ready || remaining <= 0) copyLatest() else null
                main.post {
                    when {
                        ready && copy != null -> done(copy)
                        remaining <= 0 -> done(copy)
                        else -> main.postDelayed({ attempt(target, remaining - 1, done) }, 40)
                    }
                }
            }
        }
        if (posted.isFailure) main.post { done(null) }
    }

    private fun open(width: Int, height: Int, dpi: Int) {
        if (width <= 0 || height <= 0) return
        display?.release()
        reader?.close()
        frameWidth = width
        frameHeight = height
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            val pending = request.get()
            if (pending == 0 || pending == delivered.get()) {
                image.close()
                return@setOnImageAvailableListener
            }
            val bitmap = decode(image, frameWidth, frameHeight)
            image.close()
            if (bitmap != null) {
                publish(bitmap)
                delivered.set(pending)
            }
        }, background)
        display = projection.createVirtualDisplay(
            "supershot",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            background,
        )
    }

    private fun publish(bitmap: Bitmap) {
        synchronized(lock) {
            latest?.recycle()
            latest = bitmap
        }
    }

    private fun copyLatest(): Bitmap? = synchronized(lock) {
        latest?.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun decode(image: Image, width: Int, height: Int): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride
        if (pixelStride <= 0) return null
        val rowPadding = plane.rowStride - pixelStride * width
        val paddedWidth = width + (rowPadding / pixelStride).coerceAtLeast(0)
        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buffer)
        if (paddedWidth == width) return padded
        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
    }
}
