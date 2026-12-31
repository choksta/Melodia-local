package com.lin0721.linmusic.core.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val DefaultEdgeFadeHeight = 32.dp

// 视口上下边缘渐隐：用 DstIn 把内容按渐变蒙版擦淡
fun Modifier.verticalEdgeFade(
    top: Dp = DefaultEdgeFadeHeight,
    bottom: Dp = DefaultEdgeFadeHeight
): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val height = size.height
        if (height <= 0f) return@drawWithContent
        val topFraction = (top.toPx() / height).coerceIn(0f, 0.5f)
        val bottomFraction = (bottom.toPx() / height).coerceIn(0f, 0.5f)
        val stops = buildList {
            add(0f to if (topFraction > 0f) Color.Transparent else Color.Black)
            if (topFraction > 0f) add(topFraction to Color.Black)
            add(1f - bottomFraction to Color.Black)
            add(1f to if (bottomFraction > 0f) Color.Transparent else Color.Black)
        }
        drawRect(Brush.verticalGradient(colorStops = stops.toTypedArray()), blendMode = BlendMode.DstIn)
    }
