package com.supershot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Tool {
    CROP, PEN, MOSAIC, ARROW, BOX, OVAL, TEXT,
}

class EditorView(
    context: Context,
    private val bitmap: Bitmap,
    rangeMode: Boolean = true,
) : View(context) {
    var tool: Tool = Tool.CROP
    var adjustingRange: Boolean = rangeMode
    var color: Int = 0xFFFF3B30.toInt()
    var onTextPoint: ((Float, Float) -> Unit)? = null
    var onTextTargetChanged: ((Boolean) -> Unit)? = null
    var onHistoryChanged: (() -> Unit)? = null
    var textSize: Float = (bitmap.width / 28f).coerceIn(32f, 96f)
    private var strokeLevel: Int = 40

    private val crop = RectF()
    private val ops = mutableListOf<Op>()
    private val undoStack = mutableListOf<Edit>()
    private val redoStack = mutableListOf<Edit>()
    private val viewMatrix = Matrix()
    private val inverse = Matrix()

    private var userScale = 1f
    private var transX = 0f
    private var transY = 0f
    private var pinchDist = 0f
    private var pinchX = 0f
    private var pinchY = 0f
    private var pinching = false

    private var drag = Drag.NONE
    private var downBmp = PointF()
    private var cropAtDown = RectF()
    private var activePen: Pen? = null
    private var activeMosaic: Mosaic? = null
    private var activeArrow: Arrow? = null
    private var activeBox: Box? = null
    private var selectedLabel: Label? = null
    private var movingLabel: Label? = null
    private var labelDownX = 0f
    private var labelDownY = 0f
    private var sizeBeforeSlider: Float? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF3D7EFF.toInt()
    }
    private val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xCCFFFFFF.toInt()
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()

    init {
        isClickable = true
        crop.set(if (rangeMode) initialCrop() else fullRect())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rebuildMatrix()
    }

    fun undo() = pop(undoStack, redoStack, reverse = true)

    fun redo() = pop(redoStack, undoStack, reverse = false)

    fun resetCrop() {
        val full = fullRect()
        if (same(crop, full)) return
        push(Edit.CropChange(RectF(crop), full))
        crop.set(full)
        invalidate()
    }

    fun resetAll() {
        ops.clear()
        undoStack.clear()
        redoStack.clear()
        dropActive()
        selectedLabel = null
        movingLabel = null
        drag = Drag.NONE
        userScale = 1f
        transX = 0f
        transY = 0f
        textSize = (bitmap.width / 28f).coerceIn(32f, 96f)
        crop.set(initialCrop())
        invalidate()
        onTextTargetChanged?.invoke(false)
    }

    fun isFullCrop(): Boolean = same(crop, fullRect())

    fun hasTextSelection(): Boolean = selectedLabel != null

    fun strokeLevelProgress(): Int = strokeLevel.coerceIn(0, 100)

    fun setStrokeLevel(progress: Int) {
        strokeLevel = progress.coerceIn(0, 100)
    }

    fun textSizeProgress(): Int {
        val span = maxTextSize() - minTextSize()
        if (span <= 0f) return 0
        return ((textSize - minTextSize()) / span * 100f).roundToInt().coerceIn(0, 100)
    }

    fun beginTextSizeChange() {
        sizeBeforeSlider = selectedLabel?.size ?: textSize
    }

    fun setTextSizeProgress(progress: Int, commit: Boolean) {
        val size = minTextSize() + (maxTextSize() - minTextSize()) * (progress / 100f)
        val from = sizeBeforeSlider
        textSize = size
        val label = selectedLabel
        if (label != null) {
            if (commit && from != null && abs(from - size) > 0.5f) {
                push(Edit.TextGeom(label, label.x, label.y, from, label.x, label.y, size))
            }
            label.size = size
        }
        if (commit) sizeBeforeSlider = null
        invalidate()
    }

    fun placeText(x: Float, y: Float, text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        val op = Label(x, y, value, color, textSize)
        ops.add(op)
        push(Edit.Add(op))
        selectLabel(op)
        invalidate()
    }

    fun renderResult(): Bitmap {
        val left = crop.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = crop.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = crop.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = crop.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val out = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        drawOps(canvas, ops, null)
        return out
    }

    fun selectionBoundsInView(): RectF? = cropInView()?.let { RectF(it) }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF101114.toInt())
        rebuildMatrix()
        canvas.save()
        canvas.concat(viewMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        drawOps(canvas, ops, activeOp())
        canvas.restore()
        val rect = cropInView() ?: return
        canvas.save()
        canvas.clipOutRect(rect)
        canvas.drawColor(0x99000000.toInt())
        canvas.restore()
        border.strokeWidth = 3f * resources.displayMetrics.density
        canvas.drawRect(rect, border)
        if (!adjustingRange) return
        val radius = 16f * resources.displayMetrics.density
        handlePoints(rect).forEach { (_, point) ->
            canvas.drawCircle(point.x, point.y, radius, handle)
            canvas.drawCircle(point.x, point.y, radius, border)
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val grab = if (adjustingRange) {
            hitHandle(event.x, event.y) != Drag.NONE
        } else {
            val point = toBitmap(event.x, event.y)
            point != null && canDragTarget(point.x, point.y)
        }
        val type = if (grab) PointerIcon.TYPE_GRAB else PointerIcon.TYPE_ARROW
        pointerIcon = PointerIcon.getSystemIcon(context, type)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!adjustingRange && (event.pointerCount >= 2 || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)) {
            pinching = true
            if (drag != Drag.NONE) crop.set(cropAtDown)
            drag = Drag.NONE
            cancelTextMove()
            dropActive()
            pinch(event)
            return true
        }
        if (pinching) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
                pinchDist = 0f
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event.x, event.y)
            MotionEvent.ACTION_MOVE -> move(event.x, event.y)
            MotionEvent.ACTION_UP -> up(event.x, event.y)
            MotionEvent.ACTION_CANCEL -> {
                if (drag != Drag.NONE) crop.set(cropAtDown)
                drag = Drag.NONE
                cancelTextMove()
                dropActive()
                invalidate()
            }
        }
        return true
    }

    private fun down(x: Float, y: Float) {
        if (adjustingRange) {
            cropAtDown.set(crop)
            drag = hitHandle(x, y)
            val point = toBitmap(x, y) ?: return
            downBmp.set(point)
            return
        }
        val point = toBitmap(x, y) ?: return
        downBmp.set(point)
        val label = textOnEdge(point.x, point.y)
        if (label != null) {
            beginTextMove(label)
            return
        }
        val edge = hitCrop(point.x, point.y)
        val resizing = edge != Drag.NONE && edge != Drag.MOVE
        if (resizing || (tool == Tool.CROP && edge != Drag.NONE)) {
            cropAtDown.set(crop)
            drag = edge
            return
        }
        when (tool) {
            Tool.CROP -> {
                cropAtDown.set(crop)
                drag = hitCrop(point.x, point.y)
            }
            Tool.PEN -> activePen = Pen(mutableListOf(PointF(point.x, point.y)), color, penWidth())
            Tool.MOSAIC -> activeMosaic = Mosaic(mutableListOf()).also { stamp(it, point.x, point.y) }
            Tool.ARROW -> activeArrow = Arrow(point.x, point.y, point.x, point.y, color, penWidth())
            Tool.BOX, Tool.OVAL -> activeBox = Box(
                point.x, point.y, point.x, point.y, color, penWidth(), tool == Tool.OVAL,
            )
            Tool.TEXT -> onTextPoint?.invoke(point.x, point.y)
        }
        invalidate()
    }

    private fun move(x: Float, y: Float) {
        val point = toBitmap(x, y) ?: return
        val label = movingLabel
        if (label != null) {
            label.x = (labelDownX + point.x - downBmp.x).coerceIn(0f, bitmap.width.toFloat() - 4f)
            label.y = (labelDownY + point.y - downBmp.y).coerceIn(0f, (bitmap.height - label.size).coerceAtLeast(0f))
            invalidate()
            return
        }
        if (drag != Drag.NONE) {
            resizeCrop(point.x, point.y)
            invalidate()
            return
        }
        when (tool) {
            Tool.CROP -> Unit
            Tool.PEN -> activePen?.points?.add(PointF(point.x, point.y))
            Tool.MOSAIC -> activeMosaic?.let { stamp(it, point.x, point.y) }
            Tool.ARROW -> activeArrow?.apply { x2 = point.x; y2 = point.y }
            Tool.BOX, Tool.OVAL -> activeBox?.apply { x2 = point.x; y2 = point.y }
            Tool.TEXT -> Unit
        }
        invalidate()
    }

    private fun up(x: Float, y: Float) {
        val point = toBitmap(x, y)
        val movedLabel = movingLabel
        if (movedLabel != null) {
            if (abs(movedLabel.x - labelDownX) > 0.5f || abs(movedLabel.y - labelDownY) > 0.5f) {
                push(
                    Edit.TextGeom(
                        movedLabel,
                        labelDownX,
                        labelDownY,
                        movedLabel.size,
                        movedLabel.x,
                        movedLabel.y,
                        movedLabel.size,
                    ),
                )
            }
            movingLabel = null
            invalidate()
            return
        }
        if (drag != Drag.NONE) {
            if (point != null) resizeCrop(point.x, point.y)
            if (!adjustingRange && !same(crop, cropAtDown)) {
                push(Edit.CropChange(RectF(cropAtDown), RectF(crop)))
            }
            drag = Drag.NONE
            invalidate()
            return
        }
        when (tool) {
            Tool.CROP -> Unit
            Tool.PEN -> activePen?.let { pen ->
                if (pen.points.size >= 1) {
                    ops.add(pen)
                    push(Edit.Add(pen))
                }
            }
            Tool.MOSAIC -> activeMosaic?.let { mosaic ->
                if (mosaic.stamps.isNotEmpty()) {
                    ops.add(mosaic)
                    push(Edit.Add(mosaic))
                }
            }
            Tool.ARROW -> activeArrow?.let { arrow ->
                if (hypot(arrow.x2 - arrow.x1, arrow.y2 - arrow.y1) > 8f) {
                    ops.add(arrow)
                    push(Edit.Add(arrow))
                }
            }
            Tool.BOX, Tool.OVAL -> activeBox?.let { box ->
                if (abs(box.x2 - box.x1) > 8f || abs(box.y2 - box.y1) > 8f) {
                    ops.add(box)
                    push(Edit.Add(box))
                }
            }
            Tool.TEXT -> Unit
        }
        dropActive()
        invalidate()
    }

    private fun resizeCrop(x: Float, y: Float) {
        val dx = x - downBmp.x
        val dy = y - downBmp.y
        val src = cropAtDown
        val limit = minSize()
        var left = src.left
        var top = src.top
        var right = src.right
        var bottom = src.bottom
        when (drag) {
            Drag.MOVE -> {
                val width = src.width()
                val height = src.height()
                left = (src.left + dx).coerceIn(0f, bitmap.width - width)
                top = (src.top + dy).coerceIn(0f, bitmap.height - height)
                right = left + width
                bottom = top + height
            }
            Drag.L, Drag.TL, Drag.BL -> left = (src.left + dx).coerceIn(0f, src.right - limit)
            else -> Unit
        }
        when (drag) {
            Drag.R, Drag.TR, Drag.BR -> right = (src.right + dx).coerceIn(src.left + limit, bitmap.width.toFloat())
            else -> Unit
        }
        when (drag) {
            Drag.T, Drag.TL, Drag.TR -> top = (src.top + dy).coerceIn(0f, src.bottom - limit)
            else -> Unit
        }
        when (drag) {
            Drag.B, Drag.BL, Drag.BR -> bottom = (src.bottom + dy).coerceIn(src.top + limit, bitmap.height.toFloat())
            else -> Unit
        }
        crop.set(left, top, right, bottom)
    }

    private fun hitCrop(x: Float, y: Float): Drag {
        val slop = touchSlop()
        val nearL = abs(x - crop.left) <= slop
        val nearR = abs(x - crop.right) <= slop
        val nearT = abs(y - crop.top) <= slop
        val nearB = abs(y - crop.bottom) <= slop
        val inX = x >= crop.left - slop && x <= crop.right + slop
        val inY = y >= crop.top - slop && y <= crop.bottom + slop
        return when {
            nearL && nearT -> Drag.TL
            nearR && nearT -> Drag.TR
            nearL && nearB -> Drag.BL
            nearR && nearB -> Drag.BR
            nearL && inY -> Drag.L
            nearR && inY -> Drag.R
            nearT && inX -> Drag.T
            nearB && inX -> Drag.B
            crop.contains(x, y) -> Drag.MOVE
            else -> Drag.NONE
        }
    }

    private fun pinch(event: MotionEvent) {
        if (event.pointerCount < 2) {
            pinchDist = 0f
            return
        }
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val midX = (event.getX(0) + event.getX(1)) / 2f
        val midY = (event.getY(0) + event.getY(1)) / 2f
        if (pinchDist > 0f) {
            userScale = (userScale * (dist / pinchDist)).coerceIn(1f, 6f)
            if (userScale <= 1.02f) {
                userScale = 1f
                transX = 0f
                transY = 0f
            } else {
                transX += midX - pinchX
                transY += midY - pinchY
                clampPan()
            }
            rebuildMatrix()
            invalidate()
        }
        pinchDist = dist
        pinchX = midX
        pinchY = midY
    }

    private fun stamp(mosaic: Mosaic, x: Float, y: Float) {
        val size = blockSize()
        val last = mosaic.stamps.lastOrNull()
        if (last != null && hypot(x - last.x, y - last.y) < size * 0.55f) return
        val px = x.toInt().coerceIn(0, bitmap.width - 1)
        val py = y.toInt().coerceIn(0, bitmap.height - 1)
        mosaic.stamps.add(Stamp(x, y, bitmap.getPixel(px, py), size))
    }

    private fun drawOps(canvas: Canvas, list: List<Op>, active: Op?) {
        list.forEach { drawOp(canvas, it) }
        if (active != null) drawOp(canvas, active)
    }

    private fun drawOp(canvas: Canvas, op: Op) {
        when (op) {
            is Pen -> {
                if (op.points.isEmpty()) return
                stroke.color = op.color
                stroke.strokeWidth = op.width
                if (op.points.size == 1) {
                    canvas.drawCircle(op.points[0].x, op.points[0].y, op.width / 2f, stroke)
                    return
                }
                path.reset()
                path.moveTo(op.points[0].x, op.points[0].y)
                for (index in 1 until op.points.size) {
                    path.lineTo(op.points[index].x, op.points[index].y)
                }
                canvas.drawPath(path, stroke)
            }
            is Mosaic -> {
                op.stamps.forEach { stamp ->
                    fill.color = stamp.color
                    val half = stamp.size / 2f
                    canvas.drawRect(stamp.x - half, stamp.y - half, stamp.x + half, stamp.y + half, fill)
                }
            }
            is Arrow -> {
                stroke.color = op.color
                stroke.strokeWidth = op.width
                canvas.drawLine(op.x1, op.y1, op.x2, op.y2, stroke)
                val angle = atan2(op.y2 - op.y1, op.x2 - op.x1)
                val length = op.width * 5f
                val spread = 2.6
                canvas.drawLine(
                    op.x2,
                    op.y2,
                    op.x2 + length * cos(angle + spread).toFloat(),
                    op.y2 + length * sin(angle + spread).toFloat(),
                    stroke,
                )
                canvas.drawLine(
                    op.x2,
                    op.y2,
                    op.x2 + length * cos(angle - spread).toFloat(),
                    op.y2 + length * sin(angle - spread).toFloat(),
                    stroke,
                )
            }
            is Box -> {
                stroke.color = op.color
                stroke.strokeWidth = op.width
                val rect = RectF(
                    min(op.x1, op.x2),
                    min(op.y1, op.y2),
                    max(op.x1, op.x2),
                    max(op.y1, op.y2),
                )
                if (op.oval) canvas.drawOval(rect, stroke) else canvas.drawRect(rect, stroke)
            }
            is Label -> {
                textPaint.color = op.color
                textPaint.textSize = op.size
                val bounds = labelBounds(op)
                boxStroke.color = if (op == selectedLabel) 0xFF3D7EFF.toInt() else 0xCCFFFFFF.toInt()
                boxStroke.strokeWidth = (bitmap.width / 480f).coerceIn(2f, 8f)
                canvas.drawRect(bounds, boxStroke)
                canvas.drawText(op.text, op.x, op.y + op.size, textPaint)
            }
        }
    }

    private fun activeOp(): Op? = activePen ?: activeMosaic ?: activeArrow ?: activeBox

    private fun dropActive() {
        activePen = null
        activeMosaic = null
        activeArrow = null
        activeBox = null
    }

    private fun push(edit: Edit) {
        undoStack.add(edit)
        redoStack.clear()
        onHistoryChanged?.invoke()
    }

    private fun pop(from: MutableList<Edit>, onto: MutableList<Edit>, reverse: Boolean) {
        if (from.isEmpty()) return
        val edit = from.removeAt(from.lastIndex)
        when (edit) {
            is Edit.Add -> {
                if (reverse) {
                    ops.remove(edit.op)
                    if (edit.op == selectedLabel) selectLabel(null)
                } else {
                    ops.add(edit.op)
                }
            }
            is Edit.CropChange -> crop.set(if (reverse) edit.from else edit.to)
            is Edit.TextGeom -> {
                edit.label.x = if (reverse) edit.fromX else edit.toX
                edit.label.y = if (reverse) edit.fromY else edit.toY
                edit.label.size = if (reverse) edit.fromSize else edit.toSize
                if (selectedLabel == edit.label) {
                    textSize = edit.label.size
                    onTextTargetChanged?.invoke(true)
                }
            }
        }
        onto.add(edit)
        invalidate()
        onHistoryChanged?.invoke()
    }

    private fun toBitmap(x: Float, y: Float): PointF? {
        if (!viewMatrix.invert(inverse)) return null
        val point = floatArrayOf(x, y)
        inverse.mapPoints(point)
        return PointF(point[0], point[1])
    }

    private fun rebuildMatrix() {
        val fit = fitScale()
        val dx = (width - bitmap.width * fit) / 2f + transX
        val dy = (height - bitmap.height * fit) / 2f + transY
        viewMatrix.setScale(fit, fit)
        viewMatrix.postTranslate(dx, dy)
    }

    private fun fitScale(): Float {
        if (width == 0 || height == 0 || bitmap.width == 0 || bitmap.height == 0) return 1f
        val base = min(width / bitmap.width.toFloat(), height / bitmap.height.toFloat())
        return base * userScale
    }

    private fun clampPan() {
        val fit = fitScale()
        val extraX = max(0f, bitmap.width * fit - width) / 2f
        val extraY = max(0f, bitmap.height * fit - height) / 2f
        transX = transX.coerceIn(-extraX, extraX)
        transY = transY.coerceIn(-extraY, extraY)
    }

    private fun selectLabel(label: Label?) {
        val changed = selectedLabel != label
        selectedLabel = label
        if (label != null) textSize = label.size
        if (changed) onTextTargetChanged?.invoke(label != null)
    }

    private fun beginTextMove(label: Label) {
        movingLabel = label
        labelDownX = label.x
        labelDownY = label.y
        selectLabel(label)
        invalidate()
    }

    private fun cancelTextMove() {
        val label = movingLabel ?: return
        label.x = labelDownX
        label.y = labelDownY
        movingLabel = null
    }

    private fun canDragTarget(x: Float, y: Float): Boolean {
        if (textOnEdge(x, y) != null) return true
        return tool != Tool.CROP && !same(crop, fullRect()) && onBorder(crop, x, y)
    }

    private fun textOnEdge(x: Float, y: Float): Label? {
        for (index in ops.lastIndex downTo 0) {
            val label = ops[index] as? Label ?: continue
            if (onBorder(labelBounds(label), x, y)) return label
        }
        return null
    }

    private fun labelBounds(op: Label): RectF {
        textPaint.textSize = op.size
        val width = textPaint.measureText(op.text).coerceAtLeast(op.size)
        val pad = op.size * 0.18f
        return RectF(op.x - pad, op.y - pad, op.x + width + pad, op.y + op.size + pad)
    }

    private fun onBorder(rect: RectF, x: Float, y: Float): Boolean {
        val slop = touchSlop()
        val outer = RectF(rect)
        outer.inset(-slop, -slop)
        if (!outer.contains(x, y)) return false
        val inner = RectF(rect)
        inner.inset(slop, slop)
        if (inner.width() > 0f && inner.height() > 0f && inner.contains(x, y)) return false
        return true
    }

    private fun minTextSize(): Float = (bitmap.width / 48f).coerceIn(20f, 40f)

    private fun maxTextSize(): Float = (bitmap.width / 8f).coerceIn(72f, 240f)

    private fun touchSlop(): Float {
        val fit = fitScale()
        if (fit <= 0f) return 48f
        return 28f * resources.displayMetrics.density / fit
    }

    private fun penWidth(): Float {
        val minWidth = (bitmap.width / 500f).coerceIn(2f, 6f)
        val maxWidth = (bitmap.width / 40f).coerceIn(18f, 72f)
        return minWidth + (maxWidth - minWidth) * (strokeLevel.coerceIn(0, 100) / 100f)
    }

    private fun blockSize(): Float {
        val minBlock = (bitmap.width / 90f).coerceIn(8f, 20f)
        val maxBlock = (bitmap.width / 14f).coerceIn(40f, 140f)
        return minBlock + (maxBlock - minBlock) * (strokeLevel.coerceIn(0, 100) / 100f)
    }

    private fun minSize(): Float = (bitmap.width / 16f).coerceAtLeast(48f)

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    private fun cropInView(): RectF? {
        if (width == 0 || height == 0) return null
        rebuildMatrix()
        if (!viewMatrix.invert(inverse)) return null
        val mapped = floatArrayOf(crop.left, crop.top, crop.right, crop.bottom)
        viewMatrix.mapPoints(mapped)
        return RectF(mapped[0], mapped[1], mapped[2], mapped[3])
    }

    private fun handlePoints(rect: RectF): List<Pair<Drag, PointF>> {
        val margin = 56f * resources.displayMetrics.density
        val maxX = (width - margin).coerceAtLeast(margin)
        val maxY = (height - margin).coerceAtLeast(margin)
        val raw = listOf(
            Drag.TL to PointF(rect.left, rect.top),
            Drag.TR to PointF(rect.right, rect.top),
            Drag.BL to PointF(rect.left, rect.bottom),
            Drag.BR to PointF(rect.right, rect.bottom),
            Drag.L to PointF(rect.left, rect.centerY()),
            Drag.R to PointF(rect.right, rect.centerY()),
            Drag.T to PointF(rect.centerX(), rect.top),
            Drag.B to PointF(rect.centerX(), rect.bottom),
        )
        return raw.map { (drag, point) ->
            drag to PointF(point.x.coerceIn(margin, maxX), point.y.coerceIn(margin, maxY))
        }
    }

    private fun hitHandle(x: Float, y: Float): Drag {
        val rect = cropInView() ?: return Drag.NONE
        val radius = 36f * resources.displayMetrics.density
        var best = Drag.NONE
        var bestDistance = radius
        handlePoints(rect).forEach { (drag, point) ->
            val distance = hypot(x - point.x, y - point.y)
            if (distance <= bestDistance) {
                best = drag
                bestDistance = distance
            }
        }
        if (best == Drag.NONE && rect.contains(x, y)) return Drag.MOVE
        return best
    }

    private fun fullRect() = RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())

    private fun initialCrop(): RectF {
        val full = fullRect()
        val margin = (56f * resources.displayMetrics.density)
            .coerceAtMost(min(full.width(), full.height()) / 6f)
        return RectF(margin, margin, full.right - margin, full.bottom - margin)
    }

    private fun same(a: RectF, b: RectF): Boolean {
        return abs(a.left - b.left) < 0.5f &&
            abs(a.top - b.top) < 0.5f &&
            abs(a.right - b.right) < 0.5f &&
            abs(a.bottom - b.bottom) < 0.5f
    }

}

private enum class Drag { NONE, MOVE, L, R, T, B, TL, TR, BL, BR }

private sealed class Edit {
    class Add(val op: Op) : Edit()
    class CropChange(val from: RectF, val to: RectF) : Edit()
    class TextGeom(
        val label: Label,
        val fromX: Float,
        val fromY: Float,
        val fromSize: Float,
        val toX: Float,
        val toY: Float,
        val toSize: Float,
    ) : Edit()
}

private sealed class Op
private class Pen(val points: MutableList<PointF>, val color: Int, val width: Float) : Op()
private class Stamp(val x: Float, val y: Float, val color: Int, val size: Float)
private class Mosaic(val stamps: MutableList<Stamp>) : Op()
private class Arrow(
    val x1: Float,
    val y1: Float,
    var x2: Float,
    var y2: Float,
    val color: Int,
    val width: Float,
) : Op()
private class Box(
    val x1: Float,
    val y1: Float,
    var x2: Float,
    var y2: Float,
    val color: Int,
    val width: Float,
    val oval: Boolean = false,
) : Op()
private class Label(var x: Float, var y: Float, val text: String, val color: Int, var size: Float) : Op()
