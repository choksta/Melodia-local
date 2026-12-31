package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverTransitionTest {

    @Test
    fun `矩形插值在起点终点与中点正确`() {
        val from = Rect(left = 20f, top = 100f, right = 220f, bottom = 300f)
        val to = Rect(left = 0f, top = 0f, right = 660f, bottom = 660f)

        assertEquals(from, lerpRect(from, to, 0f))
        assertEquals(to, lerpRect(from, to, 1f))
        assertEquals(Rect(left = 10f, top = 50f, right = 440f, bottom = 480f), lerpRect(from, to, 0.5f))
        // 越界进度夹在 0..1
        assertEquals(from, lerpRect(from, to, -0.2f))
        assertEquals(to, lerpRect(from, to, 1.4f))
    }

    @Test
    fun `各段透明度符合时间轴并夹在0到1`() {
        assertEquals(1f, sidebarContentAlpha(0f), 0.001f)
        assertEquals(0.5f, sidebarContentAlpha(0.2f), 0.001f)
        assertEquals(0f, sidebarContentAlpha(0.4f), 0.001f)
        assertEquals(0f, sidebarContentAlpha(0.9f), 0.001f)

        assertEquals(0f, tabletContentAlpha(0.45f), 0.001f)
        assertEquals(0.5f, tabletContentAlpha(0.70f), 0.001f)
        assertEquals(1f, tabletContentAlpha(0.95f), 0.001f)
        assertEquals(1f, tabletContentAlpha(1f), 0.001f)

        assertEquals(0f, tabletLyricsAlpha(0.55f), 0.001f)
        assertEquals(0.5f, tabletLyricsAlpha(0.775f), 0.001f)
        assertEquals(1f, tabletLyricsAlpha(1f), 0.001f)
    }

    @Test
    fun `是否接力及露出一半边界判断`() {
        val viewport = Rect(0f, 0f, 400f, 800f)
        val halfVisible = Rect(0f, -100f, 200f, 100f)
        val lessThanHalf = Rect(0f, -101f, 200f, 99f)
        val outside = Rect(0f, -300f, 200f, -100f)

        assertTrue(isCoverVisibleEnough(halfVisible, viewport))
        assertFalse(isCoverVisibleEnough(lessThanHalf, viewport))
        assertFalse(isCoverVisibleEnough(outside, viewport))

        val rect = Rect(0f, 0f, 100f, 100f)
        assertTrue(shouldRunCoverHandoff(enabled = true, progress = 0.5f, sidebarBounds = rect, fullscreenBounds = rect))
        assertFalse(shouldRunCoverHandoff(enabled = false, progress = 0.5f, sidebarBounds = rect, fullscreenBounds = rect))
        assertFalse(shouldRunCoverHandoff(enabled = true, progress = 0f, sidebarBounds = rect, fullscreenBounds = rect))
        assertFalse(shouldRunCoverHandoff(enabled = true, progress = 1f, sidebarBounds = rect, fullscreenBounds = rect))
        assertFalse(shouldRunCoverHandoff(enabled = true, progress = 0.5f, sidebarBounds = null, fullscreenBounds = rect))
        assertFalse(shouldRunCoverHandoff(enabled = true, progress = 0.5f, sidebarBounds = rect, fullscreenBounds = null))
    }
}
