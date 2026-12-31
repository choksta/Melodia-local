package com.lin0721.linmusic.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronLeft
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.core.ui.interaction.pressScale
import com.lin0721.linmusic.core.ui.theme.FallbackBase
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaStatusBarConsumed
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaShortSideInsets
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.extractBaseColorFromUrl
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.melodiaStatusBarTopPadding
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaShortPaneWidth
import com.lin0721.linmusic.core.ui.theme.smoothColorStops
import com.lin0721.linmusic.core.ui.theme.uiTween

private val CornerButtonSize = 40.dp
private val CornerIconSize = 22.dp

// 状态栏以下：角落按钮上缘对齐右栏首行封面，中线对齐右栏标签
val ShortSplitContentTop = 10.dp
val ShortSplitTabsTop = 14.dp

// 图标按钮的图形比点按范围小一圈，往外让出这段才与文字左缘对齐
val ShortSplitIconBleed = 10.dp

// 矮屏详情页左栏背景
sealed interface ShortSplitBackdrop {
    val url: String?

    // 铺满左栏，往下渐隐为封面取色
    data class Image(
        override val url: String?,
        val title: String,
        val overlayLikedHeart: Boolean = false,
        val alignment: Alignment = Alignment.Center
    ) : ShortSplitBackdrop

    // 完整露出方形封面，不渐隐也不压字
    data class FullSquareCover(
        override val url: String?,
        val title: String
    ) : ShortSplitBackdrop

    // 不放图，只用封面取色从左往右过渡到页面底色
    data class Solid(override val url: String? = null) : ShortSplitBackdrop
}

// 矮屏详情页左右分栏骨架，右栏放页面自己的滚动内容
@Composable
fun ShortSplitDetailScaffold(
    backdrop: ShortSplitBackdrop,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialColor: Color = FallbackBase,
    onColorCalculated: (Color) -> Unit = {},
    // 传入后在左栏右上角显示搜索键
    onSearchClick: (() -> Unit)? = null,
    leftPaneContent: @Composable ColumnScope.() -> Unit = {},
    rightPaneContent: @Composable BoxScope.() -> Unit
) {
    val pageColor = MelodiaColors.PageFill
    val context = LocalContext.current

    var dominantColor by remember(initialColor) { mutableStateOf(initialColor) }
    LaunchedEffect(backdrop.url) {
        val url = backdrop.url
        if (!url.isNullOrBlank()) {
            dominantColor = extractBaseColorFromUrl(context, url)
            onColorCalculated(dominantColor)
        }
    }
    val animatedDominant by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = uiTween(800),
        label = "short_split_dominant"
    )
    // 换肤透出背景图时没有封面底色，图上的字仍要有不透明底托着
    val tintColor = headerCoverBase(animatedDominant, 0.42f)
        ?: if (backdrop is ShortSplitBackdrop.Solid) pageColor else MaterialTheme.colorScheme.background
    val overImage = backdrop !is ShortSplitBackdrop.Solid
    // 没有圆底时按图标本身对齐
    val cornerBleed = if (overImage) 0.dp else (CornerButtonSize - CornerIconSize) / 2

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(pageColor)
    ) {
        Box(
            modifier = Modifier
                .width(rememberMelodiaShortPaneWidth())
                .fillMaxHeight()
        ) {
            when (backdrop) {
                is ShortSplitBackdrop.Image -> ShortSplitImageBackdrop(backdrop, tintColor, pageColor)
                is ShortSplitBackdrop.FullSquareCover -> ShortSplitCoverImage(
                    url = backdrop.url,
                    title = backdrop.title,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )
                is ShortSplitBackdrop.Solid -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.horizontalGradient(*smoothColorStops(tintColor, pageColor)))
                )
            }

            // 状态栏图标跟随主题深浅，压一层页面底色保证在任意封面上可读
            if (overImage) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(melodiaStatusBarTopPadding() * 2)
                        .background(Brush.verticalGradient(listOf(MelodiaColors.pageFill(0.55f), MelodiaColors.pageFill(0f))))
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(MelodiaShortSideInsets.only(WindowInsetsSides.Start))
                    .padding(start = MelodiaSpacing.lg, end = 20.dp, top = MelodiaSpacing.md, bottom = MelodiaSpacing.md),
                verticalArrangement = Arrangement.Bottom,
                content = leftPaneContent
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(MelodiaShortSideInsets.only(WindowInsetsSides.Start))
                    .padding(
                        start = MelodiaSpacing.lg - cornerBleed,
                        end = 20.dp - cornerBleed,
                        top = melodiaStatusBarTopPadding() + ShortSplitContentTop
                    ),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ShortSplitCornerButton(MelodiaIcons.ChevronLeft, S.common.back, overImage, onBack)
                if (onSearchClick != null) {
                    ShortSplitCornerButton(MelodiaIcons.Search, S.common.search, overImage, onSearchClick)
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .windowInsetsPadding(MelodiaShortSideInsets.only(WindowInsetsSides.End))
                .statusBarsPadding()
        ) {
            CompositionLocalProvider(LocalMelodiaStatusBarConsumed provides true) {
                rightPaneContent()
            }
        }
    }
}

@Composable
private fun ShortSplitImageBackdrop(
    backdrop: ShortSplitBackdrop.Image,
    tintColor: Color,
    pageColor: Color
) {
    Box(modifier = Modifier.fillMaxSize()) {
        ShortSplitCoverImage(
            url = backdrop.url,
            title = backdrop.title,
            alignment = backdrop.alignment,
            modifier = Modifier.fillMaxSize()
        )
        if (backdrop.overlayLikedHeart && !backdrop.url.isNullOrBlank()) {
            LikedHeartCoverOverlay(220.dp)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to tintColor.copy(alpha = 0f),
                        0.24f to tintColor.copy(alpha = 0.08f),
                        0.56f to tintColor.copy(alpha = 0.72f),
                        0.78f to tintColor.copy(alpha = 0.94f),
                        1f to tintColor
                    )
                )
        )
        // 右缘淡入页面底色，两栏之间不留硬边
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(72.dp)
                .align(Alignment.CenterEnd)
                .background(Brush.horizontalGradient(*smoothColorStops(pageColor.copy(alpha = 0f), pageColor)))
        )
    }
}

// 封面图，长按预览
@Composable
private fun ShortSplitCoverImage(
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center
) {
    val context = LocalContext.current
    val coverPreview = LocalCoverPreview.current
    val haptic = LocalHapticFeedback.current
    var coverBounds by remember { mutableStateOf<CoverPreviewBounds?>(null) }
    val sizedUrl = url?.toSizedCoverUrl("600y600").orEmpty()
    val request = remember(sizedUrl) {
        ImageRequest.Builder(context)
            .data(sizedUrl.ifBlank { null })
            .crossfade(true)
            .build()
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = title,
        contentScale = ContentScale.Crop,
        alignment = alignment,
        loading = { CoverPlaceholder() },
        error = { CoverPlaceholder() },
        modifier = modifier
            .onGloballyPositioned { coverBounds = it.toCoverPreviewBounds() }
            .pointerInput(sizedUrl, title) {
                if (sizedUrl.isBlank()) return@pointerInput
                detectTapGestures(
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        coverPreview.open(sizedUrl, title, coverBounds)
                    }
                )
            }
    )
}

@Composable
private fun ShortSplitCornerButton(
    icon: ImageVector,
    contentDescription: String,
    overImage: Boolean,
    onClick: () -> Unit
) {
    MelodiaIconButton(
        onClick = onClick,
        containerColor = if (overImage) Color.Black.copy(alpha = 0.34f) else Color.Transparent,
        modifier = Modifier.size(CornerButtonSize)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (overImage) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(CornerIconSize)
        )
    }
}

// 左栏标题与一行说明；没有封面可看的页面把标题放大
@Composable
fun ShortSplitPaneTitle(
    title: String,
    subtitle: String,
    fontSize: TextUnit = 25.sp
) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = fontSize,
        lineHeight = fontSize * 1.16f,
        fontWeight = if (fontSize > 30.sp) FontWeight.Black else FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
    if (subtitle.isNotBlank()) {
        Spacer(Modifier.height(MelodiaSpacing.xs))
        Text(
            text = subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// 操作行：左侧页面自己的按钮，右侧随机与播放
@Composable
fun ShortSplitPaneActions(
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onShuffle: (() -> Unit)?,
    enabled: Boolean = true,
    isShuffleActive: Boolean = false,
    leadingBleed: Dp = ShortSplitIconBleed,
    leading: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.offset(x = -leadingBleed),
            verticalAlignment = Alignment.CenterVertically,
            content = leading
        )
        Spacer(Modifier.weight(1f))
        if (onShuffle != null) {
            MelodiaIconButton(onClick = onShuffle, enabled = enabled) {
                Icon(
                    imageVector = MelodiaIcons.Shuffle,
                    contentDescription = S.playlist.shufflePlay,
                    tint = if (isShuffleActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(MelodiaSpacing.xs))
        }
        val interaction = remember { MutableInteractionSource() }
        FloatingActionButton(
            onClick = { if (enabled) onPlay() },
            containerColor = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
            interactionSource = interaction,
            modifier = Modifier
                .pressScale(MelodiaPress.Transport, interaction)
                .alpha(if (enabled) 1f else 0.35f)
                .size(50.dp)
        ) {
            PlayPauseIcon(
                isPlaying = isPlaying,
                tint = MaterialTheme.colorScheme.onPrimary,
                size = 26.dp,
                contentDescription = if (isPlaying) S.playlist.pauseDesc else S.playlist.playDesc
            )
        }
    }
}
