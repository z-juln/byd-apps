package com.byd.virtualcontainer.diagnostics

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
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
    private const val PREFS = "split_assistant_diagnostics"
    private const val DIR_NAME = "diagnostics"
    private const val BREADCRUMB_FILE = "breadcrumb.log"
    private const val LAST_CRASH_META = "last_crash.txt"
    private const val MAX_BREADCRUMB_BYTES = 512 * 1024

    @Volatile
    private var appContext: Context? = null

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "split-diag-io").apply { isDaemon = true }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        appContext = context.applicationContext
        installCrashHandlers(context.applicationContext)
        breadcrumb(
            "boot",
            "process=${processName(context)} sdk=${Build.VERSION.SDK_INT} " +
                "model=${Build.MODEL} brand=${Build.BRAND}",
        )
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
        io.execute {
            runCatching {
                val file = File(dir(ctx), BREADCRUMB_FILE)
                if (file.length() > MAX_BREADCRUMB_BYTES) {
                    val truncated = File(dir(ctx), "breadcrumb.prev.log")
                    file.renameTo(truncated)
                }
                FileOutputStream(file, true).use { it.write(line.toByteArray(Charsets.UTF_8)) }
            }.onFailure {
                Log.w(TAG, "breadcrumb write failed", it)
            }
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
                ?.filter { it.isFile && it.name != zipName }
                ?.forEach { file ->
                    zip.putNextEntry(ZipEntry(file.name))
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
        appendLine("package=${context.packageName}")
        appendLine(
            "version=${
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull()
            }",
        )
        appendLine("sdk=${Build.VERSION.SDK_INT}")
        appendLine("release=${Build.VERSION.RELEASE}")
        appendLine("brand=${Build.BRAND}")
        appendLine("manufacturer=${Build.MANUFACTURER}")
        appendLine("model=${Build.MODEL}")
        appendLine("device=${Build.DEVICE}")
        appendLine("product=${Build.PRODUCT}")
        appendLine("process=${processName(context)}")
        appendLine("abi=${Build.SUPPORTED_ABIS.joinToString()}")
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
