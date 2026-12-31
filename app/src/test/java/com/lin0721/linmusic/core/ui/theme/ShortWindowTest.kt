package com.lin0721.linmusic.core.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortWindowTest {

    @Test
    fun `手机横屏算矮屏`() {
        assertTrue(isMelodiaShortWindow(widthDp = 895, heightDp = 393))
        assertTrue(isMelodiaShortWindow(widthDp = 640, heightDp = 360))
    }

    @Test
    fun `手机竖屏和平板横竖屏不算矮屏`() {
        assertFalse(isMelodiaShortWindow(widthDp = 393, heightDp = 895))
        assertFalse(isMelodiaShortWindow(widthDp = 1280, heightDp = 800))
        assertFalse(isMelodiaShortWindow(widthDp = 800, heightDp = 1280))
    }

    @Test
    fun `宽度不够平板断点的小窗口不算矮屏`() {
        assertFalse(isMelodiaShortWindow(widthDp = 599, heightDp = 393))
    }

    @Test
    fun `高度到 480 不算矮屏`() {
        assertFalse(isMelodiaShortWindow(widthDp = 900, heightDp = 480))
    }
}
