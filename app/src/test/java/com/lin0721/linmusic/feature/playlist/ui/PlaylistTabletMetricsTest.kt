package com.lin0721.linmusic.feature.playlist.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistTabletMetricsTest {

    @Test
    fun matches1280Spec() {
        val m = computePlaylistTabletMetrics(1280f)
        assertEquals(32f, m.leftPaddingDp, 0.01f)
        assertEquals(336f, m.coverSizeDp, 0.01f)
        assertEquals(424f, m.rightStartDp, 0.01f)
        assertEquals(28f, m.rightPaddingDp, 0.01f)
        assertEquals(28f, m.titleFontSizeSp, 0.01f)
    }

    @Test
    fun matches840Spec() {
        val m = computePlaylistTabletMetrics(840f)
        assertEquals(24f, m.leftPaddingDp, 0.01f)
        assertEquals(252f, m.coverSizeDp, 0.01f)
        assertEquals(312f, m.rightStartDp, 0.01f)
        assertEquals(20f, m.rightPaddingDp, 0.01f)
        assertEquals(24f, m.titleFontSizeSp, 0.01f)
    }

    @Test
    fun interpolatesMidpointBetween840And1280() {
        val m = computePlaylistTabletMetrics(1060f)
        assertEquals(28f, m.leftPaddingDp, 0.01f)
        assertEquals(294f, m.coverSizeDp, 0.01f)
        assertEquals(368f, m.rightStartDp, 0.01f)
        assertEquals(24f, m.rightPaddingDp, 0.01f)
        assertEquals(26f, m.titleFontSizeSp, 0.01f)
    }

    @Test
    fun shrinksCoverByWidthBelow840WithFloor() {
        val m = computePlaylistTabletMetrics(700f)
        assertEquals(210f, m.coverSizeDp, 0.01f)
        assertEquals(24f + 210f + 36f, m.rightStartDp, 0.01f)

        val narrow = computePlaylistTabletMetrics(400f)
        assertEquals(TABLET_MIN_COVER_DP, narrow.coverSizeDp, 0.01f)
    }

    @Test
    fun clampsAbove1280ToMaxSpec() {
        val m = computePlaylistTabletMetrics(1600f)
        assertEquals(336f, m.coverSizeDp, 0.01f)
        assertEquals(424f, m.rightStartDp, 0.01f)
    }

    @Test
    fun clampsCoverHeightForShortTabletWithoutGoingBelowFloor() {
        assertEquals(294f, clampTabletCoverSizeForHeight(294f, 600f, 180f), 0.01f)
        assertEquals(220f, clampTabletCoverSizeForHeight(294f, 424f, 180f), 0.01f)
        assertEquals(TABLET_MIN_COVER_DP, clampTabletCoverSizeForHeight(294f, 300f, 180f), 0.01f)
    }
}
