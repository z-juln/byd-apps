package com.byd.virtualcontainer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutRatioTest {
    @Test
    fun ratiosMatchExpectedFractions() {
        assertEquals(1f / 3f, SplitLayoutRatio.ONE_THIRD.primaryRatio, 0.0001f)
        assertEquals(0.5f, SplitLayoutRatio.HALF.primaryRatio, 0.0001f)
        assertEquals(2f / 3f, SplitLayoutRatio.TWO_THIRDS.primaryRatio, 0.0001f)
        assertTrue(SplitLayoutRatio.ONE_THIRD.isSplitEnabled)
        assertTrue(SplitLayoutRatio.HALF.isSplitEnabled)
        assertTrue(SplitLayoutRatio.TWO_THIRDS.isSplitEnabled)
        assertFalse(SplitLayoutRatio.OFF.isSplitEnabled)
    }

    @Test
    fun unknownIdFallsBackToOff() {
        assertEquals(SplitLayoutRatio.OFF, SplitLayoutRatio.fromId(null))
        assertEquals(SplitLayoutRatio.OFF, SplitLayoutRatio.fromId("unknown"))
        assertEquals(SplitLayoutRatio.TWO_THIRDS, SplitLayoutRatio.fromId("two_thirds"))
    }
}
