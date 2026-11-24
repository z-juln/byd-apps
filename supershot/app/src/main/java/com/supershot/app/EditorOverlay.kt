package com.supershot.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.setPadding

class EditorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onSave: (Bitmap) -> Unit,
    private val onCancel: () -> Unit,
    private val onPin: (Bitmap, android.graphics.RectF) -> Unit,
    private val onSaveFailed: () -> Unit,
) {
    private var root: FrameLayout? = null
    private var source: Bitmap? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var colorRow: LinearLayout? = null
    private var sizeRow: LinearLayout? = null
    private var strokeRow: LinearLayout? = null
    private var strokeLabel: TextView? = null
    private var strokeSeek: SeekBar? = null
    private var textRow: LinearLayout? = null
    private var sizeSeek: SeekBar? = null
    private var syncingSeek = false

    fun isShowing(): Boolean = root != null

    fun setWindowVisible(visible: Boolean) {
        val view = root ?: return
        val params = windowParams ?: return
        if (visible) {
            if (view.parent == null) windowManager.addView(view, params)
            view.visibility = android.view.View.VISIBLE
        } else if (view.parent != null) {
            windowManager.removeView(view)
        }
    }

    fun show(bitmap: Bitmap) {
        if (root != null) dismiss()
        val editor = EditorView(context, bitmap)
        editorView = editor
        val text = textRow()
        val colors = colorRow()
        val sizes = sizeRow()
        val strokes = strokeRow()
        val bar = toolbar()
        val panel = chromePanel().apply {
            addView(bar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(colors, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(strokes, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(sizes, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(text, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }
        colorRow = colors
        sizeRow = sizes
        strokeRow = strokes
        textRow = text
        val (screenWidth, screenHeight) = screenPixels()
        val frame = FrameLayout(context)
        frame.addView(editor, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        val panelParams = placePanel(bar, screenWidth)
        frame.addView(panel, panelParams)
        var panelPlaced = false
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            if (!panelPlaced) {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                panelParams.topMargin = bars.top + dp(12)
                panelParams.leftMargin = bars.left + dp(16)
                panel.layoutParams = panelParams
                panelPlaced = true
            }
            insets
        }
        enablePanelDrag(panel, panelParams, frame) { panelPlaced = true }
        val params = WindowManager.LayoutParams(
            screenWidth,
            screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                setFitInsetsIgnoringVisibility(true)
            }
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        windowManager.addView(frame, params)
        root = frame
        windowParams = params
        source = bitmap
        bindEditor(editor)
    }

    fun dismiss() {
        val view = root ?: return
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
        if (view.parent != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        root = null
        windowParams = null
        source?.recycle()
        source = null
        toolButtons.clear()
        colorRow = null
        sizeRow = null
        strokeRow = null
        strokeLabel = null
        strokeSeek = null
        textRow = null
        sizeSeek = null
        toolScroll = null
        edited?.recycle()
        edited = null
        editorView = null
        undoButton = null
        redoButton = null
    }

    private val toolButtons = linkedMapOf<Tool, ImageButton>()
    private var toolScroll: HorizontalScrollView? = null
    private var editorView: EditorView? = null
    private var edited: Bitmap? = null
    private var undoButton: ImageButton? = null
    private var redoButton: ImageButton? = null
    private var textAt: ((Float, Float) -> Unit)? = null

    private fun toolbar(): LinearLayout {
        val tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addTool(tool: Tool, icon: Int, description: Int) {
            val button = iconButton(icon, description)
            button.setOnClickListener { useTool(tool) }
            toolButtons[tool] = button
            tools.addView(button)
        }
        addTool(Tool.PEN, R.drawable.ic_tool_pen, R.string.tool_pen)
        addTool(Tool.MOSAIC, R.drawable.ic_tool_mosaic, R.string.tool_mosaic)
        addTool(Tool.ARROW, R.drawable.ic_tool_arrow, R.string.tool_arrow)
        addTool(Tool.BOX, R.drawable.ic_tool_box, R.string.tool_box)
        addTool(Tool.OVAL, R.drawable.ic_tool_oval, R.string.tool_oval)
        addTool(Tool.TEXT, R.drawable.ic_tool_text, R.string.tool_text)
        val undo = iconButton(R.drawable.ic_tool_undo, R.string.tool_undo)
        undo.setOnClickListener { editorView?.undo() }
        undoButton = undo
        tools.addView(undo)
        val redo = iconButton(R.drawable.ic_tool_redo, R.string.tool_redo)
        redo.setOnClickListener { editorView?.redo() }
        redoButton = redo
        tools.addView(redo)
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools)
        }
        toolScroll = scroll
        val pin = iconButton(R.drawable.ic_tool_pin, R.string.tool_pin)
        pin.setOnClickListener { pinCurrent() }
        val cancel = chipButton(context.getString(R.string.cancel), filled = false)
        cancel.setOnClickListener { onCancel() }
        val save = chipButton(context.getString(R.string.save), filled = true)
        save.setOnClickListener { deliver(onSave) }
        return actionBar(scroll, pin, cancel, save)
    }

    private fun useTool(tool: Tool) {
        if (!confirmRange()) return
        val editor = editorView ?: return
        selectTool(editor, tool, toolButtons)
    }

    private fun pinCurrent() {
        val editor = editorView ?: return
        val bounds = editor.selectionBoundsInView() ?: return
        val result = try {
            editor.renderResult()
        } catch (_: Exception) {
            onSaveFailed()
            return
        }
        onPin(result, bounds)
    }

    private fun deliver(consumer: (Bitmap) -> Unit) {
        val result = try {
            editorView?.renderResult()
        } catch (_: Exception) {
            onSaveFailed()
            return
        } ?: return
        consumer(result)
    }

    private fun actionBar(tools: View?, pin: View, cancel: Button, confirm: Button): LinearLayout {
        val handle = TextView(context).apply {
            text = "⠿"
            contentDescription = context.getString(R.string.move_toolbar)
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(52)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(handle)
            if (tools != null) {
                addView(tools, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ))
            }
            addView(pin)
            addView(cancel)
            addView(confirm)
        }
    }

    private fun enablePanelDrag(
        panel: LinearLayout,
        params: FrameLayout.LayoutParams,
        host: FrameLayout,
        onMove: () -> Unit,
    ) {
        var startX = 0f
        var startY = 0f
        var originLeft = 0
        var originTop = 0
        panel.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originLeft = params.leftMargin
                    originTop = params.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    onMove()
                    val maxLeft = (host.width - panel.width).coerceAtLeast(0)
                    val maxTop = (host.height - panel.height).coerceAtLeast(0)
                    params.leftMargin = (originLeft + (event.rawX - startX).toInt()).coerceIn(0, maxLeft)
                    params.topMargin = (originTop + (event.rawY - startY).toInt()).coerceIn(0, maxTop)
                    panel.layoutParams = params
                    true
                }
                else -> true
            }
        }
    }

    private fun chromePanel(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10))
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF01C1E24.toInt())
            }
        }
    }

    private fun placePanel(bar: View, screenWidth: Int): FrameLayout.LayoutParams {
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val maxPanelWidth = (screenWidth - dp(32)).coerceAtLeast(dp(240))
        val contentWidth = bar.measuredWidth + dp(20)
        if (contentWidth > maxPanelWidth && bar === toolScroll?.parent) {
            toolScroll?.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        return FrameLayout.LayoutParams(
            contentWidth.coerceAtMost(maxPanelWidth),
            FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = dp(16)
            topMargin = dp(16)
        }
    }

    private fun confirmRange(): Boolean {
        val current = editorView ?: return false
        current.adjustingRange = false
        current.invalidate()
        return true
    }

    private fun bindEditor(editor: EditorView) {
        editor.onTextTargetChanged = {
            syncSeek(editor)
            refreshChrome(editor)
        }
        editor.onHistoryChanged = { refreshHistory() }
        editor.onTextPoint = textAt
        refreshHistory()
    }

    private fun refreshHistory() {
        val editor = editorView
        undoButton?.isEnabled = editor?.canUndo() == true
        redoButton?.isEnabled = editor?.canRedo() == true
        undoButton?.alpha = if (undoButton?.isEnabled == true) 1f else 0.38f
        redoButton?.alpha = if (redoButton?.isEnabled == true) 1f else 0.38f
    }

    private fun textRow(): LinearLayout {
        val input = EditText(context).apply {
            hint = context.getString(R.string.text_hint)
            setHintTextColor(0xFF8B93A1.toInt())
            setTextColor(Color.WHITE)
            textSize = 18f
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSingleLine(true)
            background = null
        }
        val add = chipButton(context.getString(R.string.add_text), filled = true)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(add)
        }
        var pointX = 0f
        var pointY = 0f
        textAt = { x, y ->
            pointX = x
            pointY = y
            row.visibility = android.view.View.VISIBLE
            input.requestFocus()
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
        val commit = {
            editorView?.placeText(pointX, pointY, input.text?.toString().orEmpty())
            input.setText("")
            row.visibility = android.view.View.GONE
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
        }
        add.setOnClickListener { commit() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commit()
                true
            } else {
                false
            }
        }
        return row
    }

    private fun strokeRow(): LinearLayout {
        val label = TextView(context).apply {
            text = context.getString(R.string.stroke_size)
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        val seek = SeekBar(context).apply {
            max = 100
            progress = editorView?.strokeLevelProgress() ?: 40
            progressTintList = ColorStateList.valueOf(0xFF3D7EFF.toInt())
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && !syncingSeek) editorView?.setStrokeLevel(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    editorView?.setStrokeLevel(seekBar.progress)
                }
            })
        }
        strokeLabel = label
        strokeSeek = seek
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
            addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(12) })
            addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun sizeRow(): LinearLayout {
        val label = TextView(context).apply {
            text = context.getString(R.string.text_size)
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        val seek = SeekBar(context).apply {
            max = 100
            progress = editorView?.textSizeProgress() ?: 50
            progressTintList = ColorStateList.valueOf(0xFF3D7EFF.toInt())
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && !syncingSeek) editorView?.setTextSizeProgress(progress, false)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    editorView?.beginTextSizeChange()
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    editorView?.setTextSizeProgress(seekBar.progress, true)
                }
            })
        }
        sizeSeek = seek
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
            addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(12) })
            addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun colorRow(): LinearLayout {
        val colors = intArrayOf(
            0xFFFF3B30.toInt(),
            0xFFFFCC00.toInt(),
            0xFF3D7EFF.toInt(),
            Color.WHITE,
            0xFF111111.toInt(),
        )
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = android.view.View.GONE
            setPadding(0, dp(8), 0, 0)
            colors.forEach { color ->
                val dot = android.view.View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(dp(2), Color.WHITE)
                    }
                    setOnClickListener { editorView?.color = color }
                }
                addView(dot, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
            }
        }
    }

    private fun selectTool(editor: EditorView, tool: Tool, buttons: Map<Tool, ImageButton>) {
        editor.tool = tool
        editor.invalidate()
        buttons.forEach { (item, button) ->
            button.background = chipDrawable(item == tool)
        }
        val colorsVisible = tool == Tool.PEN || tool == Tool.ARROW || tool == Tool.BOX ||
            tool == Tool.OVAL || tool == Tool.TEXT
        colorRow?.visibility = if (colorsVisible) android.view.View.VISIBLE else android.view.View.GONE
        if (tool != Tool.TEXT) textRow?.visibility = android.view.View.GONE
        syncSeek(editor)
        refreshChrome(editor)
    }

    private fun refreshChrome(editor: EditorView) {
        val showSize = editor.tool == Tool.TEXT || editor.hasTextSelection()
        sizeRow?.visibility = if (showSize) android.view.View.VISIBLE else android.view.View.GONE
        val showStroke = editor.tool == Tool.PEN || editor.tool == Tool.MOSAIC || editor.tool == Tool.ARROW ||
            editor.tool == Tool.BOX || editor.tool == Tool.OVAL
        strokeRow?.visibility = if (showStroke) android.view.View.VISIBLE else android.view.View.GONE
        strokeLabel?.text = context.getString(
            if (editor.tool == Tool.MOSAIC) R.string.mosaic_size else R.string.stroke_size,
        )
        syncStroke(editor)
    }

    private fun syncStroke(editor: EditorView) {
        val seek = strokeSeek ?: return
        syncingSeek = true
        seek.progress = editor.strokeLevelProgress()
        syncingSeek = false
    }

    private fun syncSeek(editor: EditorView) {
        val seek = sizeSeek ?: return
        syncingSeek = true
        seek.progress = editor.textSizeProgress()
        syncingSeek = false
    }

    private fun iconButton(icon: Int, description: Int): ImageButton {
        return ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = context.getString(description)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(8) }
            background = chipDrawable(false)
        }
    }

    private fun chipButton(label: String, filled: Boolean): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            minHeight = dp(52)
            minimumWidth = dp(72)
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            background = chipDrawable(filled)
            stateListAnimator = null
        }
    }

    private fun chipDrawable(filled: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (filled) 0xFF3D7EFF.toInt() else 0xFF2A2E37.toInt())
        }
    }

    private fun screenPixels(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display?.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
