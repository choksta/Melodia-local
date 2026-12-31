package com.lin0721.linmusic.feature.playlist.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistRankTitleSizingTest {

    @Test
    fun fitsAtMaxFontSizeWhenTextIsShort() {
        val layout = resolveRankTitleLayout(availableWidthPx = 400f) { fontSizeSp ->
            fontSizeSp * 3f
        }
        assertEquals(RANK_TITLE_MAX_FONT_SP, layout.fontSizeSp, 0.01f)
        assertEquals(1, layout.maxLines)
    }

    @Test
    fun scalesToFillAvailableWidthInSingleLine() {
        val factor = 5f
        val availableWidth = 300f
        val layout = resolveRankTitleLayout(availableWidthPx = availableWidth) { fontSizeSp ->
            fontSizeSp * factor
        }
        assertEquals(1, layout.maxLines)
        assertEquals(60f, layout.fontSizeSp, 0.2f)
        assertTrue(layout.fontSizeSp * factor <= availableWidth)
    }

    @Test
    fun fallsBackToTwoLinesAtMinFontSizeWhenStillTooWide() {
        val layout = resolveRankTitleLayout(availableWidthPx = 200f) { fontSizeSp ->
            fontSizeSp * 10f
        }
        assertEquals(RANK_TITLE_MIN_FONT_SP, layout.fontSizeSp, 0.01f)
        assertEquals(2, layout.maxLines)
    }

    @Test
    fun handlesNonPositiveWidthSafely() {
        val layout = resolveRankTitleLayout(availableWidthPx = 0f) { it }
        assertEquals(RANK_TITLE_MIN_FONT_SP, layout.fontSizeSp, 0.01f)
        assertEquals(2, layout.maxLines)
    }
}
