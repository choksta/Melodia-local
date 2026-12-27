package com.lin0721.linmusic.desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GpuCacheLimitTest {

    private fun limitFor(pixels: Long?, osName: String = "Linux", preset: String? = null): String? {
        var written: String? = null
        applyGpuCacheLimit(osName, { pixels }, { preset }, { _, value -> written = value })
        return written
    }

    @Test
    fun scalesWithLargestScreen() {
        assertEquals("64M", limitFor(1920L * 1080))
        assertEquals("113M", limitFor(2560L * 1440))
        assertEquals("256M", limitFor(3840L * 2160))
    }

    @Test
    fun staysWithinBounds() {
        assertEquals("64M", limitFor(1280L * 720))
        assertEquals("256M", limitFor(7680L * 4320))
    }

    @Test
    fun leavesDefaultWhenScreenIsUnknown() {
        assertNull(limitFor(null))
        assertNull(limitFor(0))
    }

    @Test
    fun keepsExplicitSettingAndOtherPlatforms() {
        assertNull(limitFor(1920L * 1080, preset = "128M"))
        assertNull(limitFor(1920L * 1080, osName = "Windows 11"))
        assertNull(limitFor(1920L * 1080, osName = "Mac OS X"))
    }
}
