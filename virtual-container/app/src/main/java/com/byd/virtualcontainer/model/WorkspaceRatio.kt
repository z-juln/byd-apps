package com.byd.virtualcontainer.model

enum class WorkspaceRatio(
    val id: String,
    val label: String,
    val fraction: Float,
) {
    FULL("1_1", "1/1", 1f),
    ONE_THIRD("1_3", "1/3", 1f / 3f),
    HALF("1_2", "1/2", 0.5f),
    TWO_THIRDS("2_3", "2/3", 2f / 3f),
    ;

    val isFullScreen: Boolean
        get() = this == FULL

    fun complement(): WorkspaceRatio {
        return when (this) {
            ONE_THIRD -> TWO_THIRDS
            HALF -> HALF
            TWO_THIRDS -> ONE_THIRD
            FULL -> FULL
        }
    }

    companion object {
        fun fromId(id: String?): WorkspaceRatio {
            return entries.firstOrNull { it.id == id } ?: ONE_THIRD
        }

        fun snapFromFraction(fraction: Float): WorkspaceRatio {
            return when {
                fraction >= 0.84f -> FULL
                fraction >= 0.58f -> TWO_THIRDS
                fraction >= 0.42f -> HALF
                else -> ONE_THIRD
            }
        }
    }
}
