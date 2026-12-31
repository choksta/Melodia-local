package com.lin0721.linmusic.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortShellLogicTest {

    @Test
    fun railVisibilityMatchesShortAndRouteState() {
        assertTrue(shouldShowShortNavRail(isShortHeight = true, isLoginScreenVisible = false, usesShortSplitLayout = false))
        assertFalse(shouldShowShortNavRail(isShortHeight = false, isLoginScreenVisible = false, usesShortSplitLayout = false))
        assertFalse(shouldShowShortNavRail(isShortHeight = true, isLoginScreenVisible = true, usesShortSplitLayout = false))
        assertFalse(shouldShowShortNavRail(isShortHeight = true, isLoginScreenVisible = false, usesShortSplitLayout = true))
    }

    @Test
    fun railIconOnlyWhenUserPrefersOrExceedsFiveItems() {
        assertFalse(shouldShortNavRailUseIconOnly(userIconOnly = false, visibleItemCount = 4))
        assertFalse(shouldShortNavRailUseIconOnly(userIconOnly = false, visibleItemCount = 5))
        assertTrue(shouldShortNavRailUseIconOnly(userIconOnly = false, visibleItemCount = 6))
        assertTrue(shouldShortNavRailUseIconOnly(userIconOnly = true, visibleItemCount = 3))
    }

    @Test
    fun miniPlayerStartPaddingTracksRailOrSplitPane() {
        assertEquals(72f, resolveShortMiniPlayerStartPadding(railTotalWidthDp = 64f, paneWidthDp = 393f, usesShortSplitLayout = false), 0.01f)
        assertEquals(108f, resolveShortMiniPlayerStartPadding(railTotalWidthDp = 100f, paneWidthDp = 393f, usesShortSplitLayout = false), 0.01f)
        assertEquals(401f, resolveShortMiniPlayerStartPadding(railTotalWidthDp = 100f, paneWidthDp = 393f, usesShortSplitLayout = true), 0.01f)
    }
}
