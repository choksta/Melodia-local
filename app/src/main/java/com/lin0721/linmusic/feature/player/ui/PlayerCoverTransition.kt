package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import kotlin.math.roundToInt

// 侧栏封面的投影，接力途中随封面放大淡掉
internal val SidebarCoverElevation = 6.dp

// 侧栏↔全屏过渡时间轴（P 为 panelFullscreen：0 小窗，1 全屏）
internal fun sidebarContentAlpha(progress: Float): Float =
    (1f - progress.coerceIn(0f, 1f) / 0.4f).coerceIn(0f, 1f)

internal fun tabletContentAlpha(progress: Float): Float =
    ((progress.coerceIn(0f, 1f) - 0.45f) / 0.5f).coerceIn(0f, 1f)

internal fun tabletLyricsAlpha(progress: Float): Float =
    ((progress.coerceIn(0f, 1f) - 0.55f) / 0.45f).coerceIn(0f, 1f)

internal fun lerpRect(from: Rect, to: Rect, progress: Float): Rect {
    val p = progress.coerceIn(0f, 1f)
    return Rect(
        left = lerp(from.left, to.left, p),
        top = lerp(from.top, to.top, p),
        right = lerp(from.right, to.right, p),
        bottom = lerp(from.bottom, to.bottom, p)
    )
}

// 封面在视口内露出面积达到一半以上时才做接力
internal fun isCoverVisibleEnough(boundsInRoot: Rect, viewportInRoot: Rect): Boolean {
    val totalArea = boundsInRoot.width * boundsInRoot.height
    if (totalArea <= 0f) return false
    val intersection = boundsInRoot.intersect(viewportInRoot)
    if (intersection.width <= 0f || intersection.height <= 0f) return false
    val visibleArea = intersection.width * intersection.height
    return visibleArea >= totalArea * 0.5f
}

internal fun shouldRunCoverHandoff(
    enabled: Boolean,
    progress: Float,
    sidebarBounds: Rect?,
    fullscreenBounds: Rect?
): Boolean = enabled && progress > 0f && progress < 1f && sidebarBounds != null && fullscreenBounds != null

// 竖排列表因收回侧栏重新组合时为真，各项直接出现；首次打开和后到的卡片照常入场
val LocalSkipPlayerItemEnter = staticCompositionLocalOf<() -> Boolean> { { false } }

val LocalPlayerCoverTransition = compositionLocalOf<PlayerCoverTransitionState?> { null }

@Stable
class PlayerCoverTransitionState(
    val progress: () -> Float,
    val enabled: Boolean,
    val isPanelAtStart: Boolean
) {
    var sidebarCoverBounds by mutableStateOf<Rect?>(null)
    var fullscreenCover by mutableStateOf<FullscreenCoverLook?>(null)
        private set
    var hostOriginInRoot by mutableStateOf(Offset.Zero)

    val isHandoffActive: Boolean
        get() = shouldRunCoverHandoff(enabled, progress(), sidebarCoverBounds, fullscreenCover?.bounds)

    fun reportFullscreenCover(look: FullscreenCoverLook) {
        fullscreenCover = look
    }

    // 两套骨架淡入淡出时新封面先上报、旧封面后离开，只清自己报的那份
    fun clearFullscreenCover(owner: Any) {
        if (fullscreenCover?.owner === owner) fullscreenCover = null
    }
}

// 全屏封面的根坐标范围与外观
data class FullscreenCoverLook(
    val owner: Any,
    val bounds: Rect,
    val cornerRadius: Dp = 0.dp,
    val verticalMask: (() -> Brush)? = null,
    val horizontalMask: Brush? = null
)

// 面板铺开途中全屏封面有一部分在面板外，不能用裁剪后的 boundsInRoot
internal fun LayoutCoordinates.unclippedBoundsInRoot(): Rect = Rect(positionInRoot(), size.toSize())

// 绘在平板页面内容下方的接力封面：布局与绘制阶段直接读进度，不触发每帧重组
@Composable
internal fun PlayerCoverHandoffOverlay(
    state: PlayerCoverTransitionState,
    coverUrl: String,
    mvBackgroundAlphaProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverSizePx = state.fullscreenCover?.bounds?.let { maxOf(it.width, it.height).roundToInt() } ?: 0
    // 按全屏尺寸取图，落位换成页面自己的封面时清晰度不会跳
    val imageRequest = remember(context, coverUrl, coverSizePx) {
        ImageRequest.Builder(context)
            .data(coverUrl)
            .placeholderMemoryCacheKey(coverUrl)
            .apply { if (coverSizePx > 0) size(coverSizePx) }
            .build()
    }

    val sidebarCornerRadius = RadiusCompact
    val dstInPaint = remember { Paint().apply { blendMode = BlendMode.DstIn } }
    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                val from = state.sidebarCoverBounds
                val to = state.fullscreenCover?.bounds
                val p = state.progress().coerceIn(0f, 1f)
                if (from == null || to == null) {
                    layout(0, 0) {}
                } else {
                    // 动画开始前两边都已就位，先测量让图片加载好，第一帧才不会空着
                    val rect = lerpRect(from, to, p)
                    val origin = state.hostOriginInRoot
                    val w = rect.width.roundToInt().coerceAtLeast(1)
                    val h = rect.height.roundToInt().coerceAtLeast(1)
                    val x = (rect.left - origin.x).roundToInt()
                    val y = (rect.top - origin.y).roundToInt()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(x, y)
                    }
                }
            }
            .graphicsLayer {
                val p = state.progress().coerceIn(0f, 1f)
                alpha = if (state.isHandoffActive) (1f - mvBackgroundAlphaProvider()).coerceIn(0f, 1f) else 0f
                clip = true
                shape = RoundedCornerShape(lerp(sidebarCornerRadius, state.fullscreenCover?.cornerRadius ?: 0.dp, p))
                shadowElevation = lerp(SidebarCoverElevation, 0.dp, p).toPx()
            }
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                val p = state.progress().coerceIn(0f, 1f)
                drawContent()
                val horizontalMask = state.fullscreenCover?.horizontalMask
                val verticalMask = state.fullscreenCover?.verticalMask?.invoke()
                val bounds = Rect(0f, 0f, size.width, size.height)
                val opaqueFill = Color.Black.copy(alpha = 1f - p)
                // 先在离屏遮罩层里把透明区按 1-p 填回不透明，再 DstIn 合成到封面
                drawIntoCanvas { canvas ->
                    if (horizontalMask != null && p > 0f) {
                        canvas.saveLayer(bounds, dstInPaint)
                        drawRect(brush = horizontalMask)
                        drawRect(color = opaqueFill, blendMode = BlendMode.SrcOver)
                        canvas.restore()
                    }
                    if (verticalMask != null && p > 0f) {
                        canvas.saveLayer(bounds, dstInPaint)
                        drawRect(brush = verticalMask)
                        drawRect(color = opaqueFill, blendMode = BlendMode.SrcOver)
                        canvas.restore()
                    }
                }
            }
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
    }
}

// 过渡期间即将消失的那一页不再接收触摸事件
internal fun Modifier.blockAllPointerInput(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

@Composable
internal fun rememberTabletCoverTransition(
    hasFullscreenHostSplit: Boolean,
    motionEnabled: Boolean,
    isPanelAtStart: Boolean,
    progress: () -> Float
): PlayerCoverTransitionState? = remember(hasFullscreenHostSplit, motionEnabled, isPanelAtStart) {
    if (hasFullscreenHostSplit) PlayerCoverTransitionState(progress, motionEnabled, isPanelAtStart) else null
}

// 侧栏与平板全屏过渡期间同时组合两页，语义判断仍由 showColumnLayout/showTabletLayout 负责
@Composable
internal fun TabletCrossfadeColumnSlot(
    coverTransition: PlayerCoverTransitionState?,
    hasFullscreenHostSplit: Boolean,
    showColumnLayout: Boolean,
    canUseCrossfadeHost: Boolean,
    fullscreenProgress: () -> Float,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalPlayerCoverTransition provides coverTransition,
        LocalSkipPlayerItemEnter provides { fullscreenProgress() > 0f }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hasFullscreenHostSplit && !showColumnLayout) Modifier.blockAllPointerInput() else Modifier)
                .graphicsLayer {
                    alpha = when {
                        hasFullscreenHostSplit -> sidebarContentAlpha(fullscreenProgress())
                        canUseCrossfadeHost -> (1f - fullscreenProgress() / WideCrossfadeSplit).coerceIn(0f, 1f)
                        else -> 1f
                    }
                }
        ) {
            content()
        }
    }
}
