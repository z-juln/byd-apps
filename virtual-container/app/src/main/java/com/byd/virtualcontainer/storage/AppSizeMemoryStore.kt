package com.byd.virtualcontainer.storage

import android.content.Context
import com.byd.virtualcontainer.model.ContainerSizeProfile
import com.byd.virtualcontainer.model.SplitLayoutRatio

class AppSizeMemoryStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun getAppProfile(packageName: String): ContainerSizeProfile? {
        val raw = preferences.getString(keyForPackage(packageName), null) ?: return null
        return decodeProfile(raw)
    }

    fun saveAppProfile(packageName: String, profile: ContainerSizeProfile) {
        preferences.edit()
            .putString(keyForPackage(packageName), encodeProfile(profile))
            .apply()
    }

    fun removeAppProfile(packageName: String) {
        preferences.edit()
            .remove(keyForPackage(packageName))
            .apply()
    }

    fun getSplitRatio(): SplitLayoutRatio {
        return SplitLayoutRatio.fromId(preferences.getString(KEY_SPLIT_RATIO, null))
    }

    fun saveSplitRatio(ratio: SplitLayoutRatio) {
        preferences.edit()
            .putString(KEY_SPLIT_RATIO, ratio.id)
            .apply()
    }

    private fun keyForPackage(packageName: String): String = "pkg_$packageName"

    companion object {
        private const val PREFERENCES = "app_size_memory"
        private const val KEY_SPLIT_RATIO = "split_layout_ratio"

        internal fun encodeProfile(profile: ContainerSizeProfile): String {
            return "${profile.widthDp},${profile.heightDp},${profile.densityDpi},${profile.label}"
        }

        internal fun decodeProfile(raw: String): ContainerSizeProfile? {
            val parts = raw.split(",", limit = 4)
            if (parts.size < 3) return null
            val width = parts[0].toIntOrNull() ?: return null
            val height = parts[1].toIntOrNull() ?: return null
            val density = parts[2].toIntOrNull() ?: return null
            val label = parts.getOrNull(3)?.ifBlank { "记忆尺寸" } ?: "记忆尺寸"
            return ContainerSizeProfile.tryCreate(width, height, density, label).getOrNull()
        }
    }
}
