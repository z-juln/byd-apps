package com.byd.virtualcontainer.storage

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageInfo
import android.net.Uri
import com.byd.virtualcontainer.model.VirtualPackageRecord
import java.io.File

class ApkImportRepository(
    context: Context,
    private val store: VirtualPackageStore,
) {
    private val appContext = context.applicationContext
    private val contentResolver: ContentResolver = appContext.contentResolver
    private val packageManager = appContext.packageManager
    private val root = File(appContext.filesDir, "virtual-apks")

    fun importApks(uris: List<Uri>): Result<VirtualPackageRecord> {
        if (uris.isEmpty()) {
            return Result.failure(IllegalArgumentException("没有选择 APK 文件"))
        }

        return runCatching {
            val parsed = uris.map { uri ->
                val staged = File.createTempFile("import-", ".apk", appContext.cacheDir)
                contentResolver.openInputStream(uri)?.use { input ->
                    staged.outputStream().use(input::copyTo)
                } ?: error("无法读取文件：$uri")
                val packageInfo = packageManager.getPackageArchiveInfo(staged.absolutePath, 0)
                    ?: error("无法解析 APK：$uri")
                ParsedApk(staged, packageInfo)
            }

            val base = parsed.first()
            val packageName = base.packageInfo.packageName
            require(parsed.all { it.packageInfo.packageName == packageName }) {
                "所选 APK 不属于同一个应用"
            }
            require(packageName != appContext.packageName) {
                "不能把分屏助手自己导入容器"
            }

            val appDirectory = File(root, packageName).apply {
                deleteRecursively()
                mkdirs()
            }
            val copiedPaths = parsed.mapIndexed { index, apk ->
                val destination = File(appDirectory, if (index == 0) "base.apk" else "split-$index.apk")
                apk.stagedFile.copyTo(destination, overwrite = true)
                apk.stagedFile.delete()
                destination.absolutePath
            }

            val applicationInfo = base.packageInfo.applicationInfo
            applicationInfo?.sourceDir = copiedPaths.first()
            applicationInfo?.publicSourceDir = copiedPaths.first()
            val label = applicationInfo?.loadLabel(packageManager)?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: packageName
            val record = VirtualPackageRecord(
                packageName = packageName,
                label = label,
                versionName = base.packageInfo.versionName.orEmpty(),
                apkPaths = copiedPaths,
            )
            store.upsert(record)
            record
        }.onFailure {
            root.listFiles()?.filter { it.name.startsWith("tmp-") }?.forEach(File::deleteRecursively)
        }
    }

    fun remove(record: VirtualPackageRecord): Result<Unit> {
        return runCatching {
            File(root, record.packageName).deleteRecursively()
            store.remove(record.packageName)
        }
    }

    private data class ParsedApk(
        val stagedFile: File,
        val packageInfo: PackageInfo,
    )
}
