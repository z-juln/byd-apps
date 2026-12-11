package com.byd.virtualcontainer.ui

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.util.DisplayMetrics
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import java.lang.ref.WeakReference
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.byd.virtualcontainer.R
import com.byd.virtualcontainer.VirtualContainerApplication
import com.byd.virtualcontainer.diagnostics.Diagnostics
import com.byd.virtualcontainer.model.AppWindowMemory
import com.byd.virtualcontainer.model.ContainerSizeProfile
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.VirtualPackageRecord
import com.byd.virtualcontainer.model.WorkspaceMode
import com.byd.virtualcontainer.model.WorkspaceRatio
import com.byd.virtualcontainer.runtime.DualPaneTaskFragmentManager
import com.byd.virtualcontainer.runtime.RuntimeState
import com.byd.virtualcontainer.runtime.UpdateChecker
import com.byd.virtualcontainer.storage.AppWindowMemoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.niunaijun.blackbox.core.env.TaskDropPreviewController
import top.niunaijun.blackbox.core.env.WorkspaceOverlayState

class MainActivity : AppCompatActivity() {
    companion object {
        @Volatile
        private var liveInstance: WeakReference<MainActivity>? = null
    }

    private var duplicateLaunch = false
    private lateinit var app: VirtualContainerApplication
    private lateinit var gridApps: GridLayout
    private lateinit var memoryStore: AppWindowMemoryStore
    private lateinit var dualPaneManager: DualPaneTaskFragmentManager
    private lateinit var taskDropPreview: TaskDropPreviewController
    private var pickerHalfHandle: FrameLayout? = null

    private data class PendingImport(
        val id: Long,
        var statusText: String,
        var packageName: String? = null,
    )

    private var primaryAppPkg: String? = null
    private var secondaryAppPkg: String? = null
    private var primaryAppSide: SplitSide = SplitSide.LEFT
    private var primaryAppRatio: WorkspaceRatio = WorkspaceRatio.ONE_THIRD
    private val pendingImports = mutableListOf<PendingImport>()
    private var nextImportId: Long = 1L

    /**
     * 启动防连点锁：只拦点击，不整表重建。
     * 锁很短（约 1.2s）——够挡住连点，又不至于等 guest ready 四五秒才可再点。
     */
    private var launchInFlightPkg: String? = null
    private val clearLaunchLockRunnable = Runnable { clearLaunchLock() }
    private var lastRecoveredGuestExitAt = 0L
    private var launchStartedAt = 0L
    private var guestFailureDialogShowing = false
    private var guestWatchPosted = false
    private var pendingLaunchPackage: String? = null

    private fun currentMode(): WorkspaceMode = when {
        primaryAppPkg == null -> WorkspaceMode.Empty
        primaryAppRatio.isFullScreen -> WorkspaceMode.SingleFull
        secondaryAppPkg != null -> WorkspaceMode.DualSplit
        else -> WorkspaceMode.SingleSplit
    }

    private fun isLaunchLocked(): Boolean = launchInFlightPkg != null

    private fun beginLaunchLock(packageName: String) {
        launchInFlightPkg = packageName
        gridApps.removeCallbacks(clearLaunchLockRunnable)
        gridApps.postDelayed(clearLaunchLockRunnable, 1_200L)
        applyLaunchLockToGrid()
    }

    private fun clearLaunchLock() {
        if (launchInFlightPkg == null) return
        launchInFlightPkg = null
        gridApps.removeCallbacks(clearLaunchLockRunnable)
        applyLaunchLockToGrid()
    }

    /** 原地改 enabled/alpha，避免 renderGrid 重排造成卡顿。 */
    private fun applyLaunchLockToGrid() {
        val locked = isLaunchLocked()
        for (i in 0 until gridApps.childCount) {
            val child = gridApps.getChildAt(i) ?: continue
            if (child !is ViewGroup) continue
            // 跳过「添加应用」以外的加载中卡片也可点亮/置灰
            child.isEnabled = !locked
            child.isClickable = !locked
            child.alpha = if (locked) 0.45f else 1f
        }
    }

    private val workspaceControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                WorkspaceOverlayState.ACTION_GUEST_ACTIVITY_READY -> {
                    val pkg = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE).orEmpty()
                    val token = intent.extras?.getBinder(WorkspaceOverlayState.EXTRA_ACTIVITY_TOKEN)
                    if (token != null) {
                        dualPaneManager.onGuestActivityReady(token, pkg)
                    }
                    return
                }
                WorkspaceOverlayState.ACTION_DRAG_PREVIEW -> {
                    val active = intent.getBooleanExtra(WorkspaceOverlayState.EXTRA_PREVIEW_ACTIVE, false)
                    if (active) {
                        taskDropPreview.show(
                            intent.getStringExtra(WorkspaceOverlayState.EXTRA_RATIO_ID),
                            intent.getStringExtra(WorkspaceOverlayState.EXTRA_SIDE_ID),
                            intent.getStringExtra(WorkspaceOverlayState.EXTRA_PREVIEW_LABEL),
                        )
                    } else {
                        taskDropPreview.hide()
                    }
                    return
                }
            }
            val command = intent.getStringExtra(WorkspaceOverlayState.EXTRA_COMMAND) ?: return
            val pkg = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE) ?: ""
            when (command) {
                WorkspaceOverlayState.CMD_SET_LAYOUT -> {
                    taskDropPreview.hide()
                    val ratioId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_RATIO_ID)
                    val sideId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_SIDE_ID)
                    handleGuestResize(pkg, WorkspaceRatio.fromId(ratioId), sideId?.let { SplitSide.fromId(it) })
                }
                WorkspaceOverlayState.CMD_SWAP_SIDE -> {
                    taskDropPreview.hide()
                    handleGuestSwapSide()
                }
                WorkspaceOverlayState.CMD_DISMISS_GUEST -> {
                    taskDropPreview.hide()
                    handleDismissGuest(pkg)
                }
                WorkspaceOverlayState.CMD_GUEST_CLOSED -> {
                    taskDropPreview.hide()
                    handleGuestClosed(pkg)
                }
            }
        }
    }

    private val importApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val pending = PendingImport(id = nextImportId++, statusText = "正在导入…")
        pendingImports.add(pending)
        renderGrid()
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    app.apkRepository.importApks(uris)
                }
                result.onSuccess { record ->
                    Diagnostics.breadcrumb(
                        "import.ok",
                        "pkg=${record.packageName} label=${record.label} version=${record.versionName}",
                    )
                    pending.packageName = record.packageName
                    pending.statusText = "正在安装 ${record.label}…"
                    renderGrid()
                    val virtualInstall = withContext(Dispatchers.IO) {
                        if (app.runtime.status.state == RuntimeState.READY) {
                            app.runtime.install(record)
                        } else {
                            Result.failure(IllegalStateException(app.runtime.status.detail))
                        }
                    }
                    if (virtualInstall.isSuccess) {
                        Toast.makeText(this@MainActivity, "已添加 ${record.label}", Toast.LENGTH_SHORT).show()
                    } else {
                        withContext(Dispatchers.IO) {
                            app.apkRepository.remove(record)
                        }
                        val rawMsg = virtualInstall.exceptionOrNull()?.message.orEmpty()
                        val displayMsg = if (rawMsg.contains("not support", ignoreCase = true) && rawMsg.contains("abi", ignoreCase = true)) {
                            "该 APK 为 32 位版本，当前 64 位容器暂不支持，请使用 64 位（arm64-v8a）安装包"
                        } else {
                            rawMsg.ifBlank { "未知错误" }
                        }
                        Toast.makeText(
                            this@MainActivity,
                            "添加失败：$displayMsg",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }.onFailure { error ->
                    Diagnostics.breadcrumb("import.fail", error.message ?: error.javaClass.simpleName)
                    Toast.makeText(this@MainActivity, "导入失败：${error.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                pendingImports.removeAll { it.id == pending.id }
                renderGrid()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 桌面再次打开时，任务顶部若是子应用，系统会再创建一个 MainActivity。
        // 配置变更重建会带 savedInstanceState，这种实例要保留。
        val existing = liveInstance?.get()
        if (savedInstanceState == null &&
            existing != null &&
            existing !== this &&
            !existing.isFinishing &&
            !existing.isDestroyed
        ) {
            duplicateLaunch = true
            Diagnostics.breadcrumb("main.duplicate", "finish extra instance")
            finish()
            return
        }
        liveInstance = WeakReference(this)
        setContentView(R.layout.activity_main)

        app = application as VirtualContainerApplication
        gridApps = findViewById(R.id.gridApps)
        memoryStore = AppWindowMemoryStore(this)
        taskDropPreview = TaskDropPreviewController(this)
        val contentRoot = findViewById<ViewGroup>(android.R.id.content)
        pickerHalfHandle = createPickerHalfHandle().also { handle ->
            handle.visibility = View.GONE
            contentRoot.addView(handle)
        }
        contentRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            alignPickerHalfHandle()
        }

        dualPaneManager = DualPaneTaskFragmentManager(this)
        dualPaneManager.register()

        registerWorkspaceControlReceiver()
        ensureOverlayPermissionForPreview()
        findViewById<View>(R.id.btnAbout).setOnClickListener { showAboutDialog() }
        gridApps.post { renderGrid() }
        ensureVirtualPackagesInstalled()
        checkForUpdates(getCurrentVersionName(), silent = true)
    }

    /** 落位预览要盖住所有分屏 TF，必须用 SYSTEM overlay。 */
    private fun ensureOverlayPermissionForPreview() {
        if (TaskDropPreviewController.canUseSystemOverlay(this)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        // 只提示一次，避免每次冷启动都跳设置页。
        val prefs = getSharedPreferences("split_assistant_ui", MODE_PRIVATE)
        if (prefs.getBoolean("overlay_prompted", false)) return
        prefs.edit().putBoolean("overlay_prompted", true).apply()
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun ensureVirtualPackagesInstalled() {
        lifecycleScope.launch {
            val records = withContext(Dispatchers.IO) { app.packageStore.getAll() }
            if (records.isEmpty()) return@launch
            withContext(Dispatchers.IO) {
                records.forEach { record ->
                    if (record.packageName == packageName) {
                        app.apkRepository.remove(record)
                    } else if (
                        runCatching {
                            top.niunaijun.blackbox.BlackBoxCore.get().isInstalled(record.packageName, 0)
                        }.getOrDefault(false)
                    ) {
                        // 重新安装会先结束该应用进程。已装好的包保持现状，避免刚打开的子应用被杀掉。
                        Diagnostics.breadcrumb("install.skip", "pkg=${record.packageName} already installed")
                    } else {
                        runCatching { app.runtime.install(record) }
                    }
                }
            }
            if (!isFinishing && !isDestroyed) {
                renderGrid()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridApps.post { renderGrid() }
    }

    override fun onDestroy() {
        if (duplicateLaunch) {
            super.onDestroy()
            return
        }
        if (liveInstance?.get() === this) {
            liveInstance = null
        }
        runCatching { unregisterReceiver(workspaceControlReceiver) }
        if (::taskDropPreview.isInitialized) {
            taskDropPreview.detach()
        }
        if (::dualPaneManager.isInitialized) {
            dualPaneManager.unregister()
        }
        super.onDestroy()
    }

    private fun registerWorkspaceControlReceiver() {
        val filter = IntentFilter().apply {
            addAction(WorkspaceOverlayState.ACTION_WORKSPACE_CONTROL)
            addAction(WorkspaceOverlayState.ACTION_GUEST_ACTIVITY_READY)
            addAction(WorkspaceOverlayState.ACTION_DRAG_PREVIEW)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(workspaceControlReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(workspaceControlReceiver, filter)
        }
    }

    private fun createPickerHalfHandle(): FrameLayout {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()
        val container = FrameLayout(this).apply {
            elevation = 110f
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(84)).apply {
                gravity = Gravity.END or Gravity.TOP
            }
        }
        val dock = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B81E293B"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#55FFFFFF"))
            }
        }
        container.addView(
            dock,
            FrameLayout.LayoutParams(dp(14), dp(74)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            },
        )
        val pill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE3B82F6"))
                cornerRadius = dp(4).toFloat()
                setStroke(dp(1), Color.parseColor("#E6FFFFFF"))
            }
        }
        container.addView(
            pill,
            FrameLayout.LayoutParams(dp(6), dp(52)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                rightMargin = dp(4)
            },
        )
        container.setOnTouchListener(object : View.OnTouchListener {
            private var pendingRatio: WorkspaceRatio? = null

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val screenWidth = screenWidthPx()
                if (screenWidth <= 0) return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        pendingRatio = primaryAppRatio
                        showPickerDragPreview(primaryAppRatio)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val rawFraction = if (primaryAppSide == SplitSide.LEFT) {
                            event.rawX / screenWidth.toFloat()
                        } else {
                            (screenWidth - event.rawX) / screenWidth.toFloat()
                        }
                        val fraction = rawFraction.coerceIn(0.15f, 1f)
                        val snapped = WorkspaceRatio.snapFromFraction(fraction)
                        pendingRatio = snapped
                        showPickerDragPreview(snapped)
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        taskDropPreview.hide()
                        val ratio = pendingRatio
                        pendingRatio = null
                        val pkg = primaryAppPkg
                        if (event.actionMasked == MotionEvent.ACTION_UP && ratio != null && pkg != null) {
                            handleGuestResize(pkg, ratio, primaryAppSide)
                        }
                        return true
                    }
                }
                return false
            }
        })
        return container
    }

    private fun screenWidthPx(): Int {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels
    }

    private fun showPickerDragPreview(ratio: WorkspaceRatio) {
        val label = if (ratio.isFullScreen) {
            "1/1 全屏"
        } else {
            "${primaryAppSide.label} · ${ratio.label}"
        }
        taskDropPreview.show(ratio.id, primaryAppSide.id, label)
    }

    private fun updatePickerHalfHandle(pickerMode: Boolean) {
        val handle = pickerHalfHandle ?: return
        if (!pickerMode) {
            handle.visibility = View.GONE
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()
        // MainActivity is on the opposite side of primaryAppSide:
        // if primaryAppSide == LEFT, MainActivity is on RIGHT -> its inner edge is START (left)
        // if primaryAppSide == RIGHT, MainActivity is on LEFT -> its inner edge is END (right)
        val onLeftEdge = primaryAppSide == SplitSide.LEFT
        val edgeGravity = (if (onLeftEdge) Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
        val shift = if (onLeftEdge) -dp(7).toFloat() else dp(7).toFloat()

        (handle.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.gravity = (if (onLeftEdge) Gravity.START else Gravity.END) or Gravity.TOP
            handle.layoutParams = lp
        }
        if (handle.childCount >= 2) {
            val dock = handle.getChildAt(0)
            (dock.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = edgeGravity
                dock.layoutParams = lp
            }
            dock.translationX = shift

            val pill = handle.getChildAt(1)
            (pill.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = edgeGravity
                lp.leftMargin = if (onLeftEdge) dp(4) else 0
                lp.rightMargin = if (onLeftEdge) 0 else dp(4)
                pill.layoutParams = lp
            }
            pill.translationX = shift
        }
        handle.visibility = View.VISIBLE
        handle.bringToFront()
        handle.post { alignPickerHalfHandle() }
    }

    /** Place the picker side handle on the same screen center used by guest side handles. */
    private fun alignPickerHalfHandle() {
        val handle = pickerHalfHandle ?: return
        if (handle.visibility != View.VISIBLE) return
        val parent = handle.parent as? View ?: return
        if (parent.height <= 0) return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val screenHeight = metrics.heightPixels
        if (screenHeight <= 0) return
        val loc = IntArray(2)
        parent.getLocationOnScreen(loc)
        val lp = handle.layoutParams as? FrameLayout.LayoutParams ?: return
        val height = if (lp.height > 0) lp.height else handle.height
        if (height <= 0) return
        val top = screenHeight / 2 - height / 2 - loc[1] - parent.paddingTop
        val gravity = (lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) or Gravity.TOP
        if (lp.topMargin == top && lp.gravity == gravity) return
        lp.gravity = gravity
        lp.topMargin = top
        handle.layoutParams = lp
    }

    private fun renderGrid() {
        val pickerMode = primaryAppPkg != null && secondaryAppPkg == null && !primaryAppRatio.isFullScreen
        updatePickerHalfHandle(pickerMode)
        val installingPackages = pendingImports.mapNotNull { it.packageName }.toSet()
        val records = app.packageStore.getAll().filterNot { record ->
            record.packageName in installingPackages ||
                (pickerMode && (record.packageName == primaryAppPkg || record.packageName == secondaryAppPkg))
        }

        val density = resources.displayMetrics.density
        val availableWidthPx = if (gridApps.width > 0) {
            gridApps.width
        } else {
            (resources.configuration.screenWidthDp * density).toInt() - dp(40)
        }
        val margin = dp(8)
        val idealTilePx = dp(128)
        val columns = (availableWidthPx / (idealTilePx + margin * 2)).coerceIn(2, 6)
        val tileWidth = ((availableWidthPx - margin * 2 * columns) / columns).coerceIn(dp(96), dp(148))

        gridApps.removeAllViews()
        gridApps.columnCount = columns

        records.forEach { record ->
            val isRunningPrimary = pickerMode && record.packageName == primaryAppPkg
            val tile = createAppTile(record, isRunningPrimary, pickerMode)
            gridApps.addView(tile, createGridItemParams(tileWidth, margin))
        }

        pendingImports.forEach { pending ->
            val loadingTile = createLoadingTile(pending.statusText)
            gridApps.addView(loadingTile, createGridItemParams(tileWidth, margin))
        }

        val addTile = createAddTile()
        gridApps.addView(addTile, createGridItemParams(tileWidth, margin))
    }

    private fun createGridItemParams(tileWidth: Int, margin: Int): GridLayout.LayoutParams {
        return GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED),
            GridLayout.spec(GridLayout.UNDEFINED),
        ).apply {
            width = tileWidth
            height = dp(128)
            setMargins(margin, margin, margin, margin)
        }
    }

    private fun createAppTile(
        record: VirtualPackageRecord,
        isRunningPrimary: Boolean,
        pickerMode: Boolean,
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (isRunningPrimary) "#162032" else "#1E293B"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor(if (isRunningPrimary) "#334155" else "#334155"))
            }
            alpha = if (isRunningPrimary) 0.5f else 1f
            isEnabled = !isRunningPrimary
        }

        val iconDrawable = loadApkIcon(record.apkPath)
        if (iconDrawable != null) {
            val iv = ImageView(this).apply {
                setImageDrawable(iconDrawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(iv, LinearLayout.LayoutParams(dp(52), dp(52)))
        } else {
            val badge = TextView(this).apply {
                text = record.label.take(1).uppercase()
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#3B82F6"))
                    cornerRadius = dp(14).toFloat()
                }
            }
            card.addView(badge, LinearLayout.LayoutParams(dp(52), dp(52)))
        }

        val label = TextView(this).apply {
            text = if (isRunningPrimary) "${record.label} · 运行中" else record.label
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val labelLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(10)
        }
        card.addView(label, labelLp)

        if (!isRunningPrimary) {
            val locked = isLaunchLocked()
            card.isEnabled = !locked
            card.alpha = if (locked) 0.45f else 1f
            card.setOnClickListener {
                if (isLaunchLocked()) return@setOnClickListener
                // DualSplit / SingleFull 时点格子不能再走 launchFirst，否则会拆掉进行中的双开并打爆 WM。
                when (currentMode()) {
                    WorkspaceMode.Empty -> launchFirstApp(record)
                    WorkspaceMode.SingleSplit -> launchSecondApp(record)
                    WorkspaceMode.DualSplit -> {
                        // 正常双开时 picker 被盖住；若异常露出，只允许换第二应用，禁止 launchFirst。
                        if (record.packageName != primaryAppPkg && record.packageName != secondaryAppPkg) {
                            secondaryAppPkg?.let { closeGuestApp(it) }
                            enterDualSplit(record)
                        }
                    }
                    WorkspaceMode.SingleFull -> Unit
                }
            }
            card.setOnLongClickListener {
                if (isLaunchLocked()) return@setOnLongClickListener true
                confirmRemove(record)
                true
            }
        }
        return card
    }

    private fun createLoadingTile(statusText: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#162032"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
        }

        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#60A5FA"))
        }
        card.addView(spinner, LinearLayout.LayoutParams(dp(40), dp(40)))

        val label = TextView(this).apply {
            text = statusText
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val labelLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(14)
        }
        card.addView(label, labelLp)

        return card
    }

    private fun createAddTile(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#131C2E"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#475569"), dp(6).toFloat(), dp(4).toFloat())
            }
        }

        val plus = TextView(this).apply {
            text = "+"
            setTextColor(Color.parseColor("#60A5FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            gravity = Gravity.CENTER
        }
        card.addView(plus, LinearLayout.LayoutParams(dp(52), dp(52)))

        val label = TextView(this).apply {
            text = "添加应用"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        val labelLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(10)
        }
        card.addView(label, labelLp)

        card.setOnClickListener {
            importApkLauncher.launch(arrayOf("application/vnd.android.package-archive"))
        }
        return card
    }

    private fun loadApkIcon(apkPath: String): Drawable? {
        return runCatching {
            val info = packageManager.getPackageArchiveInfo(apkPath, PackageManager.GET_ACTIVITIES)
            val appInfo = info?.applicationInfo ?: return null
            appInfo.sourceDir = apkPath
            appInfo.publicSourceDir = apkPath
            appInfo.loadIcon(packageManager)
        }.getOrNull()
    }

    private fun launchFirstApp(record: VirtualPackageRecord) {
        enterSingleSplit(record)
    }

    private fun launchSecondApp(record: VirtualPackageRecord) {
        if (primaryAppPkg == null) {
            enterSingleSplit(record)
            return
        }
        enterDualSplit(record)
    }

    /** Empty → SingleSplit. Launch first; never updateLayout before guest start. */
    private fun enterSingleSplit(record: VirtualPackageRecord) {
        if (isLaunchLocked()) return
        beginLaunchLock(record.packageName)

        // 若仍挂着第二 guest 的状态，先清掉，避免 launchFirst 与双开事务互相踩踏。
        secondaryAppPkg?.let { closeGuestApp(it) }

        val memory = memoryStore.get(record.packageName)
        memoryStore.save(record.packageName, memory)

        primaryAppPkg = record.packageName
        secondaryAppPkg = null
        primaryAppSide = memory.side
        primaryAppRatio = memory.ratio
        dualPaneManager.allowGuestInOtherPane = false

        persistOverlayStateOnly()

        if (record.packageName == packageName) {
            primaryAppPkg = null
            clearLaunchLock()
            showLaunchError(IllegalArgumentException("不能在容器里启动分屏助手自己"))
            return
        }

        Diagnostics.breadcrumb(
            "launch.first",
            "pkg=${record.packageName} tfSupported=${dualPaneManager.isSupported()}",
        )

        if (!dualPaneManager.isSupported()) {
            primaryAppPkg = null
            clearLaunchLock()
            showLaunchError(IllegalStateException("当前系统不支持分屏嵌入启动"))
        } else {
            Diagnostics.breadcrumb("launch.prepareIntent", record.packageName)
            app.runtime.prepareEmbeddedLaunchIntent(record)
                .onSuccess { shadowIntent ->
                    Diagnostics.breadcrumb(
                        "launch.prepareIntent.ok",
                        "component=${shadowIntent.component}",
                    )
                    val ok = dualPaneManager.launchFirstApp(shadowIntent, primaryAppSide, primaryAppRatio)
                    if (!ok) {
                        Diagnostics.breadcrumb("launch.first.tf.fail", record.packageName)
                        primaryAppPkg = null
                        clearLaunchLock()
                        showLaunchError(IllegalStateException("分屏容器启动失败，请重试"))
                    } else {
                        Diagnostics.breadcrumb("launch.first.tf.submitted", record.packageName)
                        scheduleLaunchFailureCheck(record.packageName)
                    }
                    renderGrid()
                }
                .onFailure {
                    Diagnostics.breadcrumb("launch.prepareIntent.fail", it.message ?: it.javaClass.simpleName)
                    primaryAppPkg = null
                    clearLaunchLock()
                    showLaunchError(it)
                }
        }
    }

    /** SingleSplit → DualSplit. Persist only; adjacent is set after second guest lands. */
    private fun enterDualSplit(record: VirtualPackageRecord) {
        if (isLaunchLocked()) return
        val firstPkg = primaryAppPkg ?: return
        if (record.packageName == firstPkg) return

        if (record.packageName == packageName) {
            showLaunchError(IllegalArgumentException("不能在容器里启动分屏助手自己"))
            return
        }

        beginLaunchLock(record.packageName)

        secondaryAppPkg = record.packageName
        val secondSide = primaryAppSide.opposite()
        val secondRatio = primaryAppRatio.complement()
        memoryStore.save(record.packageName, AppWindowMemory(side = secondSide, ratio = secondRatio))
        dualPaneManager.allowGuestInOtherPane = true

        persistOverlayStateOnly()

        Diagnostics.breadcrumb(
            "launch.second",
            "pkg=${record.packageName}",
        )

        app.runtime.prepareEmbeddedLaunchIntent(record)
            .onSuccess { shadowIntent ->
                val ok = dualPaneManager.launchSecondApp(shadowIntent, primaryAppSide, primaryAppRatio)
                if (!ok) {
                    Diagnostics.breadcrumb("launch.second.tf.fail", "fallback startActivity")
                    startActivity(shadowIntent)
                    clearLaunchLock()
                } else {
                    Diagnostics.breadcrumb("launch.second.tf.submitted", record.packageName)
                    scheduleLaunchFailureCheck(record.packageName)
                }
                renderGrid()
            }
            .onFailure {
                Diagnostics.breadcrumb("launch.second.prepare.fail", it.message ?: it.javaClass.simpleName)
                secondaryAppPkg = null
                dualPaneManager.allowGuestInOtherPane = false
                clearLaunchLock()
                showLaunchError(it)
            }
    }

    /** DualSplit → SingleFull. Finish squeezed side only; never delete survivor TF. */
    private fun toFullScreen(keepSide: SplitSide) {
        val primary = primaryAppPkg ?: return
        val secondary = secondaryAppPkg ?: return
        val keepSecondary = keepSide == primaryAppSide.opposite()
        if (keepSecondary) {
            primaryAppPkg = secondary
            secondaryAppPkg = null
            primaryAppSide = keepSide
            primaryAppRatio = WorkspaceRatio.FULL
            memoryStore.save(secondary, AppWindowMemory(side = primaryAppSide, ratio = WorkspaceRatio.FULL))
            dualPaneManager.allowGuestInOtherPane = false
            dualPaneManager.promoteOtherPaneToFullScreen()
            closeGuestApp(primary)
        } else {
            secondaryAppPkg = null
            primaryAppRatio = WorkspaceRatio.FULL
            memoryStore.save(primary, AppWindowMemory(side = primaryAppSide, ratio = WorkspaceRatio.FULL))
            dualPaneManager.allowGuestInOtherPane = false
            closeGuestApp(secondary)
        }
        syncWorkspaceAndApplySplit()
        renderGrid()
    }

    /** SingleFull → SingleSplit with picker; never relaunch. */
    private fun toSplitFromFull(newRatio: WorkspaceRatio, requestedSide: SplitSide?) {
        if (requestedSide != null) {
            primaryAppSide = requestedSide
        }
        primaryAppRatio = newRatio
        secondaryAppPkg = null
        dualPaneManager.allowGuestInOtherPane = false
        primaryAppPkg?.let { pkg ->
            memoryStore.save(pkg, AppWindowMemory(side = primaryAppSide, ratio = primaryAppRatio))
        }
        dualPaneManager.restoreSplitShowingPicker(primaryAppSide, primaryAppRatio, primaryAppPkg)
        // Re-apply bounds via updateLayout — restore alone can no-op when wcToken is stale
        // after a fullscreen stretch of both panes.
        syncWorkspaceAndApplySplit()
        renderGrid()
    }

    private fun persistOverlayStateOnly() {
        dualPaneManager.noteGuestPackages(primaryAppPkg, secondaryAppPkg)
        WorkspaceOverlayState.save(
            this,
            primaryAppRatio.id,
            primaryAppPkg.orEmpty(),
            primaryAppSide.id,
            secondaryAppPkg.orEmpty(),
        )
    }

    private fun stopGuestPackage(packageName: String) {
        runCatching {
            top.niunaijun.blackbox.BlackBoxCore.get().stopPackage(packageName, 0)
        }
    }

    private fun closeGuestApp(packageName: String) {
        val intent = Intent(WorkspaceOverlayState.ACTION_CLOSE_GUEST).apply {
            setPackage(this@MainActivity.packageName)
            putExtra(WorkspaceOverlayState.EXTRA_PACKAGE, packageName)
        }
        sendBroadcast(intent)
    }

    private fun handleGuestResize(packageName: String, newRatio: WorkspaceRatio, requestedSide: SplitSide?) {
        val primary = primaryAppPkg ?: packageName
        val secondary = secondaryAppPkg

        // DualSplit → SingleFull: decide solely by requestedSide.
        if (newRatio.isFullScreen && secondary != null) {
            val keepSide = requestedSide ?: primaryAppSide
            toFullScreen(keepSide)
            return
        }

        val leavingFullScreen = primaryAppRatio.isFullScreen && !newRatio.isFullScreen
        if (leavingFullScreen) {
            toSplitFromFull(newRatio, requestedSide)
            return
        }

        if (packageName == secondary && secondary != null) {
            primaryAppRatio = if (newRatio.isFullScreen) WorkspaceRatio.FULL else newRatio.complement()
            memoryStore.save(secondary, AppWindowMemory(side = primaryAppSide.opposite(), ratio = newRatio))
            if (!newRatio.isFullScreen) {
                memoryStore.save(primary, AppWindowMemory(side = primaryAppSide, ratio = primaryAppRatio))
            }
        } else {
            primaryAppRatio = newRatio
            memoryStore.save(primary, AppWindowMemory(side = primaryAppSide, ratio = newRatio))
            if (secondary != null && !newRatio.isFullScreen) {
                memoryStore.save(
                    secondary,
                    AppWindowMemory(side = primaryAppSide.opposite(), ratio = newRatio.complement()),
                )
            }
        }

        syncWorkspaceAndApplySplit()
        renderGrid()
    }

    /** Top-handle drag-down: close this guest; that side becomes the add-app picker (ratio kept). */
    private fun handleDismissGuest(packageName: String) {
        if (packageName.isBlank()) return
        if (packageName != primaryAppPkg && packageName != secondaryAppPkg) return
        closeGuestApp(packageName)
        // Mode transition applied in handleGuestClosed after the guest finishes.
    }

    private fun handleGuestSwapSide() {
        if (currentMode() == WorkspaceMode.SingleFull || currentMode() == WorkspaceMode.Empty) return
        primaryAppSide = primaryAppSide.opposite()

        primaryAppPkg?.let { primary ->
            memoryStore.save(primary, AppWindowMemory(side = primaryAppSide, ratio = primaryAppRatio))
        }
        secondaryAppPkg?.let { secondary ->
            memoryStore.save(
                secondary,
                AppWindowMemory(side = primaryAppSide.opposite(), ratio = primaryAppRatio.complement()),
            )
        }

        syncWorkspaceAndApplySplit()
        renderGrid()
    }

    /**
     * Guest finished → DualSplit→SingleSplit (ratio kept) or SingleSplit/SingleFull→Empty.
     * Keep survivor TF; never delete a pane that may still hold a guest.
     */
    private fun handleGuestClosed(packageName: String) {
        when {
            packageName == secondaryAppPkg -> {
                secondaryAppPkg = null
                dualPaneManager.allowGuestInOtherPane = false
                syncWorkspaceAndApplySplit()
            }
            packageName == primaryAppPkg -> {
                if (secondaryAppPkg != null) {
                    val keptRatio = primaryAppRatio.complement()
                    val keptSide = primaryAppSide.opposite()
                    primaryAppPkg = secondaryAppPkg
                    secondaryAppPkg = null
                    primaryAppSide = keptSide
                    primaryAppRatio = keptRatio
                    dualPaneManager.allowGuestInOtherPane = false
                    dualPaneManager.restoreSplitShowingPicker(
                        primaryAppSide,
                        primaryAppRatio,
                        primaryAppPkg,
                    )
                    syncWorkspaceAndApplySplit()
                } else {
                    primaryAppPkg = null
                    dualPaneManager.allowGuestInOtherPane = false
                    syncWorkspaceAndApplySplit()
                }
            }
            else -> return // Stale close after primary reassignment (fullscreen promote).
        }
        renderGrid()
    }

    /** Write overlay state + updateLayout only — no implicit launch/repair policy. */
    private fun syncWorkspaceAndApplySplit() {
        persistOverlayStateOnly()
        dualPaneManager.allowGuestInOtherPane = currentMode() == WorkspaceMode.DualSplit
        dualPaneManager.updateLayout(
            side = primaryAppSide,
            ratio = primaryAppRatio,
            hasPrimaryApp = primaryAppPkg != null,
            hasSecondaryApp = secondaryAppPkg != null,
        )
        sendBroadcast(
            Intent(WorkspaceOverlayState.ACTION_WORKSPACE_STATE_CHANGED).apply {
                setPackage(packageName)
            },
        )
    }

    override fun onResume() {
        super.onResume()
        if (::gridApps.isInitialized) {
            gridApps.post { recoverAfterGuestFailure(null) }
        }
    }

    private fun scheduleLaunchFailureCheck(packageName: String) {
        launchStartedAt = System.currentTimeMillis()
        pendingLaunchPackage = packageName
        top.niunaijun.blackbox.fake.frameworks.VirtualLaunchProgress.clear(this, packageName)
        top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.consume(this)
        watchGuestFailures()
        gridApps.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            if (pendingLaunchPackage != packageName) return@postDelayed
            if (packageName != primaryAppPkg && packageName != secondaryAppPkg) return@postDelayed
            if (top.niunaijun.blackbox.fake.frameworks.VirtualLaunchProgress.shownSince(
                    this,
                    packageName,
                    launchStartedAt,
                )
            ) {
                return@postDelayed
            }
            recoverAfterGuestFailure(packageName, "启动后没有出现页面")
        }, 18_000L)
        val delays = longArrayOf(900L, 2500L, 4500L, 8000L, 12000L)
        for (delay in delays) {
            gridApps.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                recoverAfterGuestFailure(packageName)
            }, delay)
        }
        gridApps.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            Diagnostics.snapshot(this, "after-launch-$packageName")
        }, 1200)
    }

    private fun watchGuestFailures() {
        if (guestWatchPosted || !::gridApps.isInitialized) return
        guestWatchPosted = true
        gridApps.postDelayed(object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) {
                    guestWatchPosted = false
                    return
                }
                if (primaryAppPkg != null || secondaryAppPkg != null) {
                    recoverAfterGuestFailure(null)
                    gridApps.postDelayed(this, 800L)
                } else {
                    guestWatchPosted = false
                }
            }
        }, 800L)
    }

    /**
     * Guest crash must not leave the split panes behind. Restore the picker and
     * tell the user which launch failed.
     */
    private fun recoverAfterGuestFailure(expectedPackage: String?, forcedReason: String? = null) {
        val failure = top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.consume(this)
        val crashed = recentGuestCrash()
        val launchFailure = failure != null && (
            failure.contains("service=guest.activity") ||
                failure.contains("service=guest.bind") ||
                failure.contains("service=guest ") ||
                (launchStartedAt > 0L && System.currentTimeMillis() - launchStartedAt < 12_000L)
            )
        if (forcedReason == null && !launchFailure && crashed == null) return
        if (primaryAppPkg == null && secondaryAppPkg == null && !launchFailure && forcedReason == null) return

        val reason = forcedReason ?: failure ?: crashed ?: return
        val failedPkg = failure?.let { text ->
            Regex("""pkg=([^ ]+)""").find(text)?.groupValues?.getOrNull(1)
        }?.takeIf { it.isNotBlank() }
        val target = when {
            forcedReason != null && expectedPackage != null -> expectedPackage
            failedPkg != null && (failedPkg == primaryAppPkg || failedPkg == secondaryAppPkg) -> failedPkg
            expectedPackage != null -> expectedPackage
            else -> secondaryAppPkg ?: primaryAppPkg
        }
        if (target != null && target != primaryAppPkg && target != secondaryAppPkg) {
            closeGuestApp(target)
            stopGuestPackage(target)
        }
        Diagnostics.breadcrumb("launch.fail", "${target ?: ""} | $reason")

        if (target != null && target == secondaryAppPkg) {
            secondaryAppPkg = null
            dualPaneManager.allowGuestInOtherPane = false
            closeGuestApp(target)
            stopGuestPackage(target)
        } else if (target != null && target == primaryAppPkg) {
            if (secondaryAppPkg != null) {
                val kept = secondaryAppPkg
                primaryAppPkg = kept
                secondaryAppPkg = null
                primaryAppSide = primaryAppSide.opposite()
                primaryAppRatio = primaryAppRatio.complement()
                dualPaneManager.allowGuestInOtherPane = false
                closeGuestApp(target)
                stopGuestPackage(target)
            } else {
                primaryAppPkg = null
                dualPaneManager.allowGuestInOtherPane = false
                closeGuestApp(target)
                stopGuestPackage(target)
            }
        }
        clearLaunchLock()
        syncWorkspaceAndApplySplit()
        renderGrid()
        showLaunchError(IllegalStateException("应用启动失败，已回到应用面板。$reason"))
    }

    private fun recentGuestCrash(): String? {
        if (Build.VERSION.SDK_INT < 30 || launchStartedAt <= 0L) return null
        return runCatching {
            val manager = getSystemService(ActivityManager::class.java) ?: return null
            val exits = manager.getHistoricalProcessExitReasons(packageName, 0, 16)
            val now = System.currentTimeMillis()
            for (info in exits) {
                val name = info.processName ?: continue
                if (!isGuestProcessName(name)) continue
                if (info.timestamp <= lastRecoveredGuestExitAt) continue
                if (info.timestamp + 2_000L < launchStartedAt) continue
                if (now - info.timestamp > 20_000L) continue
                if (info.reason == ApplicationExitInfo.REASON_CRASH ||
                    info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
                ) {
                    lastRecoveredGuestExitAt = info.timestamp
                    return info.description ?: name
                }
            }
            null
        }.getOrNull()
    }

    private fun isGuestProcessName(name: String): Boolean {
        if (name.endsWith(":p0") || name.endsWith(":p1") || name.endsWith(":p2") || name.endsWith(":p3")) {
            return true
        }
        val primary = primaryAppPkg
        val secondary = secondaryAppPkg
        if (primary != null && (name == primary || name.startsWith("$primary:"))) return true
        if (secondary != null && (name == secondary || name.startsWith("$secondary:"))) return true
        return false
    }

    private fun showLaunchError(error: Throwable) {
        if (guestFailureDialogShowing || isFinishing || isDestroyed) return
        guestFailureDialogShowing = true
        AlertDialog.Builder(this)
            .setTitle("虚拟启动不可用")
            .setMessage(error.message ?: "未知错误")
            .setPositiveButton("知道了", null)
            .setOnDismissListener { guestFailureDialogShowing = false }
            .show()
    }

    private fun confirmRemove(record: VirtualPackageRecord) {
        AlertDialog.Builder(this)
            .setTitle("移除应用？")
            .setMessage("将从容器中移除 ${record.label}，不影响系统原 App。")
            .setNegativeButton("取消", null)
            .setPositiveButton("移除") { _, _ ->
                app.runtime.uninstall(record)
                memoryStore.remove(record.packageName)
                app.apkRepository.remove(record)
                    .onSuccess { renderGrid() }
                    .onFailure {
                        Toast.makeText(this, "移除失败：${it.message}", Toast.LENGTH_SHORT).show()
                    }
            }
            .show()
    }

    private fun getCurrentVersionName(): String {
        return runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "0.0.1" }
    }

    private fun showAboutDialog() {
        val versionName = getCurrentVersionName()
        val authorName = "z-juln"
        val authorUrl = "https://github.com/z-juln"
        val repoUrl = UpdateChecker.REPO_URL
        val crashSummary = Diagnostics.lastCrashSummary(this)
        val diagDir = Diagnostics.dir(this).absolutePath
        val rawText = """
            应用名称：分屏助手（诊断版）
            当前版本：v$versionName
            开发者：$authorName（个人开发，非比亚迪官方）
            开源地址：$repoUrl

            诊断目录：
            $diagDir

            最近崩溃：${crashSummary ?: "无"}

            说明：本工具用于在车机/平板等大屏设备上自由分屏运行应用，不收集任何用户数据。
            闪退后请再打开本页 →「导出诊断包」，用文件管理从下载目录拷走 zip。
        """.trimIndent()

        val spannable = SpannableString(rawText)
        fun linkify(target: String, url: String) {
            val start = rawText.indexOf(target)
            if (start >= 0) {
                spannable.setSpan(
                    object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            openUrl(url)
                        }
                    },
                    start,
                    start + target.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        linkify(authorName, authorUrl)
        linkify(repoUrl, repoUrl)

        val dialog = AlertDialog.Builder(this)
            .setTitle("关于分屏助手")
            .setMessage(spannable)
            .setPositiveButton("检查更新") { _, _ -> checkForUpdates(versionName) }
            .setNeutralButton("诊断…") { _, _ -> showDiagnosticsDialog() }
            .setNegativeButton("关闭", null)
            .show()

        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            movementMethod = LinkMovementMethod.getInstance()
            setLinkTextColor(Color.parseColor("#60A5FA"))
        }
    }

    private fun showDiagnosticsDialog() {
        val crashSummary = Diagnostics.lastCrashSummary(this) ?: "无"
        AlertDialog.Builder(this)
            .setTitle("车机诊断")
            .setMessage(
                """
                最近崩溃：
                $crashSummary

                用法：复现问题 → 再打开本应用 → 导出诊断包 → 拷走 Downloads 里的 zip。
                """.trimIndent(),
            )
            .setPositiveButton("导出诊断包") { _, _ -> exportDiagnostics() }
            .setNeutralButton("更新日志") { _, _ -> showChangelogDialog() }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun exportDiagnostics() {
        Toast.makeText(this, "正在打包诊断文件…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                Diagnostics.exportZip(this@MainActivity)
            }
            if (isFinishing || isDestroyed) return@launch
            result
                .onSuccess { pathMsg ->
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("诊断包已导出")
                        .setMessage(pathMsg)
                        .setPositiveButton("好的", null)
                        .show()
                }
                .onFailure {
                    Toast.makeText(
                        this@MainActivity,
                        "导出失败：${it.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    private fun showChangelogDialog() {
        Toast.makeText(this, "正在加载更新日志…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val changelog = withContext(Dispatchers.IO) {
                UpdateChecker.fetchChangelog()
            }
            if (isFinishing || isDestroyed) return@launch
            AlertDialog.Builder(this@MainActivity)
                .setTitle("更新日志")
                .setMessage(changelog)
                .setPositiveButton("我知道了", null)
                .setNeutralButton("打开 Releases") { _, _ -> openUrl(UpdateChecker.RELEASES_PAGE_URL) }
                .show()
        }
    }

    private fun checkForUpdates(currentVersion: String, silent: Boolean = false) {
        if (!silent) {
            Toast.makeText(this, "正在检查更新（当前 v$currentVersion）…", Toast.LENGTH_SHORT).show()
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                UpdateChecker.check(currentVersion)
            }
            if (isFinishing || isDestroyed) return@launch
            if (silent && !result.hasUpdate) {
                return@launch
            }

            val builder = AlertDialog.Builder(this@MainActivity)
                .setTitle(if (result.hasUpdate) "发现新版本" else "检查更新")
                .setMessage(
                    if (!result.releaseNotes.isNullOrBlank()) {
                        "${result.message}\n\n更新说明：\n${result.releaseNotes}"
                    } else {
                        result.message
                    },
                )
                .setNegativeButton("关闭", null)

            if (result.hasUpdate && !result.downloadUrl.isNullOrBlank()) {
                builder.setPositiveButton("下载更新") { _, _ -> openUrl(result.downloadUrl) }
            } else if (!result.downloadUrl.isNullOrBlank()) {
                builder.setNeutralButton("打开 Releases") { _, _ -> openUrl(result.downloadUrl) }
            }
            builder.show()
        }
    }

    private fun openUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(this, "无法打开链接：$url", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int): Int {
        return Math.max(1, Math.round(value * resources.displayMetrics.density))
    }
}
