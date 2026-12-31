package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullPlayerTabletMetricsTest {

    @Test
    fun `横屏标准平板尺寸对齐示意图`() {
        val metrics = calculateTabletLandscapeMetrics(width = 1280.dp, height = 800.dp)
        assertEquals(660f, metrics.coverSize.value, 1f)
        assertEquals(48f, metrics.horizontalInset.value, 1f)
        assertEquals(524f, metrics.controlsWidth.value, 1f)
        assertEquals(716f, metrics.rightColumnStart.value, 1f)
        assertEquals(44f, metrics.rightColumnEnd.value, 1f)
        assertEquals(40f, metrics.bottomPadding.value, 1f)
    }

    @Test
    fun `竖屏标准平板尺寸对齐示意图`() {
        val metrics = calculateTabletPortraitMetrics(width = 800.dp, height = 1280.dp)
        assertEquals(56f, metrics.horizontalPadding.value, 1f)
        assertEquals(48f, metrics.topButtonInset.value, 1f)
        assertEquals(52f, metrics.bottomPadding.value, 1f)
    }

    @Test
    fun `窗口接近方形或变矮时先缩小封面`() {
        val square = calculateTabletLandscapeMetrics(width = 800.dp, height = 800.dp)
        val shortLand = calculateTabletLandscapeMetrics(width = 1280.dp, height = 560.dp)

        assertTrue(square.coverSize < 660.dp)
        assertTrue(shortLand.coverSize < 500.dp)
        assertTrue(square.controlsWidth + square.horizontalInset < square.rightColumnStart)
    }

    @Test
    fun `竖屏封面默认等于屏宽且支持渐隐起点参数`() {
        assertEquals(1600, portraitCoverHeight(width = 1600, height = 2560, contentTop = 1380))
        assertEquals(1000, portraitCoverHeight(width = 1600, height = 1700, contentTop = 800))
        assertEquals(1509, portraitCoverHeight(width = 1600, height = 2560, contentTop = 800, fadeStartFraction = PORTRAIT_FADE_STYLE_START_FRACTION))
        assertEquals(0, portraitCoverHeight(width = 1600, height = 900, contentTop = 0))
    }

    @Test
    fun `歌词字号按用户设置等比放大并受上限约束`() {
        assertEquals(32f, calculateTabletLyricFontSize(22f), 0.1f)
        assertEquals(43.6f, calculateTabletLyricFontSize(30f), 0.5f)
        assertEquals(56f, calculateTabletLyricFontSize(50f), 0.1f)
        assertEquals(32f, calculateTabletLyricFontSize(0f), 0.1f)
        assertEquals(32f, calculateTabletLyricFontSize(Float.NaN), 0.1f)
    }

    @Test
    fun `横屏唱片封套标准尺寸及缩小场景`() {
        val std = calculateTabletSleeveMetrics(width = 1280.dp, height = 800.dp)
        assertEquals(520f, std.coverSize.value, 1f)
        assertEquals(64f, std.horizontalPadding.value, 1f)
        assertEquals(46f, std.topButtonY.value, 1f)
        assertEquals(92f, std.coverTopY.value, 1f)
        assertEquals(660f, std.rightColumnStart.value, 1f)
        assertEquals(30f, std.bottomPadding.value, 1f)
        assertEquals(372f, std.centerControlsWidth.value, 1f)
        assertEquals(72f, std.playButtonSize.value, 0.5f)

        val compact = calculateTabletSleeveMetrics(width = 960.dp, height = 600.dp)
        assertTrue(compact.coverSize < 520.dp)
        assertTrue(compact.rightColumnStart < 960.dp - 200.dp)
        // 通栏约 130dp，封面底边须高于通栏
        assertTrue(compact.coverTopY + compact.coverSize <= 600.dp)

        // 小平板上默认的 5 个按钮要能排进控件右侧的一行
        val small = calculateTabletSleeveMetrics(width = 800.dp, height = 600.dp)
        val actionsWidth = (800.dp - small.horizontalPadding * 2 - small.centerControlsWidth) / 2 - 16.dp + ActionIconInset
        assertTrue(actionsWidth >= 40.dp * 5)

        val split = calculateTabletSleeveMetrics(width = 700.dp, height = 800.dp)
        assertTrue(split.coverSize < 300.dp)
        assertTrue(split.rightColumnStart > split.horizontalPadding + split.coverSize)

        val narrow = calculateTabletSleeveMetrics(width = 320.dp, height = 400.dp)
        assertTrue(narrow.coverSize >= 160.dp)
    }

    @Test
    fun `横屏歌词主场标准尺寸及缩小场景`() {
        val std = calculateTabletLandscapeLyricsMetrics(width = 1280.dp, height = 800.dp)
        assertEquals(64f, std.leftPadding.value, 1f)
        assertEquals(56f, std.rightPadding.value, 1f)
        assertEquals(48f, std.topBarY.value, 1f)
        assertEquals(108f, std.rightPaneTopY.value, 1f)
        assertEquals(40f, std.rightPaneBottomPadding.value, 1f)
        assertEquals(304f, std.rightPaneWidth.value, 1f)
        assertEquals(780f, std.lyricsWidth.value, 1f)

        val compact = calculateTabletLandscapeLyricsMetrics(width = 960.dp, height = 600.dp)
        assertTrue(compact.lyricsWidth < 780.dp)

        val split = calculateTabletLandscapeLyricsMetrics(width = 700.dp, height = 800.dp)
        assertTrue(split.lyricsWidth >= 180.dp)
        assertTrue(split.rightPaneWidth <= 304.dp)
    }

    @Test
    fun `竖屏歌词主场标准尺寸及缩小场景`() {
        val std = calculateTabletPortraitLyricsMetrics(width = 800.dp, height = 1280.dp)
        assertEquals(264f, std.coverSize.value, 1f)
        assertEquals(56f, std.horizontalPadding.value, 1f)
        assertEquals(128f, std.headerTopY.value, 1f)
        assertEquals(32f, std.coverInfoGap.value, 1f)
        assertEquals(48f, std.lyricsTopGap.value, 1f)
        assertEquals(52f, std.bottomPadding.value, 1f)

        val split = calculateTabletPortraitLyricsMetrics(width = 600.dp, height = 960.dp)
        assertTrue(split.coverSize < 264.dp)
        assertTrue(split.horizontalPadding < 56.dp)

        val narrow = calculateTabletPortraitLyricsMetrics(width = 320.dp, height = 480.dp)
        assertTrue(narrow.coverSize <= 320.dp * 0.4f + 0.5.dp)
    }
}
