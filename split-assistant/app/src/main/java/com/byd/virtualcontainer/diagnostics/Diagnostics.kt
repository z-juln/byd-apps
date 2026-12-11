package com.byd.virtualcontainer.diagnostics

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.webkit.WebView
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BPackageManager
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 无 adb 车机诊断：面包屑、崩溃落盘、导出 zip、降级启动开关。
 */
object Diagnostics {
    private const val TAG = "SplitDiag"
    private const val DIR_NAME = "diagnostics"
    private const val BREADCRUMB_FILE = "breadcrumb.log"
    private const val LAST_CRASH_META = "last_crash.txt"
    private const val SNAPSHOT_FILE = "runtime-snapshot.txt"
    private const val MAX_BREADCRUMB_BYTES = 1024 * 1024

    @Volatile
    private var appContext: Context? = null

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "split-diag-io").apply { isDaemon = true }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        installCrashHandlers(context.applicationContext)
        breadcrumb(
            "boot",
            "pid=${Process.myPid()} process=${processName(context)} sdk=${Build.VERSION.SDK_INT} " +
                "release=${Build.VERSION.RELEASE} model=${Build.MODEL} brand=${Build.BRAND} " +
                "device=${Build.DEVICE} fingerprint=${Build.FINGERPRINT}",
        )
        snapshot(context, "boot")
    }

    fun snapshot(context: Context, reason: String) {
        val body = buildString {
            appendLine("time=${timestamp()} reason=$reason")
            append(deviceInfo(context))
            appendLine("--- runtime ---")
            appendLine(runtimeState())
            appendLine("--- processes ---")
            appendLine(processDump(context))
            appendLine("--- memory ---")
            appendLine(memoryDump(context))
        }
        breadcrumb("snapshot", reason)
        runCatching {
            File(dir(context), SNAPSHOT_FILE).writeText(body, Charsets.UTF_8)
            File(dir(context), "snapshot-$reason.txt").writeText(body, Charsets.UTF_8)
        }
        // 关键节点同步落盘，避免闪退时异步队列来不及写完。
        appendSync(context, "snapshot.detail | $reason | ${runtimeState().replace('\n', ' ')}")
    }

    fun dir(context: Context): File {
        val base = context.getExternalFilesDir(DIR_NAME)
            ?: File(context.filesDir, DIR_NAME)
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun breadcrumb(step: String, detail: String = "") {
        val ctx = appContext ?: return
        val line = buildString {
            append(timestamp())
            append(" [")
            append(processName(ctx))
            append("] ")
            append(step)
            if (detail.isNotBlank()) {
                append(" | ")
                append(detail)
            }
            append('\n')
        }
        Log.i(TAG, "$step $detail")
        val critical = step.startsWith("launch") ||
            step.startsWith("tf.") ||
            step.startsWith("crash") ||
            step.startsWith("install") ||
            step.startsWith("import") ||
            step.startsWith("runtime")
        if (critical) {
            appendRaw(ctx, line)
        } else {
            io.execute { appendRaw(ctx, line) }
        }
    }

    private fun appendSync(context: Context, detail: String) {
        appendRaw(
            context,
            "${timestamp()} [${processName(context)}] $detail\n",
        )
    }

    @Synchronized
    private fun appendRaw(ctx: Context, line: String) {
        runCatching {
            val file = File(dir(ctx), BREADCRUMB_FILE)
            if (file.length() > MAX_BREADCRUMB_BYTES) {
                val truncated = File(dir(ctx), "breadcrumb.prev.log")
                file.renameTo(truncated)
            }
            FileOutputStream(file, true).use {
                it.write(line.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
        }.onFailure {
            Log.w(TAG, "breadcrumb write failed", it)
        }
    }

    fun lastCrashSummary(context: Context): String? {
        val meta = File(dir(context), LAST_CRASH_META)
        if (!meta.exists()) return null
        return runCatching { meta.readText(Charsets.UTF_8).trim() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * 打包 diagnostics 目录为 zip，优先写到 Downloads，失败则留在 app 目录。
     * @return 用户可读路径说明
     */
    fun exportZip(context: Context): Result<String> = runCatching {
        breadcrumb("export", "begin")
        val sourceDir = dir(context)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val zipName = "split-assistant-diag-$stamp.zip"
        val localZip = File(sourceDir, zipName)
        val collected = collectDiagnosticFiles(context, sourceDir, zipName)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(localZip))).use { zip ->
            val index = StringBuilder()
            index.appendLine("exported=${timestamp()}")
            collected.forEach { (entry, file) ->
                runCatching {
                    zip.putNextEntry(ZipEntry(entry))
                    FileInputStream(file).use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                    index.appendLine("$entry | ${file.absolutePath} | ${file.length()} | ${file.lastModified()}")
                }.onFailure {
                    index.appendLine("$entry | ${file.absolutePath} | skipped ${it.javaClass.simpleName}: ${it.message}")
                }
            }
            zip.putNextEntry(ZipEntry("device-info.txt"))
            zip.write(deviceInfo(context).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            index.appendLine("device-info.txt | generated")
            val exits = processExitDump(context)
            zip.putNextEntry(ZipEntry("process-exit.txt"))
            zip.write(exits.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            index.appendLine("process-exit.txt | generated")
            val logcat = readOwnLogcat()
            if (logcat.isNotBlank()) {
                zip.putNextEntry(ZipEntry("logcat.txt"))
                zip.write(logcat.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                index.appendLine("logcat.txt | generated")
            }
            zip.putNextEntry(ZipEntry("export-index.txt"))
            zip.write(index.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val publicPath = copyToDownloads(context, localZip, zipName)
        breadcrumb("export", "done local=${localZip.absolutePath} public=$publicPath")
        if (publicPath != null) {
            "已导出到下载目录：\n$publicPath\n\n应用目录副本：\n${localZip.absolutePath}"
        } else {
            "已导出到应用目录（请用文件管理打开）：\n${localZip.absolutePath}"
        }
    }

    private fun collectDiagnosticFiles(
        context: Context,
        sourceDir: File,
        zipName: String,
    ): List<Pair<String, File>> {
        val collected = LinkedHashMap<String, Pair<String, File>>()
        val usedEntries = mutableSetOf<String>()

        fun add(entry: String, file: File) {
            if (!file.isFile) return
            if (file.name == zipName || file.name.endsWith(".zip")) return
            if (file.length() > 8L * 1024 * 1024) return
            val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            if (collected.containsKey(key)) return
            var name = entry
            var suffix = 2
            while (!usedEntries.add(name)) {
                name = "$entry.$suffix"
                suffix += 1
            }
            collected[key] = name to file
        }

        sourceDir.listFiles()
            ?.filter { it.isFile }
            ?.forEach { add(it.name, it) }

        val roots = listOfNotNull(
            File(context.filesDir, DIR_NAME) to "internal",
            context.filesDir to "internal-files",
            context.cacheDir to "internal-cache",
            context.getExternalFilesDir(null) to "external",
            context.externalCacheDir to "external-cache",
            context.filesDir.parentFile?.let { File(it, "blackbox") } to "internal-blackbox",
            context.getExternalFilesDir(null)?.let { File(it, "blackbox") } to "external-blackbox",
        )
        roots.forEach rootLoop@{ (root, prefix) ->
            if (!root.exists()) return@rootLoop
            root.walkTopDown()
                .maxDepth(16)
                .onEnter { dir ->
                    dir.name != "virtual-apks" &&
                        dir.name != "lib" &&
                        dir.name != "oat" &&
                        !(dir.name == "app" && dir.absolutePath.contains("/blackbox/data/"))
                }
                .forEach fileLoop@{ file ->
                    if (!file.isFile) return@fileLoop
                    if (!isDiagnosticFile(file)) return@fileLoop
                    val relative = file.relativeToOrNull(root)?.path ?: file.name
                    val parentPath = runCatching { file.parentFile?.canonicalPath }.getOrNull()
                    val sourcePath = runCatching { sourceDir.canonicalPath }.getOrDefault(sourceDir.absolutePath)
                    val entry = if (prefix == "external" && parentPath == sourcePath) {
                        file.name
                    } else {
                        "$prefix/$relative"
                    }
                    add(entry, file)
                }
        }
        return collected.values.toList()
    }

    private fun isDiagnosticFile(file: File): Boolean {
        if (file.name.startsWith("crash-") ||
            file.name == "last_crash.txt" ||
            file.name == "virtual_launch_fail.txt" ||
            file.name == "guest.log" ||
            file.name.startsWith("breadcrumb") ||
            file.name.startsWith("snapshot") ||
            file.name == "runtime-snapshot.txt"
        ) {
            return true
        }
        var parent = file.parentFile
        repeat(16) {
            if (parent == null) return false
            if (parent?.name == DIR_NAME) return true
            parent = parent?.parentFile
        }
        return false
    }

    private fun processExitDump(context: Context): String {
        if (Build.VERSION.SDK_INT < 30) return "unsupported sdk=${Build.VERSION.SDK_INT}\n"
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 20)
            if (exits.isEmpty()) return@runCatching "none\n"
            buildString {
                exits.forEachIndexed { index, info ->
                    appendLine("[$index] process=${info.processName} pid=${info.pid} reason=${info.reason} status=${info.status}")
                    appendLine("time=${info.timestamp} importance=${info.importance} pss=${info.pss} rss=${info.rss}")
                    appendLine("description=${info.description}")
                    val trace = runCatching {
                        info.traceInputStream?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (!trace.isNullOrBlank()) {
                        appendLine("trace:")
                        appendLine(trace.take(64 * 1024))
                    }
                    appendLine()
                }
            }
        }.getOrElse { "process exit dump failed: ${it.javaClass.simpleName}: ${it.message}\n" }
    }

    private fun readOwnLogcat(): String {
        return runCatching {
            val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "800", "-v", "threadtime"))
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            if (text.contains("Permission denied", ignoreCase = true) ||
                text.contains("not permitted", ignoreCase = true)
            ) {
                ""
            } else {
                text.takeLast(512 * 1024)
            }
        }.getOrDefault("")
    }

    private fun copyToDownloads(context: Context, localZip: File, zipName: String): String? {
        // 1) MediaStore（API 29+ 无需存储权限）
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, zipName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(localZip).use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return "Downloads/$zipName"
            }.onFailure { Log.w(TAG, "MediaStore export failed", it) }
        }

        // 2) 传统 Downloads 目录
        return runCatching {
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloads.exists()) downloads.mkdirs()
            val dest = File(downloads, zipName)
            FileInputStream(localZip).use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            dest.absolutePath
        }.onFailure {
            Log.w(TAG, "public Downloads export failed", it)
        }.getOrNull()
    }

    private fun installCrashHandlers(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            persistCrash(context, thread, throwable)
            previous?.uncaughtException(thread, throwable)
        }
        runCatching {
            BlackBoxCore.get().setExceptionHandler { thread, throwable ->
                persistCrash(context, thread, throwable)
            }
        }
    }

    private fun persistCrash(context: Context, thread: Thread, throwable: Throwable) {
        runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
            val body = buildString {
                appendLine("time=$stamp")
                appendLine("process=${processName(context)}")
                appendLine("thread=${thread.name}")
                appendLine("sdk=${Build.VERSION.SDK_INT}")
                appendLine("model=${Build.MODEL}")
                appendLine()
                append(sw.toString())
            }
            val crashFile = File(dir(context), "crash-$stamp.txt")
            crashFile.writeText(body, Charsets.UTF_8)
            File(dir(context), LAST_CRASH_META).writeText(
                "time=$stamp process=${processName(context)}\n${throwable.javaClass.name}: ${throwable.message}",
                Charsets.UTF_8,
            )
            // 尽力复制到 Downloads，方便文件管理直接看到
            runCatching {
                val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloads.exists()) downloads.mkdirs()
                File(downloads, "split-assistant-crash-$stamp.txt").writeText(body, Charsets.UTF_8)
            }
            breadcrumb("crash", "${throwable.javaClass.simpleName}: ${throwable.message}")
            Log.e(TAG, "crash persisted ${crashFile.absolutePath}", throwable)
        }
    }

    private fun deviceInfo(context: Context): String = buildString {
        val dm = context.resources.displayMetrics
        val cfg = context.resources.configuration
        val pkgInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        appendLine("--- app ---")
        appendLine("package=${context.packageName}")
        appendLine("version=${pkgInfo?.versionName} code=${pkgInfo?.longVersionCode}")
        appendLine("targetSdk=${context.applicationInfo.targetSdkVersion} minSdk=${context.applicationInfo.minSdkVersion}")
        appendLine("debuggable=${(context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0}")
        appendLine("firstInstall=${pkgInfo?.firstInstallTime} lastUpdate=${pkgInfo?.lastUpdateTime}")
        appendLine("sourceDir=${context.applicationInfo.sourceDir}")
        appendLine("process=${processName(context)} pid=${Process.myPid()} uid=${Process.myUid()} user=${Process.myUid() / 100000}")

        appendLine("--- android ---")
        appendLine("sdk=${Build.VERSION.SDK_INT}")
        appendLine("release=${Build.VERSION.RELEASE}")
        appendLine("releaseOrCodename=${if (Build.VERSION.SDK_INT >= 30) Build.VERSION.RELEASE_OR_CODENAME else Build.VERSION.RELEASE}")
        appendLine("codename=${Build.VERSION.CODENAME}")
        appendLine("previewSdk=${Build.VERSION.PREVIEW_SDK_INT}")
        appendLine("incremental=${Build.VERSION.INCREMENTAL}")
        appendLine("securityPatch=${Build.VERSION.SECURITY_PATCH}")
        appendLine("baseOs=${Build.VERSION.BASE_OS}")
        appendLine("mediaPerformanceClass=${if (Build.VERSION.SDK_INT >= 31) Build.VERSION.MEDIA_PERFORMANCE_CLASS else "n/a"}")

        appendLine("--- vehicle ---")
        appendLine("brand=${Build.BRAND}")
        appendLine("manufacturer=${Build.MANUFACTURER}")
        appendLine("model=${Build.MODEL}")
        appendLine("device=${Build.DEVICE}")
        appendLine("product=${Build.PRODUCT}")
        appendLine("board=${Build.BOARD}")
        appendLine("hardware=${Build.HARDWARE}")
        appendLine("bootloader=${Build.BOOTLOADER}")
        appendLine("radio=${runCatching { Build.getRadioVersion() }.getOrNull()}")
        appendLine("displayId=${Build.DISPLAY}")
        appendLine("buildId=${Build.ID}")
        appendLine("buildType=${Build.TYPE}")
        appendLine("buildTags=${Build.TAGS}")
        appendLine("buildUser=${Build.USER}")
        appendLine("buildHost=${Build.HOST}")
        appendLine("buildTime=${Build.TIME}")
        appendLine("fingerprint=${Build.FINGERPRINT}")
        appendLine("socManufacturer=${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else "n/a"}")
        appendLine("socModel=${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "n/a"}")
        appendLine("sku=${if (Build.VERSION.SDK_INT >= 31) Build.SKU else "n/a"}")
        appendLine("odmSku=${if (Build.VERSION.SDK_INT >= 31) Build.ODM_SKU else "n/a"}")
        appendLine("kernel=${System.getProperty("os.version")}")
        appendLine("kernelDetail=${readFirstLine("/proc/version")}")
        appendLine("vm=${System.getProperty("java.vm.name")} ${System.getProperty("java.vm.version")}")

        appendLine("--- abi ---")
        appendLine("abi=${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("abi32=${Build.SUPPORTED_32_BIT_ABIS.joinToString()}")
        appendLine("abi64=${Build.SUPPORTED_64_BIT_ABIS.joinToString()}")

        appendLine("--- display ---")
        appendLine("display=${dm.widthPixels}x${dm.heightPixels} density=${dm.density} dpi=${dm.densityDpi}")
        appendLine("xdpi=${dm.xdpi} ydpi=${dm.ydpi}")
        appendLine("screenDp=${cfg.screenWidthDp}x${cfg.screenHeightDp} smallest=${cfg.smallestScreenWidthDp} orient=${cfg.orientation}")
        appendLine("fontScale=${cfg.fontScale} uiMode=${cfg.uiMode} densityDpiCfg=${cfg.densityDpi}")
        appendLine("locale=${cfg.locales.toLanguageTags()} timezone=${java.util.TimeZone.getDefault().id}")
        appendLine(displayDump(context))
        appendLine(windowMetricsDump(context))

        appendLine("--- runtime env ---")
        appendLine("overlay=${Settings.canDrawOverlays(context)}")
        appendLine("selinux=${selinuxState()}")
        appendLine("filesDir=${context.filesDir.absolutePath}")
        appendLine("extFiles=${context.getExternalFilesDir(null)?.absolutePath}")
        appendLine("cacheDir=${context.cacheDir.absolutePath}")
        appendLine(webViewDump(context))
        appendLine(featureDump(context))

        appendLine("--- virtual packages ---")
        appendLine(virtualPackageDump(context))

        appendLine("--- system properties ---")
        append(systemPropertyDump())
    }

    private fun displayDump(context: Context): String {
        return runCatching {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            manager.displays.joinToString("\n") { display ->
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                display.getRealMetrics(metrics)
                val mode = display.mode
                "display id=${display.displayId} name=${display.name} state=${display.state} " +
                    "rotation=${display.rotation} refresh=${display.refreshRate} " +
                    "mode=${mode.physicalWidth}x${mode.physicalHeight}@${mode.refreshRate} " +
                    "real=${metrics.widthPixels}x${metrics.heightPixels} dpi=${metrics.densityDpi} " +
                    "flags=${display.flags} default=${display.displayId == Display.DEFAULT_DISPLAY}"
            }.ifBlank { "displays=none" }
        }.getOrElse { "displays failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun windowMetricsDump(context: Context): String {
        return runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val current = wm.currentWindowMetrics.bounds
                val maximum = wm.maximumWindowMetrics.bounds
                "window current=${current.width()}x${current.height()} max=${maximum.width()}x${maximum.height()}"
            } else {
                "window metrics unsupported sdk=${Build.VERSION.SDK_INT}"
            }
        }.getOrElse { "window metrics failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun webViewDump(context: Context): String {
        return runCatching {
            val current = if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage() else null
            val names = listOf(
                "com.google.android.webview",
                "com.android.webview",
                "com.android.chrome",
                "com.google.android.webview.dev",
            )
            val installed = names.mapNotNull { name ->
                packageVersion(context, name)?.let { "$name=$it" }
            }
            "webview current=${current?.packageName}:${current?.versionName} installed=${installed.joinToString()}"
        }.getOrElse { "webview failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun featureDump(context: Context): String {
        return runCatching {
            val wanted = listOf(
                PackageManager.FEATURE_AUTOMOTIVE,
                PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT,
                PackageManager.FEATURE_PICTURE_IN_PICTURE,
                PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS,
                PackageManager.FEATURE_SCREEN_LANDSCAPE,
                PackageManager.FEATURE_TOUCHSCREEN_MULTITOUCH,
                "android.software.activities_on_secondary_displays",
                "android.software.window_magnification",
            )
            wanted.joinToString(" ") { feature ->
                "$feature=${context.packageManager.hasSystemFeature(feature)}"
            }
        }.getOrElse { "features failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun virtualPackageDump(context: Context): String {
        return runCatching {
            val raw = context.getSharedPreferences("virtual_packages", Context.MODE_PRIVATE)
                .getString("records", "[]")
                .orEmpty()
            val array = org.json.JSONArray(raw)
            if (array.length() == 0) return@runCatching "none"
            buildString {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val packageName = item.optString("packageName")
                    val paths = item.optJSONArray("apkPaths")
                    val pathText = if (paths == null) {
                        item.optString("apkPath")
                    } else {
                        buildList {
                            for (pathIndex in 0 until paths.length()) add(paths.optString(pathIndex))
                        }.joinToString(",")
                    }
                    val installed = packageVersion(context, packageName) ?: "not-on-system"
                    appendLine(
                        "pkg=$packageName label=${item.optString("label")} version=${item.optString("versionName")} " +
                            "system=$installed installedAt=${item.optLong("installedAt")} paths=$pathText",
                    )
                }
            }.trimEnd()
        }.getOrElse { "virtual packages failed: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun packageVersion(context: Context, packageName: String): String? {
        return runCatching {
            val info: PackageInfo = context.packageManager.getPackageInfo(packageName, 0)
            "${info.versionName}/${info.longVersionCode}"
        }.getOrNull()
    }

    private fun systemPropertyDump(): String {
        val known = listOf(
            "ro.build.display.id",
            "ro.build.id",
            "ro.build.version.incremental",
            "ro.build.version.release",
            "ro.build.version.sdk",
            "ro.build.version.security_patch",
            "ro.build.version.base_os",
            "ro.build.description",
            "ro.build.date",
            "ro.build.date.utc",
            "ro.build.type",
            "ro.build.user",
            "ro.build.host",
            "ro.build.tags",
            "ro.build.flavor",
            "ro.build.characteristics",
            "ro.build.product",
            "ro.product.model",
            "ro.product.brand",
            "ro.product.name",
            "ro.product.device",
            "ro.product.manufacturer",
            "ro.product.board",
            "ro.product.locale",
            "ro.hardware",
            "ro.bootloader",
            "ro.boot.hardware",
            "ro.boot.hardware.sku",
            "ro.board.platform",
            "ro.vendor.build.fingerprint",
            "ro.vendor.build.version.incremental",
            "ro.vendor.build.date",
            "ro.odm.build.fingerprint",
            "ro.system.build.fingerprint",
            "ro.system.build.version.incremental",
            "ro.product.vendor.model",
            "ro.product.vendor.brand",
            "ro.product.vendor.device",
            "ro.product.vendor.manufacturer",
            "gsm.version.baseband",
            "persist.sys.locale",
            "ro.byd.version",
            "ro.build.version.byd",
        )
        val values = linkedMapOf<String, String>()
        known.forEach { key -> values[key] = systemProperty(key) }
        readGetprop().forEach { (key, value) ->
            if (isUsefulProperty(key) && value.isNotBlank()) {
                values[key] = value
            }
        }
        return values.entries.joinToString("\n") { "${it.key}=${it.value}" } + "\n"
    }

    private fun isUsefulProperty(key: String): Boolean {
        val lower = key.lowercase(Locale.US)
        if (listOf("serial", "imei", "meid", "macaddr", "android_id", "bt_addr", "bluetooth_address").any { lower.contains(it) }) {
            return false
        }
        if (lower.startsWith("init.svc") || lower.startsWith("dev.mnt") || lower.startsWith("cache_key")) {
            return false
        }
        return listOf(
            "byd", "vehicle", "dilink", "ivi", "car.", "firmware", "software",
            "version", "build.", "display.id", "fingerprint", "incremental",
            "vendor.build", "odm.build", "system.build", "board.platform",
            "boot.hardware", "product.vendor", "product.odm",
        ).any { lower.contains(it) }
    }

    private fun readGetprop(): Map<String, String> {
        return runCatching {
            val process = Runtime.getRuntime().exec(arrayOf("getprop"))
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            val result = linkedMapOf<String, String>()
            text.lineSequence().forEach { line ->
                val match = Regex("""^\[(.+?)]:\s*\[(.*)]$""").matchEntire(line.trim()) ?: return@forEach
                result[match.groupValues[1]] = match.groupValues[2]
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun systemProperty(key: String): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            clazz.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as String
        }.getOrDefault("")
    }

    private fun readFirstLine(path: String): String {
        return runCatching {
            File(path).bufferedReader().use { it.readLine().orEmpty() }.take(400)
        }.getOrElse { "unreadable:${it.javaClass.simpleName}" }
    }

    private fun runtimeState(): String = buildString {
        val pm = runCatching { BPackageManager.get() }.getOrNull()
        val available = runCatching { pm?.isServiceAvailable }.getOrNull()
        val reason = runCatching { pm?.unavailableReason() }.getOrNull()
        append("pmAvailable=$available pmReason=$reason")
        val pkgs = runCatching { pm?.getInstalledPackages(0, 0).orEmpty().map { it.packageName } }.getOrNull()
        append(" installed=${pkgs?.joinToString() ?: "n/a"}")
        append(" blackProcess=${runCatching { BlackBoxCore.get().isBlackProcess }.getOrNull()}")
        append(" mainProcess=${runCatching { BlackBoxCore.get().isMainProcess }.getOrNull()}")
        append(" serverProcess=${runCatching { BlackBoxCore.get().isServerProcess }.getOrNull()}")
    }

    private fun processDump(context: Context): String {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.runningAppProcesses
                ?.filter { it.processName.startsWith(context.packageName) }
                ?.joinToString("\n") { "pid=${it.pid} name=${it.processName} importance=${it.importance}" }
                ?: "unavailable"
        }.getOrElse { "process dump failed: ${it.message}" }
    }

    private fun memoryDump(context: Context): String {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            "avail=${info.availMem} total=${info.totalMem} low=${info.lowMemory} threshold=${info.threshold} " +
                "runtimeFree=${Runtime.getRuntime().freeMemory()} runtimeTotal=${Runtime.getRuntime().totalMemory()}"
        }.getOrElse { "memory dump failed: ${it.message}" }
    }

    private fun selinuxState(): String {
        return runCatching {
            val clazz = Class.forName("android.os.SELinux")
            val enforced = clazz.getMethod("isSELinuxEnforced").invoke(null)
            val enabled = clazz.getMethod("isSELinuxEnabled").invoke(null)
            "enabled=$enabled enforced=$enforced"
        }.getOrElse { "unknown:${it.javaClass.simpleName}" }
    }

    private fun processName(context: Context): String {
        return runCatching {
            val pid = android.os.Process.myPid()
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }.getOrNull() ?: context.packageName
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}
