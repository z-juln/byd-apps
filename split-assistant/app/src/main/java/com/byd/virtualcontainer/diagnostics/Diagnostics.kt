package com.byd.virtualcontainer.diagnostics

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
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
        ZipOutputStream(BufferedOutputStream(FileOutputStream(localZip))).use { zip ->
            sourceDir.listFiles()
                ?.filter { it.isFile && it.name != zipName && !it.name.endsWith(".zip") }
                ?.forEach { file ->
                    zip.putNextEntry(ZipEntry(file.name))
                    FileInputStream(file).use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            collectRedirectedCrashes(context).forEach { file ->
                zip.putNextEntry(ZipEntry("guest-crash/${file.name}"))
                FileInputStream(file).use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
            // 设备信息快照
            zip.putNextEntry(ZipEntry("device-info.txt"))
            zip.write(deviceInfo(context).toByteArray(Charsets.UTF_8))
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

    private fun collectRedirectedCrashes(context: Context): List<File> {
        val roots = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir,
            File(context.getExternalFilesDir(null), "blackbox"),
        )
        val found = mutableListOf<File>()
        roots.forEach { root ->
            if (root.exists()) {
                root.walkTopDown().maxDepth(12).forEach { file ->
                    if (file.isFile && (file.name.startsWith("crash-") || file.name == "last_crash.txt")) {
                        found += file
                    }
                }
            }
        }
        return found.distinctBy { it.absolutePath }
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
        appendLine("package=${context.packageName}")
        appendLine(
            "version=${
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull()
            } code=${
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                }.getOrNull()
            }",
        )
        appendLine("sdk=${Build.VERSION.SDK_INT}")
        appendLine("release=${Build.VERSION.RELEASE}")
        appendLine("incremental=${Build.VERSION.INCREMENTAL}")
        appendLine("securityPatch=${Build.VERSION.SECURITY_PATCH}")
        appendLine("brand=${Build.BRAND}")
        appendLine("manufacturer=${Build.MANUFACTURER}")
        appendLine("model=${Build.MODEL}")
        appendLine("device=${Build.DEVICE}")
        appendLine("product=${Build.PRODUCT}")
        appendLine("board=${Build.BOARD}")
        appendLine("hardware=${Build.HARDWARE}")
        appendLine("fingerprint=${Build.FINGERPRINT}")
        appendLine("process=${processName(context)} pid=${Process.myPid()} uid=${Process.myUid()}")
        appendLine("abi=${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("abi32=${Build.SUPPORTED_32_BIT_ABIS.joinToString()}")
        appendLine("abi64=${Build.SUPPORTED_64_BIT_ABIS.joinToString()}")
        appendLine("display=${dm.widthPixels}x${dm.heightPixels} density=${dm.density} dpi=${dm.densityDpi}")
        appendLine("screenDp=${cfg.screenWidthDp}x${cfg.screenHeightDp} smallest=${cfg.smallestScreenWidthDp} orient=${cfg.orientation}")
        appendLine("overlay=${Settings.canDrawOverlays(context)}")
        appendLine("selinux=${selinuxState()}")
        appendLine("filesDir=${context.filesDir.absolutePath}")
        appendLine("extFiles=${context.getExternalFilesDir(null)?.absolutePath}")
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
