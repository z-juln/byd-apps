package com.byd.virtualcontainer.model

/**
 * Explicit workspace modes — single source of truth for dual-pane layout behavior.
 */
enum class WorkspaceMode {
    /** Only MainActivity (picker / home grid). */
    Empty,

    /** One guest + add-app picker on the opposite side. */
    SingleSplit,

    /** Two guests side by side. */
    DualSplit,

    /** One guest occupying the full task. */
    SingleFull,
}
