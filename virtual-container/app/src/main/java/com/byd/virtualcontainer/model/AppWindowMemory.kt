package com.byd.virtualcontainer.model

data class AppWindowMemory(
    val side: SplitSide = SplitSide.LEFT,
    val ratio: WorkspaceRatio = WorkspaceRatio.ONE_THIRD,
) {
    fun summary(): String {
        return if (ratio.isFullScreen) {
            ratio.label
        } else {
            "${side.label} · ${ratio.label}"
        }
    }

    companion object {
        val DEFAULT = AppWindowMemory(
            side = SplitSide.LEFT,
            ratio = WorkspaceRatio.ONE_THIRD,
        )
    }
}
