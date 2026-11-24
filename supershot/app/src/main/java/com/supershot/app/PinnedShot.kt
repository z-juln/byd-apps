package com.supershot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import kotlin.math.roundToInt

class PinnedShot(
    private val context: Context,
    private val windowManager: WindowManager,
    bitmap: Bitmap,
    private val onRemoved: (PinnedShot) -> Unit,
) {
    private val bitmap = bitmap
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null

    fun show(bounds: RectF, screenWidth: Int, screenHeight: Int): Boolean {
        val density = context.resources.displayMetrics.density
        val imageWidth = bounds.width().roundToInt().coerceAtLeast(1)
        val imageHeight = bounds.height().roundToInt().coerceAtLeast(1)
        val border = (3 * density).toInt().coerceAtLeast(2)
        val deleteSize = (36 * density).toInt()

        val image = ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_XY
        }
        val delete = ImageButton(context).apply {
            setImageResource(R.drawable.ic_close)
            contentDescription = context.getString(R.string.delete_pin)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE0222228.toInt())
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.WHITE)
            }
            setOnClickListener { dismiss() }
        }
        val frame = FrameLayout(context).apply {
            foreground = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(border, 0xFF3D7EFF.toInt())
            }
            foregroundGravity = Gravity.FILL
            addView(image, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            addView(delete, FrameLayout.LayoutParams(deleteSize, deleteSize, Gravity.TOP or Gravity.END).apply {
                topMargin = (6 * density).toInt()
                marginEnd = (6 * density).toInt()
            })
        }
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bounds.left.roundToInt().coerceIn(0, (screenWidth - imageWidth).coerceAtLeast(0))
            y = bounds.top.roundToInt().coerceIn(0, (screenHeight - imageHeight).coerceAtLeast(0))
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                setFitInsetsIgnoringVisibility(true)
            }
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        enableDrag(image, frame, layout, screenWidth, screenHeight)
        return try {
            windowManager.addView(frame, layout)
            root = frame
            params = layout
            true
        } catch (_: Exception) {
            false
        }
    }

    fun setVisible(visible: Boolean) {
        root?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun dismiss() {
        val view = root ?: return
        root = null
        if (view.parent != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        if (!bitmap.isRecycled) bitmap.recycle()
        onRemoved(this)
    }

    private fun enableDrag(
        image: View,
        frame: FrameLayout,
        layout: WindowManager.LayoutParams,
        screenWidth: Int,
        screenHeight: Int,
    ) {
        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        image.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originX = layout.x
                    originY = layout.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val width = frame.width.coerceAtLeast(1)
                    val height = frame.height.coerceAtLeast(1)
                    layout.x = (originX + (event.rawX - startX).toInt()).coerceIn(0, (screenWidth - width).coerceAtLeast(0))
                    layout.y = (originY + (event.rawY - startY).toInt()).coerceIn(0, (screenHeight - height).coerceAtLeast(0))
                    try {
                        windowManager.updateViewLayout(frame, layout)
                    } catch (_: Exception) {
                    }
                    true
                }
                else -> true
            }
        }
    }
}
