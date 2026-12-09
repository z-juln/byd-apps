package com.byd.virtualcontainer.model

enum class SplitSide(
    val id: String,
    val label: String,
) {
    LEFT("left", "左侧"),
    RIGHT("right", "右侧"),
    ;

    fun opposite(): SplitSide = if (this == LEFT) RIGHT else LEFT

    companion object {
        fun fromId(id: String?): SplitSide {
            return entries.firstOrNull { it.id == id } ?: LEFT
        }
    }
}
