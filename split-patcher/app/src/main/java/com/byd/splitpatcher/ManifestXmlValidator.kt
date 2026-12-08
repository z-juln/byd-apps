package com.byd.splitpatcher

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.StringReader

data class MetaDataPatchItem(
    val name: String,
    val value: String,
)

data class AdvancedPatchSpec(
    val appResizeableActivity: Boolean? = null,
    val metaDataItems: List<MetaDataPatchItem> = emptyList(),
    val activityResizeableActivity: Boolean? = null,
    val defaultWidth: String? = null,
    val defaultHeight: String? = null,
)

data class XmlValidationResult(
    val isValid: Boolean,
    val spec: AdvancedPatchSpec? = null,
    val errorMessage: String? = null,
    val errorLine: Int = -1,
    val errorStartOffset: Int = -1,
    val errorEndOffset: Int = -1,
)

object ManifestXmlValidator {

    val DEFAULT_TEMPLATE: String = """
        <manifest-patch>
            <!-- 应用级配置 -->
            <application android:resizeableActivity="true">
                <!-- 比亚迪 DiLink 7.0 原生分屏元数据 -->
                <meta-data
                    android:name="BYD_SUPPORT_SPLIT_ACTIVITY"
                    android:value="true" />
            </application>

            <!-- 页面级配置 -->
            <activity android:resizeableActivity="true">
                <!-- 可选：取消注释以设置小窗默认宽高（支持 dp 或 %） -->
                <!-- <layout android:defaultWidth="420dp" android:defaultHeight="760dp" /> -->
            </activity>
        </manifest-patch>
    """.trimIndent()

    private val ALLOWED_TAGS = setOf("manifest-patch", "application", "meta-data", "activity", "layout")

    fun validate(xmlText: String): XmlValidationResult {
        if (xmlText.isBlank()) {
            return XmlValidationResult(
                isValid = false,
                errorMessage = "配置内容不能为空",
                errorLine = 1,
                errorStartOffset = 0,
                errorEndOffset = 0,
            )
        }

        val parser = Xml.newPullParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xmlText))

            var rootFound = false
            var appResizeable: Boolean? = null
            var actResizeable: Boolean? = null
            var defaultWidth: String? = null
            var defaultHeight: String? = null
            val metaList = mutableListOf<MetaDataPatchItem>()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    val tag = parser.name
                    val line = parser.lineNumber

                    if (!ALLOWED_TAGS.contains(tag)) {
                        return failAtLine(xmlText, line, "不支持的标签 <$tag>，仅支持：manifest-patch、application、meta-data、activity、layout")
                    }

                    when (tag) {
                        "manifest-patch" -> rootFound = true
                        "application" -> {
                            val raw = getAttr(parser, "android:resizeableActivity", "resizeableActivity")
                            if (raw != null) {
                                appResizeable = parseBoolStrict(raw)
                                    ?: return failAtLine(xmlText, line, "android:resizeableActivity 必须为 true 或 false（当前：$raw）")
                            }
                        }
                        "meta-data" -> {
                            val name = getAttr(parser, "android:name", "name")
                            val value = getAttr(parser, "android:value", "value")
                            if (name.isNullOrBlank()) {
                                return failAtLine(xmlText, line, "<meta-data> 缺少必填属性 android:name")
                            }
                            if (value == null) {
                                return failAtLine(xmlText, line, "<meta-data> 缺少必填属性 android:value")
                            }
                            metaList.add(MetaDataPatchItem(name = name, value = value))
                        }
                        "activity" -> {
                            val raw = getAttr(parser, "android:resizeableActivity", "resizeableActivity")
                            if (raw != null) {
                                actResizeable = parseBoolStrict(raw)
                                    ?: return failAtLine(xmlText, line, "<activity> 的 resizeableActivity 必须为 true 或 false（当前：$raw）")
                            }
                        }
                        "layout" -> {
                            val w = getAttr(parser, "android:defaultWidth", "defaultWidth")
                            val h = getAttr(parser, "android:defaultHeight", "defaultHeight")
                            if (w != null) {
                                runCatching { ManifestPatcher.parseSizeSpec(w) }.onFailure {
                                    return failAtLine(xmlText, line, "defaultWidth 无效：${it.message}")
                                }
                                defaultWidth = w
                            }
                            if (h != null) {
                                runCatching { ManifestPatcher.parseSizeSpec(h) }.onFailure {
                                    return failAtLine(xmlText, line, "defaultHeight 无效：${it.message}")
                                }
                                defaultHeight = h
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!rootFound) {
                return failAtLine(xmlText, 1, "缺少根节点 <manifest-patch>")
            }

            return XmlValidationResult(
                isValid = true,
                spec = AdvancedPatchSpec(
                    appResizeableActivity = appResizeable,
                    metaDataItems = metaList,
                    activityResizeableActivity = actResizeable,
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                ),
            )
        } catch (e: XmlPullParserException) {
            val line = if (e.lineNumber > 0) e.lineNumber else 1
            val cleanMsg = e.message?.substringBefore(" (position:")?.trim() ?: "XML 语法错误"
            return failAtLine(xmlText, line, "XML 语法错误：$cleanMsg")
        } catch (e: Exception) {
            return failAtLine(xmlText, 1, "解析失败：${e.message}")
        }
    }

    private fun getAttr(parser: XmlPullParser, primary: String, fallback: String): String? {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            if (name == primary || name == fallback) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun parseBoolStrict(raw: String): Boolean? = when (raw.trim().lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }

    private fun failAtLine(text: String, lineNumber: Int, message: String): XmlValidationResult {
        val lines = text.split('\n')
        val idx = (lineNumber - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        var start = 0
        for (i in 0 until idx) {
            start += lines[i].length + 1
        }
        val lineContent = lines.getOrElse(idx) { "" }
        val trimLead = lineContent.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) 0 else it }
        val errorStart = (start + trimLead).coerceAtMost(text.length)
        val errorEnd = (start + lineContent.length).coerceAtMost(text.length).coerceAtLeast(errorStart)

        return XmlValidationResult(
            isValid = false,
            errorMessage = "第 $lineNumber 行：$message",
            errorLine = lineNumber,
            errorStartOffset = errorStart,
            errorEndOffset = errorEnd,
        )
    }
}
