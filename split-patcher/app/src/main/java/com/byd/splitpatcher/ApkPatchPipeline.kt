package com.byd.splitpatcher

import android.content.Context
import java.io.File

data class PatchedOutput(
    val packageName: String?,
    val displayName: String,
    val signedApks: List<File>,
)

class ApkPatchPipeline(private val context: Context) {

    private val signer = LocalSigner(context)

    fun patchApks(
        sourceApks: List<File>,
        packageName: String?,
        displayName: String,
        options: PatchOptions,
        onLog: (String) -> Unit,
    ): PatchedOutput = patchApksInternal(
        sourceApks = sourceApks,
        packageName = packageName,
        displayName = displayName,
        manifestTransform = { raw -> ManifestPatcher.patch(raw, options) },
        onLog = onLog,
    )

    fun patchApksAdvanced(
        sourceApks: List<File>,
        packageName: String?,
        displayName: String,
        spec: AdvancedPatchSpec,
        onLog: (String) -> Unit,
    ): PatchedOutput = patchApksInternal(
        sourceApks = sourceApks,
        packageName = packageName,
        displayName = displayName,
        manifestTransform = { raw -> ManifestPatcher.patchAdvanced(raw, spec) },
        onLog = onLog,
    )

    private fun patchApksInternal(
        sourceApks: List<File>,
        packageName: String?,
        displayName: String,
        manifestTransform: (ByteArray) -> ManifestPatchResult,
        onLog: (String) -> Unit,
    ): PatchedOutput {
        require(sourceApks.isNotEmpty()) { "未找到可处理的 APK 文件" }

        val workDir = File(context.cacheDir, "patch_work_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        val outDir = File(context.getExternalFilesDir("patched") ?: context.filesDir, "out_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        val signedFiles = mutableListOf<File>()
        try {
            sourceApks.forEachIndexed { index, srcFile ->
                val isBase = index == 0
                val tag = if (isBase) "base" else "split_$index"
                onLog("[$tag] 读取 ${srcFile.name} (${formatSize(srcFile.length())})")

                val patchedManifestBytes = if (isBase) {
                    val rawManifest = ApkRepacker.readEntryBytes(srcFile, "AndroidManifest.xml")
                        ?: throw IllegalStateException("APK 中缺少 AndroidManifest.xml")
                    onLog("[$tag] 解析并修改 AndroidManifest.xml…")
                    val patchResult = manifestTransform(rawManifest)
                    patchResult.summaryLines.forEach { onLog("  • $it") }
                    patchResult.patchedBytes
                } else {
                    null
                }

                val alignedFile = File(workDir, "${tag}_aligned.apk")
                onLog("[$tag] 重新打包并按 Android 14 规范对齐…")
                ApkRepacker.repackAndAlign(srcFile, alignedFile, patchedManifestBytes)

                val safeName = (packageName ?: displayName).replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val signedName = if (isBase) "${safeName}_split_signed.apk" else "${safeName}_${tag}_signed.apk"
                val signedFile = File(outDir, signedName)

                onLog("[$tag] 执行本地 V1/V2/V3 重签名…")
                signer.signApk(alignedFile, signedFile)
                signedFiles.add(signedFile)
                onLog("[$tag] 完成：${signedFile.name}")
            }
        } finally {
            workDir.deleteRecursively()
        }

        return PatchedOutput(
            packageName = packageName,
            displayName = displayName,
            signedApks = signedFiles,
        )
    }

    private fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format("%.1f MB", mb)
    }
}
