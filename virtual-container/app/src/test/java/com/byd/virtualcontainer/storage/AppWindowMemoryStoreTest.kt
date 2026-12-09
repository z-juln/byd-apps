package com.byd.virtualcontainer.storage

import com.byd.virtualcontainer.model.AppWindowMemory
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.WorkspaceRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppWindowMemoryStoreTest {
    @Test
    fun encodeAndDecodeRoundTripsSideAndRatio() {
        val memory = AppWindowMemory(side = SplitSide.RIGHT, ratio = WorkspaceRatio.TWO_THIRDS)
        val encoded = AppWindowMemoryStore.encode(memory)
        val decoded = AppWindowMemoryStore.decode(encoded)
        assertEquals(memory, decoded)
    }

    @Test
    fun decodeRejectsMalformedValue() {
        assertNull(AppWindowMemoryStore.decode("broken"))
    }
}
