package com.byd.virtualcontainer.runtime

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

    const val BUILTIN_CHANGELOG = """v0.0.4
- 启动时跳过已禁用的入口组件，避免选到不可用的启动页
- 子应用查询任务根时返回容器内的任务信息
- 同进程内容提供者尚未发布时，在当前进程创建
- 次要进程只安装所属进程的内容提供者，避免启动后崩溃
- 跨进程访问内容提供者时使用宿主身份
- 隐藏接口解锁文件改为复用，减少后续进程启动时的写入
- 消息钩子异常不再直接结束进程

v0.0.3
- 启动时跳过已安装应用的重装，避免正在运行的子应用被结束
- 再次从桌面进入时关闭重复的主界面
- 打开子应用时同时创建对应分屏，缩短页面出现前的等待
- 子应用退到后台时保留分屏容器
- 按下拖拽手柄时，落位预览对应当前分屏宽度
- 在容器内设置默认浏览器，其他子应用打开网页时使用该浏览器
- 左右侧手柄按屏幕中线对齐
- 添加应用面板的边缘手柄可以拖拽调整分屏宽度
- 落位预览按整屏显示，顶部拖拽左右换位时目标预览保持完整

v0.0.2
- 收敛分屏工作区状态机，减少多路径互相覆盖
- 落位预览改为系统悬浮层，覆盖全部分屏区域
- 启动防连点，避免双开过程中重复启动
- 精简分屏修复逻辑，修复重复挂载和无效窗口

v0.0.1
- 支持 1/1、1/2、1/3、2/3 四种分屏比例，同屏最多同时运行两个子应用
- 非全屏状态下另一侧自动展示纯色宫格应用选择面板（自动过滤已打开应用，末格为添加应用按钮）
- 支持中间/左右边缘动态拖拽尺寸手柄（已排除 Android 系统边缘返回手势冲突）及实时纯色目标区域预览
- 支持非全屏顶部拖拽位置手柄，自由切换子应用左右位置
- 按应用独立记忆上次的左右位置与分屏比例（首次默认左侧 1/3）
- 分屏宽度变化时自动按子应用布局规则切换手机/宽屏界面"""

    fun check(currentVersion: String): UpdateCheckResult {
        val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SplitAssistant/$currentVersion")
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
                if (!isSplitAssistantRelease(tag, name)) continue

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

    fun fetchChangelog(): String {
        val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SplitAssistant")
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
                if (!isSplitAssistantRelease(tag, name)) continue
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

    private fun isSplitAssistantRelease(tag: String, name: String): Boolean {
        return tag.contains("split-assistant", ignoreCase = true) ||
            name.contains("split-assistant", ignoreCase = true) ||
            name.contains("分屏助手")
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
