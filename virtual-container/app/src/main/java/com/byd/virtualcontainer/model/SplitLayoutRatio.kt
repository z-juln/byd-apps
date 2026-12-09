package com.byd.virtualcontainer.model

enum class SplitLayoutRatio(
    val id: String,
    val label: String,
    val primaryRatio: Float,
) {
    OFF("off", "单窗", 1f),
    ONE_THIRD("one_third", "1/3", 1f / 3f),
    HALF("half", "1/2", 0.5f),
    TWO_THIRDS("two_thirds", "2/3", 2f / 3f),
    ;

    val isSplitEnabled: Boolean
        get() = this != OFF

    companion object {
        fun fromId(id: String?): SplitLayoutRatio {
            return entries.firstOrNull { it.id == id } ?: OFF
        }
    }
}
