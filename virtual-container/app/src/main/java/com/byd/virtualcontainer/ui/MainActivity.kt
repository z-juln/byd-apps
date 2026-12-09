package com.byd.virtualcontainer.ui

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.byd.virtualcontainer.R
import com.byd.virtualcontainer.VirtualContainerApplication
import com.byd.virtualcontainer.model.AppWindowMemory
import com.byd.virtualcontainer.model.ContainerSizeProfile
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.VirtualPackageRecord
import com.byd.virtualcontainer.model.WorkspaceRatio
import com.byd.virtualcontainer.runtime.RuntimeState
import com.byd.virtualcontainer.runtime.SplitEmbeddingManager
import com.byd.virtualcontainer.runtime.WorkspaceSplitConfig
import com.byd.virtualcontainer.storage.AppWindowMemoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.niunaijun.blackbox.core.env.DragSkeletonOverlayView
import top.niunaijun.blackbox.core.env.WorkspaceOverlayState

class MainActivity : AppCompatActivity() {
    private lateinit var app: VirtualContainerApplication
    private lateinit var gridApps: GridLayout
    private lateinit var memoryStore: AppWindowMemoryStore
    private lateinit var splitEmbeddingManager: SplitEmbeddingManager
    private lateinit var skeletonOverlay: DragSkeletonOverlayView

    private var primaryAppPkg: String? = null
    private var secondaryAppPkg: String? = null
    private var primaryAppSide: SplitSide = SplitSide.LEFT
    private var primaryAppRatio: WorkspaceRatio = WorkspaceRatio.ONE_THIRD

    private val workspaceControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            if (WorkspaceOverlayState.ACTION_DRAG_PREVIEW == intent.action) {
                val active = intent.getBooleanExtra(WorkspaceOverlayState.EXTRA_PREVIEW_ACTIVE, false)
                if (active) {
                    val ratioId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_RATIO_ID)
                    val sideId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_SIDE_ID)
                    val label = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PREVIEW_LABEL)
                    skeletonOverlay.showPreview(ratioId, sideId, label)
                } else {
                    skeletonOverlay.hidePreview()
                }
                return
            }
            val command = intent.getStringExtra(WorkspaceOverlayState.EXTRA_COMMAND) ?: return
            val pkg = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE) ?: ""
            when (command) {
                WorkspaceOverlayState.CMD_SET_LAYOUT -> {
                    skeletonOverlay.hidePreview()
                    val ratioId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_RATIO_ID)
                    val sideId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_SIDE_ID)
                    handleGuestResize(pkg, WorkspaceRatio.fromId(ratioId), sideId?.let { SplitSide.fromId(it) })
                }
                WorkspaceOverlayState.CMD_SWAP_SIDE -> {
                    skeletonOverlay.hidePreview()
                    handleGuestSwapSide()
                }
                WorkspaceOverlayState.CMD_GUEST_CLOSED -> {
                    skeletonOverlay.hidePreview()
                    handleGuestClosed(pkg)
                }
            }
        }
    }

    private val importApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        Toast.makeText(this, "正在导入…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.apkRepository.importApks(uris)
            }
            result.onSuccess { record ->
                val virtualInstall = if (app.runtime.status.state == RuntimeState.READY) {
                    app.runtime.install(record)
                } else {
                    Result.failure(IllegalStateException(app.runtime.status.detail))
                }
                if (virtualInstall.isSuccess) {
                    Toast.makeText(this@MainActivity, "已添加 ${record.label}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "添加失败：${virtualInstall.exceptionOrNull()?.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                renderGrid()
            }.onFailure { error ->
                Toast.makeText(this@MainActivity, "导入失败：${error.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        app = application as VirtualContainerApplication
        gridApps = findViewById(R.id.gridApps)
        memoryStore = AppWindowMemoryStore(this)
        skeletonOverlay = DragSkeletonOverlayView(this).apply { elevation = 120f }
        findViewById<ViewGroup>(android.R.id.content).addView(
            skeletonOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        splitEmbeddingManager = SplitEmbeddingManager(this)
        splitEmbeddingManager.installRulesIfNeeded()
        if (splitEmbeddingManager.isSupported()) {
            lifecycleScope.launch {
                splitEmbeddingManager.splitInfoFlow(this@MainActivity).collect { splits ->
                    splitEmbeddingManager.onActiveSplitsChanged(splits)
                }
            }
        }

        registerWorkspaceControlReceiver()
        gridApps.post { renderGrid() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridApps.post { renderGrid() }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(workspaceControlReceiver) }
        super.onDestroy()
    }

    private fun registerWorkspaceControlReceiver() {
        val filter = IntentFilter().apply {
            addAction(WorkspaceOverlayState.ACTION_WORKSPACE_CONTROL)
            addAction(WorkspaceOverlayState.ACTION_DRAG_PREVIEW)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(workspaceControlReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(workspaceControlReceiver, filter)
        }
    }

    private fun renderGrid() {
        val pickerMode = primaryAppPkg != null && secondaryAppPkg == null && !primaryAppRatio.isFullScreen
        val records = app.packageStore.getAll().filterNot { record ->
            pickerMode && (record.packageName == primaryAppPkg || record.packageName == secondaryAppPkg)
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
            card.setOnClickListener {
                if (pickerMode) {
                    launchSecondApp(record)
                } else {
                    launchFirstApp(record)
                }
            }
            card.setOnLongClickListener {
                confirmRemove(record)
                true
            }
        }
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
        val memory = memoryStore.get(record.packageName)
        memoryStore.save(record.packageName, memory)

        primaryAppPkg = record.packageName
        secondaryAppPkg = null
        primaryAppSide = memory.side
        primaryAppRatio = memory.ratio

        syncWorkspaceAndApplySplit()

        if (splitEmbeddingManager.isSupported()) {
            app.runtime.prepareEmbeddedLaunchIntent(record)
                .onSuccess { shadowIntent ->
                    startActivity(shadowIntent)
                    renderGrid()
                }
                .onFailure(::showLaunchError)
        } else {
            app.runtime.launch(record, ContainerSizeProfile.phone(), splitEmbedded = false)
                .onSuccess { renderGrid() }
                .onFailure(::showLaunchError)
        }
    }

    private fun launchSecondApp(record: VirtualPackageRecord) {
        val firstPkg = primaryAppPkg ?: run {
            launchFirstApp(record)
            return
        }
        if (record.packageName == firstPkg) return

        secondaryAppPkg = record.packageName
        val secondSide = primaryAppSide.opposite()
        val secondRatio = primaryAppRatio.complement()
        memoryStore.save(record.packageName, AppWindowMemory(side = secondSide, ratio = secondRatio))

        syncWorkspaceAndApplySplit()

        app.runtime.prepareEmbeddedLaunchIntent(record)
            .onSuccess { shadowIntent ->
                val broadcast = Intent(WorkspaceOverlayState.ACTION_LAUNCH_SECOND_APP).apply {
                    setPackage(packageName)
                    putExtra(WorkspaceOverlayState.EXTRA_PACKAGE, firstPkg)
                    putExtra(WorkspaceOverlayState.EXTRA_LAUNCH_INTENT, shadowIntent)
                }
                sendBroadcast(broadcast)
                renderGrid()
            }
            .onFailure(::showLaunchError)
    }

    private fun handleGuestResize(packageName: String, newRatio: WorkspaceRatio, requestedSide: SplitSide?) {
        val primary = primaryAppPkg ?: packageName
        val secondary = secondaryAppPkg

        if (requestedSide != null && primaryAppRatio.isFullScreen && !newRatio.isFullScreen) {
            primaryAppSide = if (packageName == secondary) requestedSide.opposite() else requestedSide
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

    private fun handleGuestSwapSide() {
        if (primaryAppRatio.isFullScreen) return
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

    private fun handleGuestClosed(packageName: String) {
        when {
            packageName == secondaryAppPkg -> {
                secondaryAppPkg = null
            }
            packageName == primaryAppPkg -> {
                if (secondaryAppPkg != null) {
                    primaryAppPkg = secondaryAppPkg
                    secondaryAppPkg = null
                    primaryAppSide = primaryAppSide.opposite()
                    primaryAppRatio = primaryAppRatio.complement()
                } else {
                    primaryAppPkg = null
                }
            }
        }
        syncWorkspaceAndApplySplit()
        renderGrid()
    }

    private fun syncWorkspaceAndApplySplit() {
        WorkspaceOverlayState.save(
            this,
            primaryAppRatio.id,
            primaryAppPkg.orEmpty(),
            primaryAppSide.id,
            secondaryAppPkg.orEmpty(),
        )
        splitEmbeddingManager.applyConfig(
            WorkspaceSplitConfig(
                primaryAppRatio = primaryAppRatio,
                primaryAppSide = primaryAppSide,
                twoAppsActive = secondaryAppPkg != null,
            ),
        )
        sendBroadcast(
            Intent(WorkspaceOverlayState.ACTION_WORKSPACE_STATE_CHANGED).apply {
                setPackage(packageName)
            },
        )
    }

    private fun showLaunchError(error: Throwable) {
        AlertDialog.Builder(this)
            .setTitle("虚拟启动不可用")
            .setMessage(error.message ?: "未知错误")
            .setPositiveButton("知道了", null)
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

    private fun dp(value: Int): Int {
        return Math.max(1, Math.round(value * resources.displayMetrics.density))
    }
}
