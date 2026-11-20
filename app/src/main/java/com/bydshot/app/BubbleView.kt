package com.bydshot.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

class BubbleView(context: Context) : View(context) {
    var onSingle: () -> Unit = {}
    var onDouble: () -> Unit = {}
    var onLong: () -> Unit = {}
    var onDrag: (distanceX: Float, distanceY: Float) -> Unit = { _, _ -> }
    var onDragEnd: () -> Unit = {}

    private var highlight = false
    private var dragging = false
    private var suppressLongPress = false
    private var doubleTapDown = false
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF21C1E24.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.WHITE
    }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
        strokeCap = Paint.Cap.SQUARE
        color = Color.WHITE
    }
    private val detector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                // onDown runs after onDoubleTap for the second press. Keep that
                // press from turning into a long-press exit once the button hides.
                if (!doubleTapDown) suppressLongPress = false
                doubleTapDown = false
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingle()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTapDown = true
                suppressLongPress = true
                onDouble()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!dragging && !suppressLongPress) onLong()
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                dragging = true
                onDrag(distanceX, distanceY)
                return true
            }
        },
    )

    init {
        contentDescription = "截图"
    }

    fun flashSaved() {
        highlight = true
        invalidate()
        postDelayed({
            highlight = false
            invalidate()
        }, 700)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        detector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (dragging) onDragEnd()
            dragging = false
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val size = width.toFloat().coerceAtMost(height.toFloat())
        val cx = width / 2f
        val cy = height / 2f
        val radius = size / 2f - ring.strokeWidth
        ring.color = if (highlight) 0xFF3DDC84.toInt() else Color.WHITE
        canvas.drawCircle(cx, cy, radius, fill)
        canvas.drawCircle(cx, cy, radius, ring)
        val inset = size * 0.30f
        val arm = size * 0.15f
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val right = left + size
        val bottom = top + size
        canvas.drawLine(left + inset, top + inset, left + inset + arm, top + inset, icon)
        canvas.drawLine(left + inset, top + inset, left + inset, top + inset + arm, icon)
        canvas.drawLine(right - inset, top + inset, right - inset - arm, top + inset, icon)
        canvas.drawLine(right - inset, top + inset, right - inset, top + inset + arm, icon)
        canvas.drawLine(left + inset, bottom - inset, left + inset + arm, bottom - inset, icon)
        canvas.drawLine(left + inset, bottom - inset, left + inset, bottom - inset - arm, icon)
        canvas.drawLine(right - inset, bottom - inset, right - inset - arm, bottom - inset, icon)
        canvas.drawLine(right - inset, bottom - inset, right - inset, bottom - inset - arm, icon)
    }
}
