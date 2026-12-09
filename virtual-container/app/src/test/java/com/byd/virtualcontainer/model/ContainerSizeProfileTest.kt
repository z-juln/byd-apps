package com.byd.virtualcontainer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContainerSizeProfileTest {
    @Test
    fun phonePresetUsesPortraitDimensions() {
        val profile = ContainerSizeProfile.phone()

        assertEquals(390, profile.widthDp)
        assertEquals(844, profile.heightDp)
        assertEquals(ContainerOrientation.PORTRAIT, profile.orientation)
    }

    @Test
    fun customProfileRejectsNonPositiveDimensions() {
        val result = ContainerSizeProfile.tryCreate(
            widthDp = 0,
            heightDp = 844,
            densityDpi = 420,
        )

        assertTrue(result.isFailure)
    }

    @Test
    fun halfScreenForLandscapeDisplayUsesHalfWidthAndFullHeight() {
        val profile = ContainerSizeProfile.halfScreenForDisplay(
            displayWidthDp = 1920,
            displayHeightDp = 1080,
            densityDpi = 160,
        )

        assertEquals(960, profile.widthDp)
        assertEquals(1080, profile.heightDp)
        assertEquals(160, profile.densityDpi)
        assertEquals(ContainerOrientation.PORTRAIT, profile.orientation)
    }

    @Test
    fun halfScreenForPortraitDisplayUsesFullWidthAndHalfHeight() {
        val profile = ContainerSizeProfile.halfScreenForDisplay(
            displayWidthDp = 412,
            displayHeightDp = 915,
            densityDpi = 420,
        )

        assertEquals(412, profile.widthDp)
        assertEquals(457, profile.heightDp)
        assertEquals(ContainerOrientation.PORTRAIT, profile.orientation)
    }
}
