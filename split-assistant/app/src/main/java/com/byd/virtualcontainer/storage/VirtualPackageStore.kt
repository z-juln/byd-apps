package com.byd.virtualcontainer.storage

import android.content.Context
import com.byd.virtualcontainer.model.VirtualPackageRecord
import org.json.JSONArray
import org.json.JSONObject

class VirtualPackageStore(context: Context) {
    private val hostPackageName = context.packageName
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun getAll(): List<VirtualPackageRecord> {
        val array = runCatching {
            JSONArray(preferences.getString(KEY_PACKAGES, "[]"))
        }.getOrDefault(JSONArray())

        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val packageName = item.optString("packageName")
                val paths = item.optJSONArray("apkPaths")?.let { pathsArray ->
                    buildList {
                        for (pathIndex in 0 until pathsArray.length()) {
                            pathsArray.optString(pathIndex).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                } ?: item.optString("apkPath").takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                if (packageName.isBlank() || paths.isEmpty() || packageName == hostPackageName) continue
                add(
                    VirtualPackageRecord(
                        packageName = packageName,
                        label = item.optString("label", packageName),
                        versionName = item.optString("versionName", ""),
                        apkPaths = paths,
                        installedAt = item.optLong("installedAt", 0L),
                    ),
                )
            }
        }
    }

    fun find(packageName: String): VirtualPackageRecord? {
        return getAll().firstOrNull { it.packageName == packageName }
    }

    fun upsert(record: VirtualPackageRecord) {
        val records = getAll().filterNot { it.packageName == record.packageName } + record
        save(records)
    }

    fun remove(packageName: String): VirtualPackageRecord? {
        val existing = find(packageName) ?: return null
        save(getAll().filterNot { it.packageName == packageName })
        return existing
    }

    private fun save(records: List<VirtualPackageRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            val paths = JSONArray()
            record.apkPaths.forEach(paths::put)
            array.put(
                JSONObject()
                    .put("packageName", record.packageName)
                    .put("label", record.label)
                    .put("versionName", record.versionName)
                    .put("apkPaths", paths)
                    .put("installedAt", record.installedAt),
            )
        }
        preferences.edit().putString(KEY_PACKAGES, array.toString()).apply()
    }

    companion object {
        private const val PREFERENCES = "virtual_packages"
        private const val KEY_PACKAGES = "records"
    }
}
