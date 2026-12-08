package com.byd.splitpatcher

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

data class PatchOptions(
    val addBydSplitMeta: Boolean = true,
    val setAppResizeable: Boolean = true,
    val forceActivityResizeable: Boolean = true,
    val setImmersive: Boolean = false,
    val setDefaultLayout: Boolean = false,
    val defaultWidth: String = "",
    val defaultHeight: String = "",
    val setSupportsPip: Boolean = false,
    val setForceLandscape: Boolean = false,
)

data class ManifestPatchResult(
    val patchedBytes: ByteArray,
    val summaryLines: List<String>,
)

object ManifestPatcher {

    private const val ATTR_ID_NAME = 0x01010003
    private const val ATTR_ID_SCREEN_ORIENTATION = 0x0101001e
    private const val ATTR_ID_VALUE = 0x01010024
    private const val ATTR_ID_IMMERSIVE = 0x010102c0
    private const val ATTR_ID_DEFAULT_HEIGHT = 0x010104f3
    private const val ATTR_ID_DEFAULT_WIDTH = 0x010104f4
    private const val ATTR_ID_RESIZEABLE_ACTIVITY = 0x010104f6
    private const val ATTR_ID_SUPPORTS_PIP = 0x010104f7

    // ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE = 6
    private const val ORIENTATION_SENSOR_LANDSCAPE = 6

    private const val BYD_SPLIT_META_NAME = "BYD_SUPPORT_SPLIT_ACTIVITY"

    fun patch(manifestBytes: ByteArray, options: PatchOptions): ManifestPatchResult {
        val manifest = AndroidManifestBlock()
        manifest.readBytes(ByteArrayInputStream(manifestBytes))

        val appElement = manifest.applicationElement
            ?: throw IllegalStateException("AndroidManifest.xml 中未找到 <application> 节点")

        val summary = mutableListOf<String>()

        if (options.addBydSplitMeta) {
            val existingMeta = findMetaData(appElement, BYD_SPLIT_META_NAME)
            if (existingMeta != null) {
                val valAttr = existingMeta.getOrCreateAndroidAttribute("value", ATTR_ID_VALUE)
                valAttr.setValueAsBoolean(true)
                summary.add("已更新 <meta-data> $BYD_SPLIT_META_NAME = true")
            } else {
                val meta = appElement.newElement("meta-data")
                val nameAttr = meta.getOrCreateAndroidAttribute("name", ATTR_ID_NAME)
                nameAttr.setValueAsString(BYD_SPLIT_META_NAME)
                val valAttr = meta.getOrCreateAndroidAttribute("value", ATTR_ID_VALUE)
                valAttr.setValueAsBoolean(true)
                summary.add("已注入 <meta-data> $BYD_SPLIT_META_NAME = true")
            }
        }

        if (options.setAppResizeable) {
            val attr = appElement.getOrCreateAndroidAttribute(
                "resizeableActivity",
                ATTR_ID_RESIZEABLE_ACTIVITY,
            )
            attr.setValueAsBoolean(true)
            summary.add("已设置 <application> android:resizeableActivity = true")
        }

        if (options.forceActivityResizeable) {
            var changedCount = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                val attr = act.searchAttributeByResourceId(ATTR_ID_RESIZEABLE_ACTIVITY)
                    ?: act.searchAttributeByName("resizeableActivity")
                if (attr != null) {
                    val isFalse = attr.valueType == ValueType.BOOLEAN && attr.data == 0
                    if (isFalse) {
                        attr.setValueAsBoolean(true)
                        changedCount++
                    }
                }
            }
            if (changedCount > 0) {
                summary.add("已将 $changedCount 个 <activity> 的 resizeableActivity=false 改为 true")
            } else {
                summary.add("未发现显式声明 resizeableActivity=false 的 <activity>")
            }
        }

        if (options.setDefaultLayout) {
            val wParsed = parseSizeSpec(options.defaultWidth)
            val hParsed = parseSizeSpec(options.defaultHeight)
            if (wParsed == null && hParsed == null) {
                throw IllegalArgumentException("自定义小窗宽高格式无效，请输入如 420dp、760dp 或 40%、80%")
            }

            var updatedActivities = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                val layoutEl = act.getElement("layout") ?: act.newElement("layout")
                if (wParsed != null) {
                    val wAttr = layoutEl.getOrCreateAndroidAttribute("defaultWidth", ATTR_ID_DEFAULT_WIDTH)
                    wAttr.setTypeAndData(wParsed.first, wParsed.second)
                }
                if (hParsed != null) {
                    val hAttr = layoutEl.getOrCreateAndroidAttribute("defaultHeight", ATTR_ID_DEFAULT_HEIGHT)
                    hAttr.setTypeAndData(hParsed.first, hParsed.second)
                }
                updatedActivities++
            }
            summary.add(
                "已为 $updatedActivities 个 <activity> 设置 <layout> 宽=${options.defaultWidth.ifBlank { "不变" }} 高=${options.defaultHeight.ifBlank { "不变" }}",
            )
        }

        if (options.setImmersive) {
            var count = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                act.getOrCreateAndroidAttribute("immersive", ATTR_ID_IMMERSIVE)
                    .setValueAsBoolean(true)
                count++
            }
            summary.add("已为 $count 个 <activity> 开启沉浸式全屏 (android:immersive=true)")
        }

        if (options.setSupportsPip) {
            var count = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                act.getOrCreateAndroidAttribute("supportsPictureInPicture", ATTR_ID_SUPPORTS_PIP)
                    .setValueAsBoolean(true)
                count++
            }
            summary.add("已为 $count 个 <activity> 开启画中画支持 (supportsPictureInPicture=true)")
        }

        if (options.setForceLandscape) {
            var count = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                act.getOrCreateAndroidAttribute("screenOrientation", ATTR_ID_SCREEN_ORIENTATION)
                    .setTypeAndData(ValueType.DEC, ORIENTATION_SENSOR_LANDSCAPE)
                count++
            }
            summary.add("已为 $count 个 <activity> 强制横屏 (screenOrientation=sensorLandscape)")
        }

        manifest.refresh()
        return ManifestPatchResult(
            patchedBytes = manifest.bytes,
            summaryLines = summary,
        )
    }

    fun patchAdvanced(manifestBytes: ByteArray, spec: AdvancedPatchSpec): ManifestPatchResult {
        val manifest = AndroidManifestBlock()
        manifest.readBytes(ByteArrayInputStream(manifestBytes))

        val appElement = manifest.applicationElement
            ?: throw IllegalStateException("AndroidManifest.xml 中未找到 <application> 节点")

        val summary = mutableListOf<String>()

        spec.metaDataItems.forEach { item ->
            val existingMeta = findMetaData(appElement, item.name)
            val meta = existingMeta ?: appElement.newElement("meta-data").also {
                it.getOrCreateAndroidAttribute("name", ATTR_ID_NAME).setValueAsString(item.name)
            }
            val valAttr = meta.getOrCreateAndroidAttribute("value", ATTR_ID_VALUE)
            when (item.value.trim().lowercase()) {
                "true" -> valAttr.setValueAsBoolean(true)
                "false" -> valAttr.setValueAsBoolean(false)
                else -> {
                    val intVal = item.value.trim().toIntOrNull()
                    if (intVal != null) {
                        valAttr.setTypeAndData(ValueType.DEC, intVal)
                    } else {
                        valAttr.setValueAsString(item.value)
                    }
                }
            }
            summary.add("已设置 <meta-data> ${item.name} = ${item.value}")
        }

        spec.appResizeableActivity?.let { resizable ->
            val attr = appElement.getOrCreateAndroidAttribute(
                "resizeableActivity",
                ATTR_ID_RESIZEABLE_ACTIVITY,
            )
            attr.setValueAsBoolean(resizable)
            summary.add("已设置 <application> android:resizeableActivity = $resizable")
        }

        spec.activityResizeableActivity?.let { resizable ->
            var count = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                val attr = act.getOrCreateAndroidAttribute(
                    "resizeableActivity",
                    ATTR_ID_RESIZEABLE_ACTIVITY,
                )
                attr.setValueAsBoolean(resizable)
                count++
            }
            summary.add("已设置 $count 个 <activity> android:resizeableActivity = $resizable")
        }

        if (!spec.defaultWidth.isNullOrBlank() || !spec.defaultHeight.isNullOrBlank()) {
            val wParsed = spec.defaultWidth?.let { parseSizeSpec(it) }
            val hParsed = spec.defaultHeight?.let { parseSizeSpec(it) }
            var updatedActivities = 0
            val activities = appElement.getElements("activity")
            while (activities.hasNext()) {
                val act = activities.next()
                val layoutEl = act.getElement("layout") ?: act.newElement("layout")
                if (wParsed != null) {
                    layoutEl.getOrCreateAndroidAttribute("defaultWidth", ATTR_ID_DEFAULT_WIDTH)
                        .setTypeAndData(wParsed.first, wParsed.second)
                }
                if (hParsed != null) {
                    layoutEl.getOrCreateAndroidAttribute("defaultHeight", ATTR_ID_DEFAULT_HEIGHT)
                        .setTypeAndData(hParsed.first, hParsed.second)
                }
                updatedActivities++
            }
            summary.add(
                "已为 $updatedActivities 个 <activity> 设置 <layout> 宽=${spec.defaultWidth ?: "不变"} 高=${spec.defaultHeight ?: "不变"}",
            )
        }

        manifest.refresh()
        return ManifestPatchResult(
            patchedBytes = manifest.bytes,
            summaryLines = summary,
        )
    }

    /**
     * Parses a user-supplied size string into Android binary XML (ValueType, complexData):
     * - "420dp" / "420" -> ValueType.DIMENSION (COMPLEX_UNIT_DIP)
     * - "40%" / "40.5%" -> ValueType.FRACTION (COMPLEX_UNIT_FRACTION)
     */
    internal fun parseSizeSpec(raw: String): Pair<ValueType, Int>? {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return null

        if (text.endsWith("%")) {
            val num = text.removeSuffix("%").trim().toDoubleOrNull()
                ?: throw IllegalArgumentException("百分比格式错误：$raw")
            require(num in 1.0..100.0) { "百分比需在 1% ~ 100% 之间：$raw" }
            val fraction = num / 100.0
            // COMPLEX_RADIX_0p23 = 3, COMPLEX_UNIT_FRACTION = 0
            val mantissa = (fraction * (1 shl 23)).roundToInt().coerceIn(0, 0x7fffff)
            val data = (mantissa shl 8) or (3 shl 4) or 0
            return ValueType.FRACTION to data
        }

        val numStr = when {
            text.endsWith("dp") -> text.removeSuffix("dp").trim()
            text.endsWith("dip") -> text.removeSuffix("dip").trim()
            else -> text
        }
        val dpVal = numStr.toDoubleOrNull()
            ?: throw IllegalArgumentException("宽高格式错误：$raw（支持如 420dp 或 40%）")
        require(dpVal in 50.0..4000.0) { "dp 数值需在 50 ~ 4000 之间：$raw" }

        // COMPLEX_RADIX_23p0 = 0, COMPLEX_UNIT_DIP = 1
        val mantissa = dpVal.roundToInt()
        val data = (mantissa shl 8) or (0 shl 4) or 1
        return ValueType.DIMENSION to data
    }

    private fun findMetaData(appElement: ResXmlElement, targetName: String): ResXmlElement? {
        val it = appElement.getElements("meta-data")
        while (it.hasNext()) {
            val el = it.next()
            val nameAttr = el.searchAttributeByResourceId(ATTR_ID_NAME)
                ?: el.searchAttributeByName("name")
            if (nameAttr != null && nameAttr.valueAsString == targetName) {
                return el
            }
        }
        return null
    }
}
