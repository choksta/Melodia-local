package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.ui.util.lerp
import kotlin.math.max

internal const val TABLET_MIN_COVER_DP = 160f

internal data class PlaylistTabletMetrics(
    val leftPaddingDp: Float,
    val coverSizeDp: Float,
    val rightStartDp: Float,
    val rightPaddingDp: Float,
    val titleFontSizeSp: Float
)

// 1280dp 与 840dp 两档基准之间线性插值，更窄时封面按 W * 0.3 继续缩，不低于 160dp
internal fun computePlaylistTabletMetrics(pageWidthDp: Float): PlaylistTabletMetrics {
    if (pageWidthDp >= 1280f) {
        return PlaylistTabletMetrics(
            leftPaddingDp = 32f,
            coverSizeDp = 336f,
            rightStartDp = 424f,
            rightPaddingDp = 28f,
            titleFontSizeSp = 28f
        )
    }
    if (pageWidthDp >= 840f) {
        val t = (pageWidthDp - 840f) / (1280f - 840f)
        return PlaylistTabletMetrics(
            leftPaddingDp = lerp(24f, 32f, t),
            coverSizeDp = lerp(252f, 336f, t),
            rightStartDp = lerp(312f, 424f, t),
            rightPaddingDp = lerp(20f, 28f, t),
            titleFontSizeSp = lerp(24f, 28f, t)
        )
    }
    val leftPadding = 24f
    val coverSize = max(TABLET_MIN_COVER_DP, pageWidthDp * 0.3f)
    val gap = 36f
    return PlaylistTabletMetrics(
        leftPaddingDp = leftPadding,
        coverSizeDp = coverSize,
        rightStartDp = leftPadding + coverSize + gap,
        rightPaddingDp = 20f,
        titleFontSizeSp = 24f
    )
}

// 矮平板（如 1024x600）先给文字留空间，再限制封面尺寸，下限 160dp
internal fun clampTabletCoverSizeForHeight(
    desiredCoverDp: Float,
    availableHeightDp: Float,
    textHeightDp: Float,
    textGapDp: Float = 24f,
    minCoverDp: Float = TABLET_MIN_COVER_DP
): Float {
    val remaining = availableHeightDp - textHeightDp - textGapDp
    return remaining.coerceAtLeast(minCoverDp).coerceAtMost(desiredCoverDp)
}
