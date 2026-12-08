package com.byd.splitpatcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.Editable
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText
import java.util.regex.Pattern

/**
 * Lightweight XML code editor with syntax highlighting and red wavy squiggle underline
 * for syntax/validation errors.
 */
class XmlCodeEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle,
) : AppCompatEditText(context, attrs, defStyleAttr) {

    private var errorStart: Int = -1
    private var errorEnd: Int = -1

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEF4444.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val wavePath = Path()

    private val commentPattern = Pattern.compile("<!--[\\s\\S]*?-->")
    private val tagPattern = Pattern.compile("</?[a-zA-Z0-9_:-]+|/?>")
    private val attrPattern = Pattern.compile("\\b[a-zA-Z0-9_:-]+(?==)")
    private val valuePattern = Pattern.compile("\"[^\"]*\"")

    fun setErrorRange(start: Int, end: Int) {
        errorStart = start
        errorEnd = end
        invalidate()
    }

    fun clearErrorRange() {
        errorStart = -1
        errorEnd = -1
        invalidate()
    }

    fun applySyntaxHighlight() {
        val editable: Editable = text ?: return
        val existing = editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
        for (span in existing) {
            editable.removeSpan(span)
        }

        val content = editable.toString()
        applyColor(editable, tagPattern, content, 0xFF60A5FA.toInt())      // Blue tags
        applyColor(editable, attrPattern, content, 0xFF38BDF8.toInt())     // Cyan attrs
        applyColor(editable, valuePattern, content, 0xFFFBBF24.toInt())    // Amber strings
        applyColor(editable, commentPattern, content, 0xFF64748B.toInt())  // Muted comments
    }

    private fun applyColor(editable: Editable, pattern: Pattern, content: String, color: Int) {
        val matcher = pattern.matcher(content)
        while (matcher.find()) {
            editable.setSpan(
                ForegroundColorSpan(color),
                matcher.start(),
                matcher.end(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val textLen = text?.length ?: 0
        if (errorStart < 0 || errorEnd <= errorStart || textLen == 0) return
        val lyt = layout ?: return

        val safeStart = errorStart.coerceIn(0, textLen)
        val safeEnd = errorEnd.coerceIn(safeStart, textLen)
        val startLine = lyt.getLineForOffset(safeStart)
        val endLine = lyt.getLineForOffset(safeEnd)

        val padLeft = totalPaddingLeft.toFloat()
        val padTop = totalPaddingTop.toFloat()

        for (line in startLine..endLine) {
            val lineStartOff = if (line == startLine) safeStart else lyt.getLineStart(line)
            val lineEndOff = if (line == endLine) safeEnd else lyt.getLineEnd(line)
            val startX = padLeft + lyt.getPrimaryHorizontal(lineStartOff)
            val endX = if (lineEndOff > lineStartOff) {
                padLeft + lyt.getPrimaryHorizontal(lineEndOff)
            } else {
                startX + 40f
            }
            val baseY = padTop + lyt.getLineBottom(line).toFloat() - 2f
            drawWavyLine(canvas, startX, endX.coerceAtLeast(startX + 24f), baseY)
        }
    }

    private fun drawWavyLine(canvas: Canvas, startX: Float, endX: Float, y: Float) {
        wavePath.reset()
        val step = 8f
        val amp = 3f
        var x = startX
        var up = true
        wavePath.moveTo(x, y)
        while (x < endX) {
            val nextX = (x + step).coerceAtMost(endX)
            val midX = (x + nextX) / 2f
            val peakY = if (up) y - amp else y + amp
            wavePath.quadTo(midX, peakY, nextX, y)
            x = nextX
            up = !up
        }
        canvas.drawPath(wavePath, wavePaint)
    }
}
