package com.bydshot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

/**
 * Full-screen shutter plus a preview card, so a single tap is visible
 * without relying on the save toast.
 */
class ShotFeedback(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private var root: View? = null
    private var preview: Bitmap? = null
    private var generation = 0

    fun show(source: Bitmap) {
        dismiss()
        val token = ++generation
        val density = context.resources.displayMetrics.density
        val maxW = (context.resources.displayMetrics.widthPixels * 0.42f).toInt().coerceAtLeast(1)
        val maxH = (context.resources.displayMetrics.heightPixels * 0.42f).toInt().coerceAtLeast(1)
        val scale = min(maxW / source.width.toFloat(), maxH / source.height.toFloat())
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val thumb = if (scaled === source) source.copy(Bitmap.Config.ARGB_8888, false) else scaled
        preview = thumb

        val flash = View(context).apply {
            setBackgroundColor(Color.WHITE)
            alpha = 0.88f
        }
        val image = ImageView(context).apply {
            setImageBitmap(thumb)
            scaleType = ImageView.ScaleType.FIT_XY
            clipRound(16f * density)
        }
        val caption = TextView(context).apply {
            text = context.getString(R.string.shot_taken)
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, (10 * density).toInt(), 0, (12 * density).toInt())
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            val pad = (7 * density).toInt()
            setPadding(pad, pad, pad, 0)
            clipRound(22f * density)
            alpha = 0f
            scaleX = 0.94f
            scaleY = 0.94f
            addView(image, LinearLayout.LayoutParams(width, height))
            addView(caption, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            caption.setBackgroundColor(0xFF1C1E24.toInt())
        }
        val frame = FrameLayout(context).apply {
            addView(flash, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            addView(card, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ))
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        )
        try {
            windowManager.addView(frame, params)
        } catch (_: Exception) {
            thumb.recycle()
            preview = null
            return
        }
        root = frame
        frame.post {
            flash.animate().alpha(0f).setDuration(280).start()
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
        }
        frame.postDelayed({
            if (token == generation) dismiss()
        }, 1200)
    }

    fun dismiss() {
        generation++
        val view = root
        root = null
        if (view != null && view.parent != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        preview?.recycle()
        preview = null
    }

    private fun View.clipRound(radius: Float) {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
    }
}
