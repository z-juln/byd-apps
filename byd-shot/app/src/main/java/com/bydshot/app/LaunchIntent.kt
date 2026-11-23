package com.bydshot.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

object LaunchIntent {
    /**
     * 小迪语音打开时携带的参数还没确认。看到启动 JSON 后再在这里判断。
     * 判断成立后，打开应用应直接全屏截图并保存。
     */
    @Suppress("UNUSED_PARAMETER")
    fun openedByXiaodi(intent: Intent): Boolean = false

    fun describe(intent: Intent, referrer: Uri?): String {
        val data = intent.data
        val json = JSONObject()
        json.put("action", intent.action ?: JSONObject.NULL)
        json.put("data", intent.dataString ?: JSONObject.NULL)
        json.put("scheme", data?.scheme ?: JSONObject.NULL)
        json.put("host", data?.host ?: JSONObject.NULL)
        json.put("path", data?.path ?: JSONObject.NULL)
        json.put("query", queryOf(data))
        json.put("type", intent.type ?: JSONObject.NULL)
        json.put("categories", JSONArray().apply {
            intent.categories?.forEach { put(it) }
        })
        json.put("extras", bundleOf(intent.extras))
        json.put("flags", "0x${intent.flags.toString(16)}")
        json.put("component", intent.component?.flattenToShortString() ?: JSONObject.NULL)
        json.put("package", intent.`package` ?: JSONObject.NULL)
        json.put("referrer", referrer?.toString() ?: JSONObject.NULL)
        return json.toString(2)
    }

    private fun queryOf(data: Uri?): JSONObject {
        val query = JSONObject()
        data?.queryParameterNames?.forEach { name ->
            val values = data.getQueryParameters(name)
            query.put(name, if (values.size <= 1) values.firstOrNull() ?: JSONObject.NULL else JSONArray(values))
        }
        return query
    }

    private fun bundleOf(bundle: Bundle?): JSONObject {
        val json = JSONObject()
        if (bundle == null) return json
        for (key in bundle.keySet()) {
            val value = try {
                @Suppress("DEPRECATION")
                bundle.get(key)
            } catch (_: Exception) {
                null
            }
            json.put(key, jsonValue(value))
        }
        return json
    }

    private fun jsonValue(value: Any?): Any {
        return when (value) {
            null -> JSONObject.NULL
            is Bundle -> bundleOf(value)
            is String, is Boolean, is Int, is Long, is Double -> value
            is Float -> value.toDouble()
            is Array<*> -> JSONArray().apply { value.forEach { put(jsonValue(it)) } }
            is IntArray -> JSONArray().apply { value.forEach { put(it) } }
            is LongArray -> JSONArray().apply { value.forEach { put(it) } }
            is BooleanArray -> JSONArray().apply { value.forEach { put(it) } }
            is FloatArray -> JSONArray().apply { value.forEach { put(it.toDouble()) } }
            is DoubleArray -> JSONArray().apply { value.forEach { put(it) } }
            else -> value.toString()
        }
    }
}
