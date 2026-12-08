package com.byd.splitpatcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class BackupRecord(
    val packageName: String,
    val displayName: String,
    val versionName: String,
    val backupDir: File,
    val backupApks: List<File>,
    val originalPaths: List<String>,
    val createdAt: Long,
)

class OriginalBackupStore(private val context: Context) {

    private val rootDir: File
        get() = File(context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups"), "").apply {
            mkdirs()
        }

    private fun dirForPackage(packageName: String): File {
        val safe = packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(rootDir, safe)
    }

    fun getBackup(packageName: String?): BackupRecord? {
        if (packageName.isNullOrBlank()) return null
        val dir = dirForPackage(packageName)
        val metaFile = File(dir, "meta.json")
        if (!metaFile.exists()) return null

        return runCatching {
            val json = JSONObject(metaFile.readText(Charsets.UTF_8))
            val filesArr = json.getJSONArray("backupFiles")
            val files = mutableListOf<File>()
            for (i in 0 until filesArr.length()) {
                val f = File(dir, filesArr.getString(i))
                if (!f.exists()) return null
                files.add(f)
            }
            if (files.isEmpty()) return null

            val origArr = json.optJSONArray("originalPaths")
            val origPaths = mutableListOf<String>()
            if (origArr != null) {
                for (i in 0 until origArr.length()) {
                    origPaths.add(origArr.getString(i))
                }
            }

            BackupRecord(
                packageName = json.getString("packageName"),
                displayName = json.optString("displayName", packageName),
                versionName = json.optString("versionName", ""),
                backupDir = dir,
                backupApks = files,
                originalPaths = origPaths,
                createdAt = json.optLong("createdAt", 0L),
            )
        }.getOrNull()
    }

    /**
     * Back up original APKs if not already backed up. Never overwrites an existing backup
     * so secondary patches always start from the untouched original APK.
     */
    fun ensureBackup(
        packageName: String,
        displayName: String,
        versionName: String,
        sourceApks: List<File>,
        onLog: (String) -> Unit,
    ): BackupRecord {
        getBackup(packageName)?.let { existing ->
            onLog("检测到已有原版备份（共 ${existing.backupApks.size} 个 APK），将基于原版进行修改，避免二次叠加。")
            return existing
        }

        val dir = dirForPackage(packageName).apply { mkdirs() }
        val copiedNames = mutableListOf<String>()
        val copiedFiles = mutableListOf<File>()
        val origPaths = mutableListOf<String>()

        onLog("首次修改该应用，正在备份原版 APK 到本地…")
        sourceApks.forEachIndexed { idx, src ->
            val targetName = if (idx == 0) "orig_base.apk" else "orig_split_$idx.apk"
            val dest = File(dir, targetName)
            FileInputStream(src).use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            copiedNames.add(targetName)
            copiedFiles.add(dest)
            origPaths.add(src.absolutePath)
        }

        val now = System.currentTimeMillis()
        val meta = JSONObject().apply {
            put("packageName", packageName)
            put("displayName", displayName)
            put("versionName", versionName)
            put("createdAt", now)
            put("backupFiles", JSONArray(copiedNames))
            put("originalPaths", JSONArray(origPaths))
        }
        File(dir, "meta.json").writeText(meta.toString(2), Charsets.UTF_8)
        onLog("原版备份完成：${dir.absolutePath}")

        return BackupRecord(
            packageName = packageName,
            displayName = displayName,
            versionName = versionName,
            backupDir = dir,
            backupApks = copiedFiles,
            originalPaths = origPaths,
            createdAt = now,
        )
    }
}
