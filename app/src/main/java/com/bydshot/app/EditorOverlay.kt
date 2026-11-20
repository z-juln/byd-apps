package com.bydshot.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
    private val onSaveFailed: () -> Unit,
) {
    private var root: FrameLayout? = null
    private var source: Bitmap? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var colorRow: LinearLayout? = null
    private var sizeRow: LinearLayout? = null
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
        val text = textRow(editor)
        val colors = colorRow(editor)
        val sizes = sizeRow(editor)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10))
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF01C1E24.toInt())
            }
            addView(toolbar(editor), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(colors)
            addView(sizes)
            addView(text)
        }
        colorRow = colors
        sizeRow = sizes
        textRow = text
        val frame = FrameLayout(context)
        frame.addView(editor, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        val panelParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            val margin = dp(16)
            topMargin = margin
            marginStart = margin
            marginEnd = margin
        }
        frame.addView(panel, panelParams)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            panelParams.topMargin = bars.top + dp(12)
            panelParams.marginStart = bars.left + dp(16)
            panelParams.marginEnd = bars.right + dp(16)
            panel.layoutParams = panelParams
            insets
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        windowManager.addView(frame, params)
        root = frame
        windowParams = params
        source = bitmap
        editor.onTextTargetChanged = {
            syncSeek(editor)
            refreshChrome(editor)
        }
        selectTool(editor, Tool.CROP, toolButtons)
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
        textRow = null
        sizeSeek = null
    }

    private val toolButtons = linkedMapOf<Tool, Button>()

    private fun toolbar(editor: EditorView): LinearLayout {
        val tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addTool(tool: Tool, label: Int, onClick: () -> Unit = {}) {
            val button = chipButton(context.getString(label), filled = false)
            button.setOnClickListener {
                selectTool(editor, tool, toolButtons)
                onClick()
            }
            toolButtons[tool] = button
            tools.addView(button)
        }
        addTool(Tool.CROP, R.string.tool_crop)
        val full = chipButton(context.getString(R.string.tool_full), filled = false)
        full.setOnClickListener { editor.resetCrop() }
        tools.addView(full)
        addTool(Tool.PEN, R.string.tool_pen)
        addTool(Tool.MOSAIC, R.string.tool_mosaic)
        addTool(Tool.ARROW, R.string.tool_arrow)
        addTool(Tool.BOX, R.string.tool_box)
        addTool(Tool.TEXT, R.string.tool_text)
        val undo = chipButton(context.getString(R.string.tool_undo), filled = false)
        undo.setOnClickListener { editor.undo() }
        tools.addView(undo)
        val redo = chipButton(context.getString(R.string.tool_redo), filled = false)
        redo.setOnClickListener { editor.redo() }
        tools.addView(redo)

        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools)
        }
        val cancel = chipButton(context.getString(R.string.cancel), filled = false)
        cancel.setOnClickListener { onCancel() }
        val save = chipButton(context.getString(R.string.save), filled = true)
        save.setOnClickListener {
            val result = try {
                editor.renderResult()
            } catch (_: Exception) {
                onSaveFailed()
                return@setOnClickListener
            }
            onSave(result)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(scroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(cancel)
            addView(save)
        }
    }

    private fun textRow(editor: EditorView): LinearLayout {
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
        editor.onTextPoint = { x, y ->
            pointX = x
            pointY = y
            row.visibility = android.view.View.VISIBLE
            input.requestFocus()
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
        val commit = {
            editor.placeText(pointX, pointY, input.text?.toString().orEmpty())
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

    private fun sizeRow(editor: EditorView): LinearLayout {
        val label = TextView(context).apply {
            text = context.getString(R.string.text_size)
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        val seek = SeekBar(context).apply {
            max = 100
            progress = editor.textSizeProgress()
            progressTintList = ColorStateList.valueOf(0xFF3D7EFF.toInt())
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && !syncingSeek) editor.setTextSizeProgress(progress, false)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    editor.beginTextSizeChange()
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    editor.setTextSizeProgress(seekBar.progress, true)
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

    private fun colorRow(editor: EditorView): LinearLayout {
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
                    setOnClickListener { editor.color = color }
                }
                addView(dot, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
            }
        }
    }

    private fun selectTool(editor: EditorView, tool: Tool, buttons: Map<Tool, Button>) {
        editor.tool = tool
        editor.invalidate()
        buttons.forEach { (item, button) ->
            button.background = chipDrawable(item == tool)
        }
        val colorsVisible = tool == Tool.PEN || tool == Tool.ARROW || tool == Tool.BOX || tool == Tool.TEXT
        colorRow?.visibility = if (colorsVisible) android.view.View.VISIBLE else android.view.View.GONE
        if (tool != Tool.TEXT) textRow?.visibility = android.view.View.GONE
        syncSeek(editor)
        refreshChrome(editor)
    }

    private fun refreshChrome(editor: EditorView) {
        val showSize = editor.tool == Tool.TEXT || editor.hasTextSelection()
        sizeRow?.visibility = if (showSize) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun syncSeek(editor: EditorView) {
        val seek = sizeSeek ?: return
        syncingSeek = true
        seek.progress = editor.textSizeProgress()
        syncingSeek = false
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

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
