package com.lin0721.linmusic.feature.library.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.lin0721.linmusic.core.ui.theme.LibraryRankCoverDark
import com.lin0721.linmusic.core.ui.theme.LibraryRankCoverLight
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.RankCoverColors

// 音乐库「听歌排行」的几何拼贴封面，图形按封面边长比例绘制
@Composable
fun LibraryRankCover(modifier: Modifier = Modifier) {
    val colors = if (MelodiaColors.IsDark) LibraryRankCoverDark else LibraryRankCoverLight
    Canvas(modifier.clip(RoundedCornerShape(RadiusCompact))) { drawRankCover(colors) }
}

// 柱子从底边长出，顶部圆角、底部直角
private fun DrawScope.drawRankCover(colors: RankCoverColors) {
    drawRect(colors.background)
    val side = size.minDimension
    val barWidth = side * RANK_BAR_WIDTH
    val radius = CornerRadius(side * RANK_BAR_RADIUS)
    colors.bars.take(RANK_BAR_LEFTS.size).forEachIndexed { index, color ->
        val left = side * RANK_BAR_LEFTS[index]
        val height = side * RANK_BAR_HEIGHTS[index]
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    left = left,
                    top = size.height - height,
                    right = left + barWidth,
                    bottom = size.height,
                    topLeftCornerRadius = radius,
                    topRightCornerRadius = radius
                )
            )
        }
        drawPath(path, color)
    }
    drawCircle(colors.circle, radius = side * RANK_CIRCLE_RADIUS, center = Offset(size.width - side * RANK_CIRCLE_INSET, side * RANK_CIRCLE_INSET))
}

// 以下比例按 56 边长的设计稿换算
private const val RANK_BAR_WIDTH = 0.18f
private const val RANK_BAR_RADIUS = 0.054f
private val RANK_BAR_LEFTS = floatArrayOf(0.107f, 0.357f, 0.607f)
private val RANK_BAR_HEIGHTS = floatArrayOf(0.39f, 0.64f, 0.5f)
private const val RANK_CIRCLE_RADIUS = 0.232f
private const val RANK_CIRCLE_INSET = 0.054f
