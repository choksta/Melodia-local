package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val DEFAULT_LYRIC_FONT_SIZE = 22f
private const val LANDSCAPE_FULL_COVER_LYRIC_SIZE = 32f
private const val MAX_TABLET_LYRIC_FONT_SIZE = 56f
private const val MIN_TABLET_LYRIC_FONT_SIZE = 18f

private const val LANDSCAPE_COVER_HEIGHT_FRACTION = 660f / 800f
private const val LANDSCAPE_COVER_MAX_WIDTH_FRACTION = 660f / 1280f + 0.04f
private const val LANDSCAPE_LEFT_RATIO = 716f / 1280f
private const val LANDSCAPE_CONTROLS_MAX_WIDTH_DP = 524f
private const val LANDSCAPE_SIDE_MARGIN_DP = 48f
private const val LANDSCAPE_TOP_HORIZONTAL_DP = 44f
private const val LANDSCAPE_RIGHT_END_DP = 44f
private const val LANDSCAPE_COLUMN_MIN_GAP_DP = 32f

// 封面渐隐到这个高度时，下面的文字已经压在底色上
internal const val PORTRAIT_COVER_FADE_START_FRACTION = 0.8f
internal const val PORTRAIT_FADE_STYLE_START_FRACTION = 0.53f
private const val PORTRAIT_HORIZONTAL_PADDING_DP = 56f
private const val PORTRAIT_MIN_HORIZONTAL_PADDING_DP = 24f
private const val PORTRAIT_TOP_HORIZONTAL_DP = 48f
private const val PORTRAIT_BOTTOM_PADDING_DP = 52f
private const val PORTRAIT_MIN_BOTTOM_PADDING_DP = 24f

// 平板横屏整幅封面布局尺寸
internal data class TabletLandscapeMetrics(
    val coverSize: Dp,
    val horizontalInset: Dp,
    val topButtonInset: Dp,
    val controlsWidth: Dp,
    val rightColumnStart: Dp,
    val rightColumnEnd: Dp,
    val bottomPadding: Dp
)

// 平板竖屏整幅封面与封面渐隐共用布局尺寸
internal data class TabletPortraitMetrics(
    val horizontalPadding: Dp,
    val topButtonInset: Dp,
    val bottomPadding: Dp
)

// 按用户歌词字号等比放大，默认 22 时横屏整幅封面为 32，上限 56
internal fun calculateTabletLyricFontSize(
    userFontSize: Float,
    targetDefaultSize: Float = LANDSCAPE_FULL_COVER_LYRIC_SIZE
): Float {
    val safeUserSize = if (userFontSize.isFinite() && userFontSize > 0f) userFontSize else DEFAULT_LYRIC_FONT_SIZE
    val scale = targetDefaultSize / DEFAULT_LYRIC_FONT_SIZE
    return (safeUserSize * scale).coerceIn(MIN_TABLET_LYRIC_FONT_SIZE, MAX_TABLET_LYRIC_FONT_SIZE)
}

internal fun calculateTabletLandscapeMetrics(
    width: Dp,
    height: Dp
): TabletLandscapeMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(320f)
    val horizontalInset = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 24f + (LANDSCAPE_SIDE_MARGIN_DP - 24f) * it }
    val topButtonInset = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 20f + (LANDSCAPE_TOP_HORIZONTAL_DP - 20f) * it }
    val rightEnd = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 20f + (LANDSCAPE_RIGHT_END_DP - 20f) * it }
    val bottomPadding = ((safeH - 480f) / (800f - 480f)).coerceIn(0f, 1f)
        .let { 20f + (40f - 20f) * it }

    // 接近方形或矮屏时优先缩封面，避免挤压左下控件和右栏歌词
    val maxControlsWidth = (safeW * 0.46f - horizontalInset).coerceAtLeast(240f)
    val controlsWidth = LANDSCAPE_CONTROLS_MAX_WIDTH_DP.coerceAtMost(maxControlsWidth)
    val rightColumnStart = maxOf(
        safeW * LANDSCAPE_LEFT_RATIO,
        horizontalInset + controlsWidth + LANDSCAPE_COLUMN_MIN_GAP_DP
    ).coerceAtMost((safeW - rightEnd - 220f).coerceAtLeast(horizontalInset + controlsWidth))

    val coverByHeight = safeH * LANDSCAPE_COVER_HEIGHT_FRACTION
    val coverByWidth = safeW * LANDSCAPE_COVER_MAX_WIDTH_FRACTION
    val coverSize = minOf(coverByHeight, coverByWidth).coerceAtLeast(240f)

    return TabletLandscapeMetrics(
        coverSize = coverSize.dp,
        horizontalInset = horizontalInset.dp,
        topButtonInset = topButtonInset.dp,
        controlsWidth = controlsWidth.dp,
        rightColumnStart = rightColumnStart.dp,
        rightColumnEnd = rightEnd.dp,
        bottomPadding = bottomPadding.dp
    )
}

internal fun calculateTabletPortraitMetrics(
    width: Dp,
    height: Dp
): TabletPortraitMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(480f)
    val wideFactor = ((safeW - 420f) / (800f - 420f)).coerceIn(0f, 1f)
    val horizontalPadding = PORTRAIT_MIN_HORIZONTAL_PADDING_DP +
        (PORTRAIT_HORIZONTAL_PADDING_DP - PORTRAIT_MIN_HORIZONTAL_PADDING_DP) * wideFactor
    val topButtonInset = 24f + (PORTRAIT_TOP_HORIZONTAL_DP - 24f) * wideFactor
    val tallFactor = ((safeH - 640f) / (1280f - 640f)).coerceIn(0f, 1f)
    val bottomPadding = PORTRAIT_MIN_BOTTOM_PADDING_DP +
        (PORTRAIT_BOTTOM_PADDING_DP - PORTRAIT_MIN_BOTTOM_PADDING_DP) * tallFactor

    return TabletPortraitMetrics(
        horizontalPadding = horizontalPadding.dp,
        topButtonInset = topButtonInset.dp,
        bottomPadding = bottomPadding.dp
    )
}

// 竖屏封面高度：默认等于屏宽，下方内容占得多时按内容顶边与渐隐起点收短
internal fun portraitCoverHeight(
    width: Int,
    height: Int,
    contentTop: Int,
    fadeStartFraction: Float = PORTRAIT_COVER_FADE_START_FRACTION
): Int {
    val safeFraction = fadeStartFraction.coerceAtLeast(0.1f)
    val byContent = (contentTop / safeFraction).roundToInt()
    return minOf(width, byContent, height).coerceAtLeast(0)
}

// 平板横屏唱片封套样式尺寸（基准 1280×800，y 从屏幕顶边算）
internal data class TabletSleeveMetrics(
    val horizontalPadding: Dp,
    val topButtonY: Dp,
    val coverTopY: Dp,
    val coverSize: Dp,
    val rightColumnStart: Dp,
    val bottomPadding: Dp,
    val progressTopGap: Dp,
    val transportRowMinHeight: Dp,
    val centerControlsWidth: Dp,
    val playButtonSize: Dp
)

internal fun calculateTabletSleeveMetrics(
    width: Dp,
    height: Dp
): TabletSleeveMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(320f)
    val hFactor = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
    val vFactor = ((safeH - 480f) / (800f - 480f)).coerceIn(0f, 1f)

    val horizontalPadding = 24f + (64f - 24f) * hFactor
    val topButtonY = 28f + (46f - 28f) * vFactor
    val coverTopY = 72f + (92f - 72f) * vFactor
    val transportRowMinHeight = 64f + (80f - 64f) * vFactor
    val progressTopGap = 8f + (12f - 8f) * vFactor
    val bottomPadding = 20f + (30f - 20f) * vFactor
    val columnGap = 24f + (76f - 24f) * hFactor

    val maxCoverW = (safeW * 0.46f - horizontalPadding).coerceAtLeast(160f)
    val coverSize = minOf(520f, maxCoverW).coerceAtLeast(160f)
    val rightColumnStart = (horizontalPadding + coverSize + columnGap)
        .coerceAtMost((safeW - horizontalPadding - 200f).coerceAtLeast(horizontalPadding + coverSize + 16f))
    val centerControlsWidth = minOf(372f, (safeW - horizontalPadding * 2f) * 0.42f).coerceAtLeast(220f)
    val playButtonSize = if (safeH < 560f) 60f else 72f

    return TabletSleeveMetrics(
        horizontalPadding = horizontalPadding.dp,
        topButtonY = topButtonY.dp,
        coverTopY = coverTopY.dp,
        coverSize = coverSize.dp,
        rightColumnStart = rightColumnStart.dp,
        bottomPadding = bottomPadding.dp,
        progressTopGap = progressTopGap.dp,
        transportRowMinHeight = transportRowMinHeight.dp,
        centerControlsWidth = centerControlsWidth.dp,
        playButtonSize = playButtonSize.dp
    )
}

// 平板横屏歌词主场样式尺寸（基准 1280×800，y 从屏幕顶边算）
internal data class TabletLandscapeLyricsMetrics(
    val leftPadding: Dp,
    val rightPadding: Dp,
    val topBarY: Dp,
    val lyricsWidth: Dp,
    val rightPaneWidth: Dp,
    val rightPaneTopY: Dp,
    val rightPaneBottomPadding: Dp
)

internal fun calculateTabletLandscapeLyricsMetrics(
    width: Dp,
    height: Dp
): TabletLandscapeLyricsMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(320f)
    val hFactor = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
    val vFactor = ((safeH - 480f) / (800f - 480f)).coerceIn(0f, 1f)

    val leftPadding = 24f + (64f - 24f) * hFactor
    val rightPadding = 24f + (56f - 24f) * hFactor
    val columnGap = 24f + (76f - 24f) * hFactor
    val rightPaneWidth = (260f + (304f - 260f) * hFactor).coerceAtMost((safeW * 0.42f).coerceAtLeast(220f))
    val lyricsWidth = (safeW - leftPadding - rightPadding - rightPaneWidth - columnGap)
        .coerceAtLeast(180f)
        .coerceAtMost(780f)
    val topBarY = 28f + (48f - 28f) * vFactor
    val rightPaneTopY = 82f + (108f - 82f) * vFactor
    val rightPaneBottomPadding = 20f + (40f - 20f) * vFactor

    return TabletLandscapeLyricsMetrics(
        leftPadding = leftPadding.dp,
        rightPadding = rightPadding.dp,
        topBarY = topBarY.dp,
        lyricsWidth = lyricsWidth.dp,
        rightPaneWidth = rightPaneWidth.dp,
        rightPaneTopY = rightPaneTopY.dp,
        rightPaneBottomPadding = rightPaneBottomPadding.dp
    )
}

// 平板竖屏歌词主场样式尺寸（基准 800×1280，y 从屏幕顶边算）
internal data class TabletPortraitLyricsMetrics(
    val horizontalPadding: Dp,
    val topButtonInset: Dp,
    val headerTopY: Dp,
    val coverSize: Dp,
    val coverInfoGap: Dp,
    val lyricsTopGap: Dp,
    val bottomPadding: Dp
)

internal fun calculateTabletPortraitLyricsMetrics(
    width: Dp,
    height: Dp
): TabletPortraitLyricsMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(480f)
    val hFactor = ((safeW - 420f) / (800f - 420f)).coerceIn(0f, 1f)
    val vFactor = ((safeH - 640f) / (1280f - 640f)).coerceIn(0f, 1f)

    val horizontalPadding = 24f + (56f - 24f) * hFactor
    val topButtonInset = 24f + (48f - 24f) * hFactor
    val headerTopY = 92f + (128f - 92f) * vFactor
    val coverSize = (160f + (264f - 160f) * minOf(hFactor, vFactor)).coerceAtMost(safeW * 0.4f)
    val coverInfoGap = 16f + (32f - 16f) * hFactor
    // 歌词列表自带顶部留白，标准尺寸下约 48dp 即可与封面拉开舒服距离
    val lyricsTopGap = 24f + (48f - 24f) * vFactor
    val bottomPadding = 24f + (52f - 24f) * vFactor

    return TabletPortraitLyricsMetrics(
        horizontalPadding = horizontalPadding.dp,
        topButtonInset = topButtonInset.dp,
        headerTopY = headerTopY.dp,
        coverSize = coverSize.dp,
        coverInfoGap = coverInfoGap.dp,
        lyricsTopGap = lyricsTopGap.dp,
        bottomPadding = bottomPadding.dp
    )
}
