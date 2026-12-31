package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.lin0721.linmusic.core.ui.components.CoverPreviewBounds
import com.lin0721.linmusic.core.ui.components.toCoverPreviewBounds
import com.lin0721.linmusic.core.ui.icons.FavoriteFilled
import com.lin0721.linmusic.core.ui.icons.Leaderboard
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MusicNote
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaStyle
import com.lin0721.linmusic.desktop.data.CoverImageDecoder
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import kotlin.math.ceil
import kotlin.math.roundToInt

// 网易封面按显示尺寸请求缩略图，避免桌面端拉原图；非网易或自带查询串的 URL 原样返回
fun sizedCoverUrl(url: String?, px: Int): String? {
    if (url.isNullOrBlank()) return null
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return url
    val isNetease = url.contains("126.net", ignoreCase = true) || url.contains("163.com", ignoreCase = true)
    return if (isNetease && !url.contains("?")) "$url?param=${px}y$px" else url
}

private const val UNSPECIFIED_COVER_PX = 160
private const val MAX_COVER_DENSITY = 2f

// 密度按半档向上取整：迷你播放器拖动缩放时密度连续变化，逐帧换缩略图地址会不停重新加载
internal fun coverDecodePx(requestSize: Dp, density: Float): Int {
    if (requestSize == Dp.Unspecified) return UNSPECIFIED_COVER_PX
    val steppedDensity = (ceil(density * 2) / 2).coerceAtMost(MAX_COVER_DENSITY)
    return (requestSize.value * steppedDensity).roundToInt().coerceAtLeast(1)
}

internal fun coverImageRequest(context: PlatformContext, model: String, decodePx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(model)
        .size(decodePx, decodePx)
        // 本地封面等地址不带尺寸，小封面会命中大图缓存，绘制时直接缩小导致细线断裂
        .memoryCacheKeyExtra("coverPx", decodePx.toString())
        .decoderFactory(CoverImageDecoder.Factory)
        .build()

private val SquareCoverShape = RoundedCornerShape(0.dp)

// 非快照持有点击预览坐标，避免窗口缩放时所有封面写快照状态触发重组
private class BoundsRef {
    var value: CoverPreviewBounds? = null
}

@Composable
fun Cover(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp),
    // 显示尺寸随拖动连续变化时传固定的请求尺寸，否则每帧换一个缩略图地址会不停重新加载
    requestSize: Dp = size,
    onClick: ((CoverPreviewBounds?) -> Unit)? = null,
    overlayLikedHeart: Boolean = false,
    overlayRankIcon: Boolean = false,
    // 换图加载期间继续显示上一张，避免切歌时闪出占位底色
    holdPrevious: Boolean = false,
    alignment: Alignment = Alignment.Center
) {
    // 皮肤指定封面圆角时覆盖圆角矩形，圆形与直角保持原样
    val coverRadius = LocalMelodiaStyle.current.coverRadius
    val effectiveShape = if (coverRadius != null && shape != CircleShape && shape != RectangleShape && shape != SquareCoverShape) {
        RoundedCornerShape(coverRadius)
    } else {
        shape
    }
    val boundsRef = if (onClick != null) remember { BoundsRef() } else null
    val sizeModifier = if (size != Dp.Unspecified) Modifier.size(size) else Modifier
    Box(
        modifier
            .then(sizeModifier)
            .then(
                if (boundsRef != null) {
                    Modifier.onGloballyPositioned { boundsRef.value = it.toCoverPreviewBounds() }
                } else {
                    Modifier
                }
            )
            .clip(effectiveShape)
            .background(DesktopColors.CoverPlaceholder)
            .then(
                if (onClick != null && boundsRef != null) {
                    Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { onClick(boundsRef.value) }
                } else {
                    Modifier
                }
            )
    ) {
        val decodePx = coverDecodePx(requestSize, LocalDensity.current.density)
        val model = sizedCoverUrl(url, decodePx)
        if (model != null) {
            val context = LocalPlatformContext.current
            val request = remember(model, decodePx, context) { coverImageRequest(context, model, decodePx) }
            var isError by remember(request) { mutableStateOf(false) }
            var lastPainter by remember { mutableStateOf<Painter?>(null) }
            if (isError) {
                CoverFallback(size)
            } else {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    alignment = alignment,
                    contentScale = ContentScale.Crop,
                    placeholder = if (holdPrevious) lastPainter else null,
                    onSuccess = { state -> if (holdPrevious) lastPainter = state.painter },
                    onError = { isError = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
            val overlayIcon = when {
                overlayLikedHeart -> MelodiaIcons.FavoriteFilled
                overlayRankIcon -> MelodiaIcons.Leaderboard
                else -> null
            }
            if (overlayIcon != null) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        overlayIcon,
                        null,
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = if (size != Dp.Unspecified) Modifier.size(size * 0.44f) else Modifier.fillMaxSize(0.44f)
                    )
                }
            }
        } else {
            CoverFallback(size)
        }
    }
}

@Composable
private fun CoverFallback(size: Dp) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            MelodiaIcons.MusicNote,
            null,
            tint = DesktopColors.TextGray,
            modifier = if (size != Dp.Unspecified) Modifier.size(size * 0.4f) else Modifier.fillMaxSize(0.4f)
        )
    }
}
