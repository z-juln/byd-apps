package com.byd.virtualcontainer.storage

import com.byd.virtualcontainer.model.ContainerSizeProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSizeMemoryStoreTest {
    @Test
    fun encodeAndDecodeProfilePreservesDimensionsAndLabel() {
        val original = ContainerSizeProfile.tryCreate(
            widthDp = 900,
            heightDp = 900,
            densityDpi = 160,
            label = "自定义尺寸",
        ).getOrThrow()

        val encoded = AppSizeMemoryStore.encodeProfile(original)
        val decoded = AppSizeMemoryStore.decodeProfile(encoded)

        assertEquals(900, decoded?.widthDp)
        assertEquals(900, decoded?.heightDp)
        assertEquals(160, decoded?.densityDpi)
        assertEquals("自定义尺寸", decoded?.label)
    }

    @Test
    fun invalidEncodedProfileReturnsNull() {
        assertNull(AppSizeMemoryStore.decodeProfile("bad"))
        assertNull(AppSizeMemoryStore.decodeProfile("0,900,160"))
    }
}
