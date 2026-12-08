package com.byd.splitpatcher

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val latestVersion: String?,
    val releaseNotes: String?,
    val downloadUrl: String?,
    val message: String,
)

object UpdateChecker {

    const val REPO_URL = "https://github.com/z-juln/byd-apps"
    const val RELEASES_PAGE_URL = "https://github.com/z-juln/byd-apps/releases"
    private const val RELEASES_API_URL = "https://api.github.com/repos/z-juln/byd-apps/releases?per_page=20"

    fun check(currentVersion: String): UpdateCheckResult {
        val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SplitPatcher/$currentVersion")
        }

        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                return UpdateCheckResult(
                    hasUpdate = false,
                    latestVersion = null,
                    releaseNotes = null,
                    downloadUrl = RELEASES_PAGE_URL,
                    message = "检查更新失败（HTTP $code），可前往 Releases 页面手动查看。",
                )
            }

            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val releases = JSONArray(body)

            for (i in 0 until releases.length()) {
                val rel = releases.getJSONObject(i)
                if (rel.optBoolean("draft", false)) continue

                val tag = rel.optString("tag_name", "")
                val name = rel.optString("name", "")
                val isSplitPatcher = tag.contains("split-patcher", ignoreCase = true) ||
                    name.contains("split-patcher", ignoreCase = true) ||
                    name.contains("分屏适配助手")

                if (!isSplitPatcher) continue

                val remoteVer = extractVersion(tag).ifEmpty { extractVersion(name) }
                val htmlUrl = rel.optString("html_url", RELEASES_PAGE_URL)
                val notes = rel.optString("body", "").trim()

                var apkUrl: String? = null
                val assets = rel.optJSONArray("assets")
                if (assets != null) {
                    for (j in 0 until assets.length()) {
                        val asset = assets.getJSONObject(j)
                        val assetName = asset.optString("name", "")
                        if (assetName.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "").ifBlank { null }
                            break
                        }
                    }
                }

                val hasNewer = remoteVer.isNotEmpty() && compareVersions(remoteVer, currentVersion) > 0
                return if (hasNewer) {
                    UpdateCheckResult(
                        hasUpdate = true,
                        latestVersion = remoteVer,
                        releaseNotes = notes,
                        downloadUrl = apkUrl ?: htmlUrl,
                        message = "发现新版本 v$remoteVer（当前 v$currentVersion）",
                    )
                } else {
                    UpdateCheckResult(
                        hasUpdate = false,
                        latestVersion = remoteVer.ifEmpty { currentVersion },
                        releaseNotes = null,
                        downloadUrl = htmlUrl,
                        message = "当前已是最新版本（v$currentVersion）",
                    )
                }
            }

            UpdateCheckResult(
                hasUpdate = false,
                latestVersion = currentVersion,
                releaseNotes = null,
                downloadUrl = RELEASES_PAGE_URL,
                message = "当前已是最新版本（v$currentVersion，暂未找到更新的 Release）",
            )
        } catch (e: Exception) {
            UpdateCheckResult(
                hasUpdate = false,
                latestVersion = null,
                releaseNotes = null,
                downloadUrl = RELEASES_PAGE_URL,
                message = "检查更新失败：${e.message}",
            )
        } finally {
            conn.disconnect()
        }
    }

    const val BUILTIN_CHANGELOG = """v1.0.1
- 适配手机竖屏/窄屏（< 720dp）单栏双 Tab 交互布局，解决小屏挤压问题，同时保留车机横屏双栏体验
- 手机端点击应用或选择本地 APK 后自动切至「配置与安装」页，按系统返回键优先返回应用列表

v1.0.0
- 支持扫描已安装的第三方应用（自动识别单包与多包 Split APK）及从本地选择 APK
- 支持一键修改并安装：自动备份原版 APK、增量注入元数据、Android 14 规范对齐与本地重签名
- 支持二次修改自动基于原版备份、异常时一键「恢复原版」
- 支持比亚迪 DiLink 7.0 原生分屏（BYD_SUPPORT_SPLIT_ACTIVITY）、自由缩放、沉浸式全屏、自定义小窗默认宽高、画中画与强制横屏
- 新增高级编辑模式 (XML)，支持语法高亮、实时校验、红色波浪线报错与生成前校验
- 内置使用说明、风险提示、关于页面与检查更新功能"""

    fun fetchChangelog(): String {
        val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SplitPatcher")
        }
        return try {
            if (conn.responseCode !in 200..299) return BUILTIN_CHANGELOG
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val releases = JSONArray(body)
            val sb = StringBuilder()
            for (i in 0 until releases.length()) {
                val rel = releases.getJSONObject(i)
                if (rel.optBoolean("draft", false)) continue
                val tag = rel.optString("tag_name", "")
                val name = rel.optString("name", "")
                val isSplitPatcher = tag.contains("split-patcher", ignoreCase = true) ||
                    name.contains("split-patcher", ignoreCase = true) ||
                    name.contains("分屏适配助手")
                if (!isSplitPatcher) continue
                val date = rel.optString("published_at", "").take(10)
                val notes = rel.optString("body", "").trim()
                sb.append(name.ifBlank { tag })
                if (date.isNotBlank()) sb.append(" ($date)")
                sb.append("\n")
                sb.append(notes.ifBlank { "无详细说明" })
                sb.append("\n\n")
            }
            if (sb.isEmpty()) BUILTIN_CHANGELOG else sb.toString().trim()
        } catch (_: Exception) {
            BUILTIN_CHANGELOG
        } finally {
            conn.disconnect()
        }
    }

    private fun extractVersion(text: String): String {
        val m = Regex("(\\d+\\.\\d+(?:\\.\\d+)?)").find(text)
        return m?.groupValues?.get(1).orEmpty()
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
