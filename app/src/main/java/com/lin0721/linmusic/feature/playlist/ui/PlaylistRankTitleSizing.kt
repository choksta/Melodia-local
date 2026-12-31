package com.lin0721.linmusic.feature.playlist.ui

internal const val RANK_TITLE_MIN_FONT_SP = 34f
internal const val RANK_TITLE_MAX_FONT_SP = 96f

internal data class RankTitleLayout(
    val fontSizeSp: Float,
    val maxLines: Int
)

// 在 [minFontSizeSp, maxFontSizeSp] 内二分查找单行撑满可用宽度的最大字号，仍放不下则退回两行
internal fun resolveRankTitleLayout(
    availableWidthPx: Float,
    minFontSizeSp: Float = RANK_TITLE_MIN_FONT_SP,
    maxFontSizeSp: Float = RANK_TITLE_MAX_FONT_SP,
    measureSingleLineWidthPx: (fontSizeSp: Float) -> Float
): RankTitleLayout {
    if (availableWidthPx <= 0f) return RankTitleLayout(minFontSizeSp, maxLines = 2)
    if (measureSingleLineWidthPx(maxFontSizeSp) <= availableWidthPx) {
        return RankTitleLayout(maxFontSizeSp, maxLines = 1)
    }
    if (measureSingleLineWidthPx(minFontSizeSp) > availableWidthPx) {
        return RankTitleLayout(minFontSizeSp, maxLines = 2)
    }
    var low = minFontSizeSp
    var high = maxFontSizeSp
    // 10 次二分精度小于 0.1sp，避免重复测量开销
    repeat(10) {
        val mid = (low + high) / 2f
        if (measureSingleLineWidthPx(mid) <= availableWidthPx) {
            low = mid
        } else {
            high = mid
        }
    }
    return RankTitleLayout(low, maxLines = 1)
}
