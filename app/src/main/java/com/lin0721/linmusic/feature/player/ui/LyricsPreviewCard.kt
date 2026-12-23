package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideFollowEffect
import com.lin0721.linmusic.core.aiguide.AiGuideRevealText
import com.lin0721.linmusic.core.aiguide.AiGuideWaiting
import com.lin0721.linmusic.core.aiguide.aiGuidePressTracker
import com.lin0721.linmusic.core.aiguide.rememberAiGuideReveal
import com.lin0721.linmusic.core.aiguide.AiGuideSectionParser
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.rememberImmersiveColors
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.player.domain.lyricLineKey

private val LYRICS_CARD_BLUR_RADIUS = 32.dp
private val AiGuideStreamMaxHeight = 180.dp

private val ShowLyricsButtonTopGap = MelodiaSpacing.md

// 歌词预览区尺寸估算跟滚动定位共用同一套常量，避免两处数值漂移
private val LyricItemSpacing = 14.dp
private val LyricItemHeightNoTransEst = 36.dp
private val LyricItemHeightWithTransEst = 56.dp
private val LyricItemStride = LyricItemHeightNoTransEst + LyricItemSpacing
private const val VisibleLyricLines = 4
// 基准高度按「4 行单语原文」估算；当前行如果换行或带翻译，会在这个基准上动态往高长
private val LyricsBaseViewportHeight = LyricItemHeightNoTransEst * VisibleLyricLines + LyricItemSpacing * (VisibleLyricLines - 1)
private val LyricTranslationExtraHeight = 24.dp

// 歌词卡与导听卡共用的光斑背景外壳
@Composable
internal fun LyricsCardShell(
    base: Color,
    animateMesh: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(inactiveLyricColor: Color) -> Unit
) {
    val meshPhaseMs = rememberMeshPhaseMs(animateMesh)
    // 铺底与未唱到的歌词颜色跟全屏歌词页同一套配方，随主题深浅变化
    val immersive = rememberImmersiveColors(base)
    val fillColor = immersive.fill
    val darkBlob = immersive.blob
    val inactiveLyricColor = immersive.inactive

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md, vertical = MelodiaSpacing.sm)
            .clip(RoundedCornerShape(InfoCardRadius))
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .blur(LYRICS_CARD_BLUR_RADIUS)
                .drawBehind {
                    val baseSize = size.minDimension
                    // 右下角光斑游走
                    val phaseMs = meshPhaseMs.longValue
                    val darkCenterX = meshPingPong(phaseMs, 15000L, 1.20f, 1.35f)
                    val darkCenterY = meshPingPong(phaseMs, 13000L, 1.20f, 1.35f)
                    val darkRadiusScale = meshPingPong(phaseMs, 10000L, 0.40f, 0.50f)
                    drawSingleHueMesh(
                        fill = fillColor,
                        darkBlob = darkBlob,
                        darkCenter = Offset(size.width * darkCenterX, size.height * darkCenterY),
                        darkRadius = baseSize * darkRadiusScale
                    )
                }
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = tween(250, easing = FastOutSlowInEasing))
                .padding(20.dp)
        ) {
            content(inactiveLyricColor)
        }
    }
}

// ────────────────────────────────────────────────────────────────────────────
// 折叠播放页的歌词预览卡（哑光渐变背景 + 自动滚动预览列表 + 可选 AI 导听切换）
// ────────────────────────────────────────────────────────────────────────────
@Composable
fun LyricsCard(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    isLoading: Boolean,
    base: Color,
    // 播放中且未被全屏歌词遮住时光斑才游走
    animateMesh: Boolean,
    isAmll: Boolean = false,
    isQrc: Boolean = false,
    showTranslation: Boolean = true,
    onOpenFullScreen: () -> Unit,
    aiGuideViewModel: AiGuideViewModel? = null,
    showAiGuide: Boolean = false,
    onToggleAiGuide: (() -> Unit)? = null,
    onOpenFullScreenAiGuide: () -> Unit = onOpenFullScreen,
    onOpenAiGuideSettings: () -> Unit = {}
) {
    // 当前行实际换行数，由 LyricsPreview 里当前行 Text 的 onTextLayout 回报，用来动态撑高预览区
    var currentLineWrapLines by remember { mutableIntStateOf(1) }
    val hasCurrentTranslation = showTranslation && lyrics.getOrNull(currentIndex)?.translation != null
    val extraWrapLines = (currentLineWrapLines - 1).coerceAtLeast(0)
    val targetViewportHeight = LyricsBaseViewportHeight +
        LyricItemHeightNoTransEst * extraWrapLines +
        (if (hasCurrentTranslation) LyricTranslationExtraHeight else 0.dp)
    val animatedViewportHeight by animateDpAsState(
        targetValue   = targetViewportHeight,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label         = "lyrics_viewport_height"
    )

    val lyricsStrings = S.player.lyrics
    val aiGuideStrings = S.player.aiGuide
    val displayingGuide = showAiGuide && aiGuideViewModel != null

    LyricsCardShell(base = base, animateMesh = animateMesh) { inactiveLyricColor ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (displayingGuide) aiGuideStrings.sheetTitle else lyricsStrings.lyricsPreviewTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!displayingGuide && (isAmll || isQrc)) {
                    Text(
                        if (isAmll) "TTML" else "QRC",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
            }
            if (onToggleAiGuide != null && aiGuideViewModel != null) {
                MelodiaIconButton(
                    onClick = onToggleAiGuide,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = MelodiaIcons.Sparkle,
                        contentDescription = if (displayingGuide) aiGuideStrings.showLyricsAction else aiGuideStrings.buttonTitle,
                        tint = if (displayingGuide) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(MelodiaSpacing.md))

        if (displayingGuide) {
            AiGuideCardBody(
                viewModel = aiGuideViewModel,
                onViewFull = onOpenFullScreenAiGuide,
                onOpenSettings = onOpenAiGuideSettings
            )
        } else {
            Box(modifier = Modifier.height(animatedViewportHeight)) {
                if (isLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                } else {
                    LyricsPreview(
                        lyrics = lyrics,
                        currentIndex = currentIndex,
                        inactiveColor = inactiveLyricColor,
                        showTranslation = showTranslation,
                        onCurrentLineLayout = { currentLineWrapLines = it }
                    )
                }
            }

            Spacer(modifier = Modifier.height(ShowLyricsButtonTopGap))

            PlayerCapsuleButton(text = lyricsStrings.showLyricsButton, onClick = onOpenFullScreen)
        }
    }
}

// 无歌词/纯音乐且 AI 导听可用时，在歌词卡位置直接展示导听卡片
@Composable
fun AiGuideCard(
    base: Color,
    animateMesh: Boolean,
    viewModel: AiGuideViewModel,
    onViewFull: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = S.player.aiGuide
    LyricsCardShell(base = base, animateMesh = animateMesh) { _ ->
        Text(
            text = strings.sheetTitle,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(MelodiaSpacing.md))
        AiGuideCardBody(
            viewModel = viewModel,
            onViewFull = onViewFull,
            onOpenSettings = onOpenSettings
        )
    }
}

@Composable
private fun AiGuideCardBody(
    viewModel: AiGuideViewModel,
    onViewFull: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = S.player.aiGuide
    val common = S.common

    when (val state = uiState.state) {
        AiGuideState.Idle -> if (!uiState.resolving) {
            Text(
                text = if (uiState.trackChanged) strings.trackChangedHint else strings.cardHint,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(ShowLyricsButtonTopGap))
            PlayerCapsuleButton(
                text = strings.generateAction,
                onClick = { viewModel.generate(force = false) }
            )
        }

        AiGuideState.NotConfigured -> {
            Text(
                text = strings.notConfiguredHint,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(ShowLyricsButtonTopGap))
            PlayerCapsuleButton(
                text = strings.goToSettingsAction,
                onClick = onOpenSettings
            )
        }

        is AiGuideState.Streaming, is AiGuideState.Done -> AiGuideCardArticle(
            text = (state as? AiGuideState.Streaming)?.text ?: (state as AiGuideState.Done).text,
            completed = state is AiGuideState.Done,
            fromCache = state is AiGuideState.Done && state.fromCache,
            onViewFull = onViewFull
        )

        is AiGuideState.Error -> {
            val isNotConfigured = state.error is AiGuideError.NotConfigured
            Text(
                text = state.error.toLocalizedMessage(strings),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(ShowLyricsButtonTopGap))
            PlayerCapsuleButton(
                text = if (isNotConfigured) strings.goToSettingsAction else common.retry,
                onClick = {
                    if (isNotConfigured) onOpenSettings() else viewModel.generate(force = false)
                }
            )
        }
    }
}

@Composable
private fun AiGuideCardArticle(
    text: String,
    completed: Boolean,
    fromCache: Boolean,
    onViewFull: () -> Unit
) {
    val strings = S.player.aiGuide
    val motion = LocalUiMotion.current
    val reveal = rememberAiGuideReveal(text, completed, fromCache, animate = motion.enabled)
    val textStyle = LocalTextStyle.current
    val bodyStyle = textStyle.merge(
        TextStyle(
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            fontSize = 14.sp,
            lineHeight = 21.sp
        )
    )

    // 收到完成状态后仍把剩余文字按节奏显示完，再换成摘要
    if (completed && reveal.settled) {
        val previewText = remember(text) {
            AiGuideSectionParser.parse(text)
                .joinToString("\n") { section ->
                    listOfNotNull(
                        section.title?.takeIf { it.isNotBlank() },
                        section.body.takeIf { it.isNotBlank() }
                    ).joinToString("\n")
                }
        }
        BasicText(
            text = previewText,
            style = bodyStyle,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(ShowLyricsButtonTopGap))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            PlayerCapsuleButton(
                text = strings.viewFullAction,
                onClick = onViewFull
            )
            Text(
                text = strings.disclaimer,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else if (reveal.segments.isEmpty()) {
        AiGuideWaiting(
            text = strings.generating,
            iconTint = MaterialTheme.colorScheme.primary,
            textStyle = textStyle.merge(
                TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            ),
            iconSize = 24.dp,
            spacing = MelodiaSpacing.sm,
            modifier = Modifier.fillMaxWidth().padding(vertical = MelodiaSpacing.md)
        )
    } else {
        val scrollState = rememberScrollState()
        var articleHeight by remember { mutableIntStateOf(0) }
        AiGuideFollowEffect(
            state = reveal,
            scrollState = scrollState,
            completed = completed,
            animate = motion.enabled,
            anchorFraction = 1f,
            contentEnd = { articleHeight }
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = AiGuideStreamMaxHeight)
                .aiGuidePressTracker(reveal)
                .verticalScroll(scrollState)
        ) {
            AiGuideRevealText(
                state = reveal,
                titleStyle = bodyStyle.merge(
                    TextStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                ),
                bodyStyle = bodyStyle,
                sectionSpacing = MelodiaSpacing.xs,
                titleSpacing = MelodiaSpacing.xs,
                modifier = Modifier.onSizeChanged { articleHeight = it.height }
            )
        }
    }
}

@Composable
fun LyricsPreview(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    inactiveColor: Color,
    showTranslation: Boolean = true,
    onCurrentLineLayout: (Int) -> Unit
) {
    val itemSpacingDp = LyricItemSpacing
    val itemHeightNoDpEst    = LyricItemHeightNoTransEst
    val itemHeightWithTransDpEst = LyricItemHeightWithTransEst
    val itemStrideDp      = LyricItemStride

    val density       = LocalDensity.current
    val lazyListState = rememberLazyListState()
    var cardHeightPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(currentIndex, lyrics, showTranslation) {
        // 新歌前奏或歌词重载时当前行尚未开始：回到顶部，否则停在上一首的位置
        if (currentIndex < 0) {
            if (lyrics.isNotEmpty()) lazyListState.animateScrollToItem(index = 0, scrollOffset = 0)
            return@LaunchedEffect
        }
        if (currentIndex >= lyrics.size) return@LaunchedEffect

        val cardHeightDp = with(density) { cardHeightPx.toDp() }
        val linesAboveCentre = (cardHeightDp / 2 / itemStrideDp).toInt()

        if (currentIndex < linesAboveCentre) {
            lazyListState.animateScrollToItem(index = 0, scrollOffset = 0)
            return@LaunchedEffect
        }
        val hasTranslation = showTranslation && lyrics[currentIndex].translation != null
        val itemHeightPx     = with(density) {
            if (hasTranslation) itemHeightWithTransDpEst.toPx() else itemHeightNoDpEst.toPx()
        }
        val centreOffsetPx = -(((cardHeightPx - itemHeightPx) / 2f).toInt())
        lazyListState.animateScrollToItem(
            index       = currentIndex,
            scrollOffset = centreOffsetPx
        )
    }

    LazyColumn(
        state   = lazyListState,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .onSizeChanged { cardHeightPx = it.height.toFloat() },
        verticalArrangement = Arrangement.spacedBy(itemSpacingDp),
        userScrollEnabled   = false,
        contentPadding = PaddingValues(top = 0.dp, bottom = with(density) { (cardHeightPx / 2).toDp() })
    ) {
        itemsIndexed(items = lyrics, key = ::lyricLineKey) { index, line ->
            // 纯音乐段的空白占位行不占用预览区域，避免滚动时出现大段空隙
            if (line.text.isBlank()) return@itemsIndexed

            val isCurrent = index == currentIndex
            val distance  = kotlin.math.abs(index - currentIndex).coerceAtMost(4)

            val targetScale = if (isCurrent) 1.15f
                              else (1f - distance * 0.07f).coerceAtLeast(0.85f)
            val animatedScale by animateFloatAsState(
                targetValue   = targetScale,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
                label         = "lyric_scale_$index"
            )

            val targetAlpha = if (isCurrent) 1f
                              else (0.85f - distance * 0.12f).coerceAtLeast(0.4f)
            val animatedAlpha by animateFloatAsState(
                targetValue   = targetAlpha,
                animationSpec = tween(300, easing = FastOutSlowInEasing),
                label         = "lyric_alpha_$index"
            )

            val targetTransAlpha = if (isCurrent) 0.85f else 0.7f
            val animatedTransAlpha by animateFloatAsState(
                targetValue   = targetTransAlpha,
                animationSpec = tween(300, easing = FastOutSlowInEasing),
                label         = "lyric_trans_alpha_$index"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .graphicsLayer {
                        scaleX = animatedScale
                        scaleY = animatedScale
                        alpha  = animatedAlpha
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
            ) {
                val mainFontSize = if (isCurrent) 20.sp else 18.sp
                val transFontSize = if (isCurrent) 15.sp else 14.sp
                Text(
                    text       = line.text,
                    fontSize   = mainFontSize,
                    lineHeight = (mainFontSize.value * 1.35f).sp,
                    color      = if (isCurrent) MelodiaColors.TextPrimary else inactiveColor,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalMelodiaFonts.current.lyrics,
                    textAlign  = TextAlign.Start,
                    onTextLayout = { if (isCurrent) onCurrentLineLayout(it.lineCount) },
                    modifier   = Modifier.fillMaxWidth()
                )
                val translation = line.translation
                if (showTranslation && translation != null) {
                    Spacer(modifier = Modifier.height(MelodiaSpacing.xs))
                    Text(
                        text      = translation,
                        fontSize  = transFontSize,
                        lineHeight = (transFontSize.value * 1.35f).sp,
                        color     = (if (isCurrent) MelodiaColors.TextPrimary else inactiveColor).copy(alpha = animatedTransAlpha),
                        fontFamily = LocalMelodiaFonts.current.lyrics,
                        textAlign = TextAlign.Start,
                        modifier  = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
