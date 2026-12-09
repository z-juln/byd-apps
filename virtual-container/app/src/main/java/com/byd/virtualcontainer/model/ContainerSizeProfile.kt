package com.byd.virtualcontainer.model

import android.content.res.Configuration

enum class ContainerOrientation {
    PORTRAIT,
    LANDSCAPE,
}

data class ContainerSizeProfile(
    val id: String,
    val label: String,
    val widthDp: Int,
    val heightDp: Int,
    val densityDpi: Int = 420,
    val orientation: ContainerOrientation = if (widthDp <= heightDp) {
        ContainerOrientation.PORTRAIT
    } else {
        ContainerOrientation.LANDSCAPE
    },
) {
    init {
        require(widthDp > 0) { "widthDp must be positive" }
        require(heightDp > 0) { "heightDp must be positive" }
        require(densityDpi > 0) { "densityDpi must be positive" }
    }

    fun toConfiguration(): Configuration {
        return Configuration().apply {
            screenWidthDp = widthDp
            screenHeightDp = heightDp
            smallestScreenWidthDp = minOf(widthDp, heightDp)
            this.densityDpi = this@ContainerSizeProfile.densityDpi
            orientation = when (this@ContainerSizeProfile.orientation) {
                ContainerOrientation.PORTRAIT -> Configuration.ORIENTATION_PORTRAIT
                ContainerOrientation.LANDSCAPE -> Configuration.ORIENTATION_LANDSCAPE
            }
        }
    }

    companion object {
        fun phone() = ContainerSizeProfile(
            id = "phone",
            label = "手机竖屏",
            widthDp = 390,
            heightDp = 844,
        )

        fun halfScreen() = ContainerSizeProfile(
            id = "half",
            label = "半屏比例",
            widthDp = 540,
            heightDp = 900,
        )

        fun halfScreenForDisplay(
            displayWidthDp: Int,
            displayHeightDp: Int,
            densityDpi: Int,
        ): ContainerSizeProfile {
            val safeWidth = displayWidthDp.coerceAtLeast(2)
            val safeHeight = displayHeightDp.coerceAtLeast(2)
            val safeDpi = densityDpi.coerceAtLeast(120)
            val isLandscapeDisplay = safeWidth >= safeHeight
            val targetWidth = if (isLandscapeDisplay) safeWidth / 2 else safeWidth
            val targetHeight = if (isLandscapeDisplay) safeHeight else safeHeight / 2
            return ContainerSizeProfile(
                id = "half",
                label = "半屏比例",
                widthDp = targetWidth.coerceAtLeast(1),
                heightDp = targetHeight.coerceAtLeast(1),
                densityDpi = safeDpi,
            )
        }

        fun tryCreate(
            widthDp: Int,
            heightDp: Int,
            densityDpi: Int,
            label: String = "自定义尺寸",
        ): Result<ContainerSizeProfile> {
            return runCatching {
                ContainerSizeProfile(
                    id = "custom_${widthDp}x${heightDp}_$densityDpi",
                    label = label,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    densityDpi = densityDpi,
                )
            }
        }

        fun presets() = listOf(phone(), halfScreen())
    }
}
