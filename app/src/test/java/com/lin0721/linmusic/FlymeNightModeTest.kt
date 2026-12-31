package com.lin0721.linmusic

import org.junit.Assert.assertEquals
import org.junit.Test

class FlymeNightModeTest {
    @Test
    fun meizuAndroid14UsesAppColors() {
        assertEquals(0, flymeNightModePolicy(34, "Meizu", null))
        assertEquals(0, flymeNightModePolicy(34, null, "meizu"))
    }

    @Test
    fun otherDevicesAndVersionsKeepTheDefault() {
        assertEquals(-1, flymeNightModePolicy(34, "Google", "Pixel"))
        assertEquals(-1, flymeNightModePolicy(34, null, null))
        assertEquals(-1, flymeNightModePolicy(33, "Meizu", "meizu"))
        assertEquals(-1, flymeNightModePolicy(35, "Meizu", "meizu"))
    }
}
