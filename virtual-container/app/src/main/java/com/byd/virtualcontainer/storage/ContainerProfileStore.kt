package com.byd.virtualcontainer.storage

import android.content.Context
import com.byd.virtualcontainer.model.ContainerSizeProfile

class ContainerProfileStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun get(): ContainerSizeProfile {
        val width = preferences.getInt(KEY_WIDTH, 390)
        val height = preferences.getInt(KEY_HEIGHT, 844)
        val density = preferences.getInt(KEY_DENSITY, 420)
        ContainerSizeProfile.presets().firstOrNull {
            it.widthDp == width && it.heightDp == height && it.densityDpi == density
        }?.let { return it }
        return ContainerSizeProfile.tryCreate(width, height, density).getOrElse {
            ContainerSizeProfile.phone()
        }
    }

    fun save(profile: ContainerSizeProfile) {
        preferences.edit()
            .putInt(KEY_WIDTH, profile.widthDp)
            .putInt(KEY_HEIGHT, profile.heightDp)
            .putInt(KEY_DENSITY, profile.densityDpi)
            .apply()
    }

    companion object {
        private const val PREFERENCES = "container_profile"
        private const val KEY_WIDTH = "width_dp"
        private const val KEY_HEIGHT = "height_dp"
        private const val KEY_DENSITY = "density_dpi"
    }
}
