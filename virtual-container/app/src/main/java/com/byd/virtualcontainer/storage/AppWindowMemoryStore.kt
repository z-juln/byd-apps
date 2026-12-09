package com.byd.virtualcontainer.storage

import android.content.Context
import com.byd.virtualcontainer.model.AppWindowMemory
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.WorkspaceRatio

class AppWindowMemoryStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun hasMemory(packageName: String): Boolean {
        return preferences.contains(keyForPackage(packageName))
    }

    fun get(packageName: String): AppWindowMemory {
        val raw = preferences.getString(keyForPackage(packageName), null) ?: return AppWindowMemory.DEFAULT
        return decode(raw) ?: AppWindowMemory.DEFAULT
    }

    fun save(packageName: String, memory: AppWindowMemory) {
        preferences.edit()
            .putString(keyForPackage(packageName), encode(memory))
            .apply()
    }

    fun remove(packageName: String) {
        preferences.edit()
            .remove(keyForPackage(packageName))
            .apply()
    }

    private fun keyForPackage(packageName: String): String = "app_mem_$packageName"

    companion object {
        private const val PREFERENCES = "app_window_memory_v2"

        internal fun encode(memory: AppWindowMemory): String {
            return "${memory.side.id},${memory.ratio.id}"
        }

        internal fun decode(raw: String): AppWindowMemory? {
            val parts = raw.split(",", limit = 2)
            if (parts.size < 2) return null
            val side = SplitSide.fromId(parts[0])
            val ratio = WorkspaceRatio.fromId(parts[1])
            return AppWindowMemory(side = side, ratio = ratio)
        }
    }
}
