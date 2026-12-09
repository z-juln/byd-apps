package com.byd.virtualcontainer.model

import kotlin.math.roundToInt

data class ContainerWindowSpec(
    val widthPx: Int,
    val heightPx: Int,
) {
    companion object {
        fun from(
            profile: ContainerSizeProfile,
            displayDensity: Float,
            displayWidthPx: Int,
            displayHeightPx: Int,
        ): ContainerWindowSpec {
            require(displayDensity > 0f)
            require(displayWidthPx > 0)
            require(displayHeightPx > 0)

            val requestedWidth = (profile.widthDp * displayDensity).roundToInt()
            val requestedHeight = (profile.heightDp * displayDensity).roundToInt()
            val scale = minOf(
                1f,
                displayWidthPx.toFloat() / requestedWidth,
                displayHeightPx.toFloat() / requestedHeight,
            )
            return ContainerWindowSpec(
                widthPx = (requestedWidth * scale).roundToInt().coerceAtLeast(1),
                heightPx = (requestedHeight * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
}
