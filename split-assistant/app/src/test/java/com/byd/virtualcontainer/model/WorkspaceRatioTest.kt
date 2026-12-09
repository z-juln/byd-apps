package com.byd.virtualcontainer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceRatioTest {
    @Test
    fun snapFromFractionMapsToFourDiscreteRatios() {
        assertEquals(WorkspaceRatio.ONE_THIRD, WorkspaceRatio.snapFromFraction(0.25f))
        assertEquals(WorkspaceRatio.ONE_THIRD, WorkspaceRatio.snapFromFraction(0.41f))
        assertEquals(WorkspaceRatio.HALF, WorkspaceRatio.snapFromFraction(0.50f))
        assertEquals(WorkspaceRatio.TWO_THIRDS, WorkspaceRatio.snapFromFraction(0.67f))
        assertEquals(WorkspaceRatio.FULL, WorkspaceRatio.snapFromFraction(0.85f))
        assertEquals(WorkspaceRatio.FULL, WorkspaceRatio.snapFromFraction(1.0f))
    }

    @Test
    fun complementMatchesOppositePane() {
        assertEquals(WorkspaceRatio.TWO_THIRDS, WorkspaceRatio.ONE_THIRD.complement())
        assertEquals(WorkspaceRatio.HALF, WorkspaceRatio.HALF.complement())
        assertEquals(WorkspaceRatio.ONE_THIRD, WorkspaceRatio.TWO_THIRDS.complement())
        assertEquals(WorkspaceRatio.FULL, WorkspaceRatio.FULL.complement())
    }

    @Test
    fun defaultMemoryIsLeftOneThird() {
        val defaultMemory = AppWindowMemory.DEFAULT
        assertEquals(SplitSide.LEFT, defaultMemory.side)
        assertEquals(WorkspaceRatio.ONE_THIRD, defaultMemory.ratio)
        assertFalse(defaultMemory.ratio.isFullScreen)
        assertTrue(WorkspaceRatio.FULL.isFullScreen)
        assertEquals("左侧 · 1/3", defaultMemory.summary())
    }
}
