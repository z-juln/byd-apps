package com.byd.splitpatcher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(Dispatchers.Main + Job())

    private lateinit var rvApps: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var tvSelectedTitle: TextView
    private lateinit var tvSelectedSub: TextView
    private lateinit var btnModeSimple: MaterialButton
    private lateinit var btnModeAdvanced: MaterialButton
    private lateinit var panelSimpleMode: View
    private lateinit var panelAdvancedMode: View
    private lateinit var etXmlEditor: XmlCodeEditText
    private lateinit var tvXmlValidation: TextView
    private lateinit var cbBydMeta: CheckBox
    private lateinit var cbAppResizeable: CheckBox
    private lateinit var cbActResizeable: CheckBox
    private lateinit var cbImmersive: CheckBox
    private lateinit var cbDefaultLayout: CheckBox
    private lateinit var cbSupportsPip: CheckBox
    private lateinit var cbForceLandscape: CheckBox
    private lateinit var llLayoutSizeRow: View
    private lateinit var etDefaultWidth: EditText
    private lateinit var etDefaultHeight: EditText
    private lateinit var btnStartPatch: MaterialButton
    private lateinit var btnRestoreOriginal: MaterialButton
    private lateinit var tvLog: TextView
    private lateinit var svLog: ScrollView
    private var tabApps: MaterialButton? = null
    private var tabConfig: MaterialButton? = null
    private var paneApps: View? = null
    private var paneConfig: View? = null

    private var isAdvancedMode = false
    private var isHighlighting = false

    private lateinit var adapter: AppListAdapter
    private lateinit var backupStore: OriginalBackupStore
    private lateinit var localSigner: LocalSigner

    private var allApps: List<InstalledAppItem> = emptyList()

    private var selectedSourceApks: List<File> = emptyList()
    private var selectedPackageName: String? = null
    private var selectedDisplayName: String = ""
    private var selectedVersionName: String = ""
    private var isPatching = false

    private var pendingInstallApks: List<File>? = null
    private var pendingInstallPackage: String? = null
    private var pendingInstallLabel: String = ""

    private val installFeedbackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val msg = intent.getStringExtra(InstallResultReceiver.EXTRA_MESSAGE).orEmpty()
            val success = intent.getBooleanExtra(InstallResultReceiver.EXTRA_SUCCESS, false)
            if (msg.isNotEmpty()) {
                appendLog(msg)
                if (success) {
                    loadInstalledApps()
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("安装未完成")
                        .setMessage(msg)
                        .setPositiveButton("知道了", null)
                        .show()
                }
            }
        }
    }

    private val uninstallLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val pkg = pendingInstallPackage
        val apks = pendingInstallApks
        val label = pendingInstallLabel
        pendingInstallPackage = null
        pendingInstallApks = null
        pendingInstallLabel = ""

        if (apks == null || pkg == null) return@registerForActivityResult

        if (isPackageInstalled(pkg)) {
            appendLog("⚠️ 原版尚未卸载，已暂停安装 $label。如需继续请重新点击按钮。")
        } else {
            appendLog("原版已卸载，正在自动拉起安装 $label…")
            installApks(apks)
        }
    }

    private val pickApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            handlePickedApkUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        backupStore = OriginalBackupStore(this)
        localSigner = LocalSigner(this)

        rvApps = findViewById(R.id.rvApps)
        etSearch = findViewById(R.id.etSearch)
        tvSelectedTitle = findViewById(R.id.tvSelectedTitle)
        tvSelectedSub = findViewById(R.id.tvSelectedSub)
        btnModeSimple = findViewById(R.id.btnModeSimple)
        btnModeAdvanced = findViewById(R.id.btnModeAdvanced)
        panelSimpleMode = findViewById(R.id.panelSimpleMode)
        panelAdvancedMode = findViewById(R.id.panelAdvancedMode)
        etXmlEditor = findViewById(R.id.etXmlEditor)
        tvXmlValidation = findViewById(R.id.tvXmlValidation)
        cbBydMeta = findViewById(R.id.cbBydMeta)
        cbAppResizeable = findViewById(R.id.cbAppResizeable)
        cbActResizeable = findViewById(R.id.cbActResizeable)
        cbImmersive = findViewById(R.id.cbImmersive)
        cbDefaultLayout = findViewById(R.id.cbDefaultLayout)
        cbSupportsPip = findViewById(R.id.cbSupportsPip)
        cbForceLandscape = findViewById(R.id.cbForceLandscape)
        llLayoutSizeRow = findViewById(R.id.llLayoutSizeRow)
        etDefaultWidth = findViewById(R.id.etDefaultWidth)
        etDefaultHeight = findViewById(R.id.etDefaultHeight)
        btnStartPatch = findViewById(R.id.btnStartPatch)

        btnModeSimple.setOnClickListener { switchMode(advanced = false) }
        btnModeAdvanced.setOnClickListener { switchMode(advanced = true) }

        etXmlEditor.setText(ManifestXmlValidator.DEFAULT_TEMPLATE)
        etXmlEditor.applySyntaxHighlight()
        validateAdvancedXml(etXmlEditor.text?.toString().orEmpty())

        etXmlEditor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (isHighlighting) return
                isHighlighting = true
                etXmlEditor.applySyntaxHighlight()
                isHighlighting = false
                validateAdvancedXml(s?.toString().orEmpty())
            }
        })

        cbDefaultLayout.setOnCheckedChangeListener { _, isChecked ->
            llLayoutSizeRow.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        findViewById<MaterialButton>(R.id.btnPresetPhone).setOnClickListener {
            etDefaultWidth.setText("420dp")
            etDefaultHeight.setText("760dp")
        }
        findViewById<MaterialButton>(R.id.btnPresetHalf).setOnClickListener {
            etDefaultWidth.setText("50%")
            etDefaultHeight.setText("85%")
        }
        findViewById<MaterialButton>(R.id.btnPresetThird).setOnClickListener {
            etDefaultWidth.setText("33%")
            etDefaultHeight.setText("90%")
        }
        btnRestoreOriginal = findViewById(R.id.btnRestoreOriginal)
        tvLog = findViewById(R.id.tvLog)
        svLog = findViewById(R.id.svLog)

        tabApps = findViewById(R.id.tabApps)
        tabConfig = findViewById(R.id.tabConfig)
        paneApps = findViewById(R.id.paneApps)
        paneConfig = findViewById(R.id.paneConfig)
        tabApps?.setOnClickListener { switchPhoneTab(showConfig = false) }
        tabConfig?.setOnClickListener { switchPhoneTab(showConfig = true) }

        adapter = AppListAdapter { item ->
            selectedSourceApks = item.apkFiles
            selectedPackageName = item.packageName
            selectedDisplayName = item.appName
            selectedVersionName = item.versionName
            refreshSelectedHeader()
            btnStartPatch.isEnabled = !isPatching
            setLog("已选择：${item.appName} (${item.packageName})\n点击「一键修改并安装」即可自动备份原版、修改重签并安装。")
            switchPhoneTab(showConfig = true)
        }

        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))
        rvApps.adapter = adapter

        findViewById<MaterialButton>(R.id.btnHelp).setOnClickListener { showHelpDialog() }
        findViewById<MaterialButton>(R.id.btnAbout).setOnClickListener { showAboutDialog() }
        findViewById<MaterialButton>(R.id.btnRefresh).setOnClickListener { loadInstalledApps() }
        findViewById<MaterialButton>(R.id.btnPickApk).setOnClickListener {
            pickApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterApps(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnStartPatch.setOnClickListener { startOneClickPatchAndInstall() }
        btnRestoreOriginal.setOnClickListener { restoreOriginalBackup() }

        ContextCompat.registerReceiver(
            this,
            installFeedbackReceiver,
            IntentFilter(InstallResultReceiver.ACTION_INSTALL_FEEDBACK),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        loadInstalledApps()
        checkForUpdates(getCurrentVersionName(), silent = true)
    }

    private fun getCurrentVersionName(): String {
        return runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0.0"
    }

    private fun switchPhoneTab(showConfig: Boolean) {
        val appsView = paneApps ?: return
        val configView = paneConfig ?: return
        appsView.visibility = if (showConfig) View.GONE else View.VISIBLE
        configView.visibility = if (showConfig) View.VISIBLE else View.GONE
        tabApps?.apply {
            backgroundTintList = getColorStateList(if (showConfig) R.color.bg_card_elevated else R.color.accent)
            setTextColor(getColor(if (showConfig) R.color.text_secondary else R.color.text_primary))
        }
        tabConfig?.apply {
            backgroundTintList = getColorStateList(if (showConfig) R.color.accent else R.color.bg_card_elevated)
            setTextColor(getColor(if (showConfig) R.color.text_primary else R.color.text_secondary))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (paneConfig?.visibility == View.VISIBLE && paneApps != null) {
            switchPhoneTab(showConfig = false)
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(installFeedbackReceiver) }
    }

    private fun refreshSelectedHeader() {
        val backup = backupStore.getBackup(selectedPackageName)
        tvSelectedTitle.text = selectedDisplayName.ifEmpty { "未选择应用" }
        val backupHint = if (backup != null) {
            "\n原版已备份：${backup.backupDir.absolutePath}"
        } else {
            "\n原版尚未备份（首次修改时自动备份）"
        }
        tvSelectedSub.text = "${selectedPackageName ?: "未知包名"}  |  共 ${selectedSourceApks.size} 个 APK$backupHint"
        val packageName = selectedPackageName
        val packageInstalled = !packageName.isNullOrBlank() && isPackageInstalled(packageName)
        val modifiedVersionInstalled = packageInstalled && isSignedByLocalKey(packageName!!)
        // 仅有“原版备份”不代表修改版已安装。原版仍在时直接隐藏恢复按钮，
        // 只有当前装的是本工具签名的修改版（或已卸载但有原版备份）时才显示。
        val canRestore = !isPatching && backup != null && (!packageInstalled || modifiedVersionInstalled)
        btnRestoreOriginal.visibility = if (canRestore) View.VISIBLE else View.GONE
        btnRestoreOriginal.isEnabled = canRestore
    }

    private fun showHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.help_title)
            .setMessage(R.string.help_content)
            .setPositiveButton("我知道了", null)
            .show()
    }

    private fun showAboutDialog() {
        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0.0"

        val authorName = "z-juln"
        val authorUrl = "https://github.com/z-juln"
        val repoUrl = UpdateChecker.REPO_URL
        val rawText = """
            应用名称：分屏适配助手
            当前版本：v$versionName
            开发者：$authorName（个人开发，非比亚迪官方）
            开源地址：$repoUrl
            
            说明：本工具仅在本地修改 APK 元数据并重签名，不收集任何用户数据。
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
            .setTitle("关于分屏适配助手")
            .setMessage(spannable)
            .setPositiveButton("检查更新") { _, _ -> checkForUpdates(versionName) }
            .setNeutralButton("更新日志") { _, _ -> showChangelogDialog() }
            .setNegativeButton("关闭", null)
            .show()

        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            movementMethod = LinkMovementMethod.getInstance()
            setLinkTextColor(getColor(R.color.accent))
        }
    }

    private fun showChangelogDialog() {
        appendLog("正在加载更新日志…")
        uiScope.launch {
            val changelog = withContext(Dispatchers.IO) {
                UpdateChecker.fetchChangelog()
            }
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
            appendLog("正在检查更新（当前 v$currentVersion）…")
        }
        uiScope.launch {
            val result = withContext(Dispatchers.IO) {
                UpdateChecker.check(currentVersion)
            }
            if (silent && !result.hasUpdate) {
                return@launch
            }
            appendLog(result.message)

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

    private fun loadInstalledApps() {
        appendLog("正在扫描已安装的第三方应用…")
        uiScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val pm = packageManager
                val packages = pm.getInstalledPackages(0)
                packages.mapNotNull { pkgInfo ->
                    val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
                    val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    if (isSystem) return@mapNotNull null
                    if (pkgInfo.packageName == packageName) return@mapNotNull null

                    val apkList = mutableListOf<File>()
                    val base = File(appInfo.sourceDir)
                    if (base.exists()) apkList.add(base)
                    appInfo.splitSourceDirs?.forEach { splitPath ->
                        val f = File(splitPath)
                        if (f.exists()) apkList.add(f)
                    }
                    if (apkList.isEmpty()) return@mapNotNull null

                    InstalledAppItem(
                        appName = appInfo.loadLabel(pm).toString(),
                        packageName = pkgInfo.packageName,
                        versionName = pkgInfo.versionName ?: "?",
                        icon = appInfo.loadIcon(pm),
                        apkFiles = apkList,
                    )
                }.sortedBy { it.appName.lowercase() }
            }
            allApps = loaded
            filterApps(etSearch.text?.toString().orEmpty())
            appendLog("扫描完成，共找到 ${loaded.size} 个第三方应用。")
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allApps
        } else {
            allApps.filter {
                it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        adapter.submitList(filtered)
    }

    private fun handlePickedApkUri(uri: Uri) {
        uiScope.launch {
            setLog("正在读取本地 APK 文件…")
            val copied = withContext(Dispatchers.IO) {
                val fileName = queryDisplayName(uri) ?: "picked_${System.currentTimeMillis()}.apk"
                val dest = File(cacheDir, fileName)
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("无法读取所选文件")
                dest
            }

            val pkgInfo = packageManager.getPackageArchiveInfo(copied.absolutePath, 0)
            val pkgName = pkgInfo?.packageName
            val label = copied.nameWithoutExtension

            adapter.setSelected(null)
            selectedSourceApks = listOf(copied)
            selectedPackageName = pkgName
            selectedDisplayName = label
            selectedVersionName = pkgInfo?.versionName ?: ""

            refreshSelectedHeader()
            btnStartPatch.isEnabled = !isPatching
            appendLog("已加载本地 APK：${copied.name} (包名：${pkgName ?: "未知"})")
            switchPhoneTab(showConfig = true)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                return c.getString(0)
            }
        }
        return null
    }

    private fun switchMode(advanced: Boolean) {
        if (isAdvancedMode == advanced) return
        isAdvancedMode = advanced
        panelSimpleMode.visibility = if (advanced) View.GONE else View.VISIBLE
        panelAdvancedMode.visibility = if (advanced) View.VISIBLE else View.GONE

        if (advanced) {
            btnModeAdvanced.setBackgroundColor(getColor(R.color.accent))
            btnModeAdvanced.setTextColor(getColor(R.color.text_primary))
            btnModeSimple.setBackgroundColor(getColor(R.color.bg_card_elevated))
            btnModeSimple.setTextColor(getColor(R.color.text_secondary))
            validateAdvancedXml(etXmlEditor.text?.toString().orEmpty())
        } else {
            btnModeSimple.setBackgroundColor(getColor(R.color.accent))
            btnModeSimple.setTextColor(getColor(R.color.text_primary))
            btnModeAdvanced.setBackgroundColor(getColor(R.color.bg_card_elevated))
            btnModeAdvanced.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun validateAdvancedXml(text: String): XmlValidationResult {
        val result = ManifestXmlValidator.validate(text)
        if (result.isValid) {
            etXmlEditor.clearErrorRange()
            tvXmlValidation.text = "✅ XML 语法校验通过"
            tvXmlValidation.setTextColor(getColor(R.color.success))
        } else {
            etXmlEditor.setErrorRange(result.errorStartOffset, result.errorEndOffset)
            tvXmlValidation.text = "❌ ${result.errorMessage}"
            tvXmlValidation.setTextColor(getColor(R.color.danger))
        }
        return result
    }

    private fun startOneClickPatchAndInstall() {
        if (isPatching || selectedSourceApks.isEmpty()) return

        val pkg = selectedPackageName
        val isOriginalInstalled = !pkg.isNullOrBlank() &&
            isPackageInstalled(pkg) &&
            !isSignedByLocalKey(pkg)

        if (isOriginalInstalled) {
            AlertDialog.Builder(this)
                .setTitle("⚠️ 风险警告：原 App 将被卸载")
                .setMessage(
                    "使用本功能重签名后，由于 Android 签名机制限制，无法直接覆盖原版应用。\n\n" +
                        "安装修改版前必须卸载原版「$selectedDisplayName」，这将导致：\n" +
                        "• 原 App 及其本地数据全部丢失（需重新登录或提前云同步）\n" +
                        "• 本工具仅自动备份原版 APK 安装包（不含应用数据）\n\n" +
                        "请确认已备份重要数据后再继续。",
                )
                .setNegativeButton("取消", null)
                .setPositiveButton("已知晓风险，继续") { _, _ ->
                    proceedOneClickPatchAndInstall()
                }
                .show()
            return
        }

        proceedOneClickPatchAndInstall()
    }

    private fun proceedOneClickPatchAndInstall() {
        if (isPatching || selectedSourceApks.isEmpty()) return

        var simpleOptions: PatchOptions? = null
        var advancedSpec: AdvancedPatchSpec? = null

        if (isAdvancedMode) {
            val validation = validateAdvancedXml(etXmlEditor.text?.toString().orEmpty())
            if (!validation.isValid || validation.spec == null) {
                AlertDialog.Builder(this)
                    .setTitle("XML 语法校验未通过")
                    .setMessage("${validation.errorMessage}\n\n请修正红色波浪线标出的错误后再生成。")
                    .setPositiveButton("去修改", null)
                    .show()
                return
            }
            advancedSpec = validation.spec
        } else {
            val options = PatchOptions(
                addBydSplitMeta = cbBydMeta.isChecked,
                setAppResizeable = cbAppResizeable.isChecked,
                forceActivityResizeable = cbActResizeable.isChecked,
                setImmersive = cbImmersive.isChecked,
                setDefaultLayout = cbDefaultLayout.isChecked,
                defaultWidth = etDefaultWidth.text?.toString().orEmpty(),
                defaultHeight = etDefaultHeight.text?.toString().orEmpty(),
                setSupportsPip = cbSupportsPip.isChecked,
                setForceLandscape = cbForceLandscape.isChecked,
            )
            if (!options.addBydSplitMeta && !options.setAppResizeable && !options.forceActivityResizeable &&
                !options.setImmersive && !options.setDefaultLayout && !options.setSupportsPip && !options.setForceLandscape
            ) {
                Toast.makeText(this, "请至少勾选一项修改选项", Toast.LENGTH_SHORT).show()
                return
            }
            simpleOptions = options
        }

        isPatching = true
        btnStartPatch.isEnabled = false
        btnRestoreOriginal.isEnabled = false
        setLog("开始一键处理（${if (isAdvancedMode) "高级编辑模式" else "小白模式"}）：$selectedDisplayName …")

        uiScope.launch {
            try {
                val pkg = selectedPackageName
                val result = withContext(Dispatchers.IO) {
                    val inputApks = if (!pkg.isNullOrBlank()) {
                        val backup = backupStore.ensureBackup(
                            packageName = pkg,
                            displayName = selectedDisplayName,
                            versionName = selectedVersionName,
                            sourceApks = selectedSourceApks,
                            onLog = { line -> runOnUiThread { appendLog(line) } },
                        )
                        backup.backupApks
                    } else {
                        selectedSourceApks
                    }

                    val pipeline = ApkPatchPipeline(this@MainActivity)
                    if (advancedSpec != null) {
                        pipeline.patchApksAdvanced(
                            sourceApks = inputApks,
                            packageName = pkg,
                            displayName = selectedDisplayName,
                            spec = advancedSpec,
                            onLog = { line -> runOnUiThread { appendLog(line) } },
                        )
                    } else {
                        pipeline.patchApks(
                            sourceApks = inputApks,
                            packageName = pkg,
                            displayName = selectedDisplayName,
                            options = simpleOptions!!,
                            onLog = { line -> runOnUiThread { appendLog(line) } },
                        )
                    }
                }

                refreshSelectedHeader()
                appendLog("\n✅ 修改并重签名完成！输出目录：${result.signedApks.first().parentFile?.absolutePath}")

                val needsUninstall = !pkg.isNullOrBlank() &&
                    isPackageInstalled(pkg) &&
                    !isSignedByLocalKey(pkg)

                if (needsUninstall) {
                    appendLog("检测到已安装原版（签名不同），正在弹出卸载确认，卸载后将自动安装修改版…")
                    pendingInstallPackage = pkg
                    pendingInstallApks = result.signedApks
                    pendingInstallLabel = "修改版"
                    val uninstallIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                    uninstallLauncher.launch(uninstallIntent)
                } else {
                    appendLog("正在自动拉起安装修改版…")
                    installApks(result.signedApks)
                }
            } catch (e: Throwable) {
                appendLog("\n❌ 处理失败：${e.javaClass.simpleName}: ${e.message}")
                e.printStackTrace()
            } finally {
                isPatching = false
                btnStartPatch.isEnabled = selectedSourceApks.isNotEmpty()
                refreshSelectedHeader()
            }
        }
    }

    private fun restoreOriginalBackup() {
        val pkg = selectedPackageName ?: return
        val backup = backupStore.getBackup(pkg)
        if (backup == null) {
            Toast.makeText(this, "未找到该应用的原版备份", Toast.LENGTH_SHORT).show()
            return
        }

        setLog("准备恢复原版：${backup.displayName} ($pkg)")
        appendLog("备份位置：${backup.backupDir.absolutePath}")

        if (isPackageInstalled(pkg)) {
            appendLog("正在弹出卸载当前版本确认，卸载后将自动装回原版 APK…")
            pendingInstallPackage = pkg
            pendingInstallApks = backup.backupApks
            pendingInstallLabel = "原版"
            val uninstallIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
            uninstallLauncher.launch(uninstallIntent)
        } else {
            appendLog("当前未安装，正在直接安装备份的原版 APK…")
            installApks(backup.backupApks)
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            packageManager.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)
    }

    private fun isSignedByLocalKey(pkg: String): Boolean {
        return runCatching {
            val localCertBytes = localSigner.getOrCreateSignerConfig().certificates.first().encoded
            val pkgInfo = packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = pkgInfo.signingInfo ?: return false
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            signers?.any { it.toByteArray().contentEquals(localCertBytes) } == true
        }.getOrDefault(false)
    }

    private fun installApks(apks: List<File>) {
        if (apks.size == 1) {
            val apk = apks.first()
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } else {
            installSplitApks(apks)
        }
    }

    private fun installSplitApks(apks: List<File>) {
        appendLog("正在通过系统 PackageInstaller 安装 ${apks.size} 个分包…")
        uiScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val installer = packageManager.packageInstaller
                    val params = PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                    )
                    val sessionId = installer.createSession(params)
                    installer.openSession(sessionId).use { session ->
                        apks.forEachIndexed { idx, file ->
                            session.openWrite("split_$idx.apk", 0, file.length()).use { out ->
                                FileInputStream(file).use { input ->
                                    input.copyTo(out, bufferSize = 32 * 1024)
                                }
                                session.fsync(out)
                            }
                        }
                        val intent = Intent(this@MainActivity, InstallResultReceiver::class.java)
                        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                        } else {
                            PendingIntent.FLAG_UPDATE_CURRENT
                        }
                        val pendingIntent = PendingIntent.getBroadcast(
                            this@MainActivity,
                            sessionId,
                            intent,
                            flags,
                        )
                        session.commit(pendingIntent.intentSender)
                    }
                }
            } catch (e: Exception) {
                appendLog("❌ 分包安装启动失败：${e.message}")
            }
        }
    }

    private fun setLog(text: String) {
        tvLog.text = text
        svLog.post { svLog.fullScroll(View.FOCUS_DOWN) }
    }

    private fun appendLog(line: String) {
        val current = tvLog.text?.toString().orEmpty()
        tvLog.text = if (current.isEmpty()) line else "$current\n$line"
        svLog.post { svLog.fullScroll(View.FOCUS_DOWN) }
    }
}
