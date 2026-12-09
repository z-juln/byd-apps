package com.byd.virtualcontainer.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ContainerWindowSpecTest {
    @Test
    fun phoneProfileUsesDpConvertedWindowPixels() {
        val spec = ContainerWindowSpec.from(
            profile = ContainerSizeProfile.phone(),
            displayDensity = 1f,
            displayWidthPx = 1920,
            displayHeightPx = 1080,
        )

        assertEquals(390, spec.widthPx)
        assertEquals(844, spec.heightPx)
    }

    @Test
    fun windowIsClampedToDisplayWhileKeepingPortraitShape() {
        val spec = ContainerWindowSpec.from(
            profile = ContainerSizeProfile.phone(),
            displayDensity = 3f,
            displayWidthPx = 1920,
            displayHeightPx = 1080,
        )

        assertEquals(499, spec.widthPx)
        assertEquals(1080, spec.heightPx)
    }
}
