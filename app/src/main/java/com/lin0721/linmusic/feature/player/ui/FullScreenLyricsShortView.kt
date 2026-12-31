package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.PlayPauseIcon
import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.icons.Share
import com.lin0721.linmusic.core.ui.icons.SkipNext
import com.lin0721.linmusic.core.ui.icons.SkipPrevious
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.icons.Tune
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaShortSideInsets
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.player.presentation.secondaryText
import kotlin.math.ceil

private val ShortLeftLyricPadding = 56.dp
private val ShortRightLyricPadding = 40.dp
private val ShortSecondaryFontSize = 25.sp
private val ShortDuetSecondaryFontSize = 18.sp
private val ShortSecondaryMaxReservedHeight = 68.dp
private val ShortDuetGap = 14.dp
// 折行宽度留出的取整余量，避免渲染时多折一行
private const val SHORT_LYRIC_WRAP_SLACK_PX = 6f
private val ShortNextPreviewBottom = 26.dp
private val ShortTopBarArtistMaxWidth = 240.dp

// 手机横屏全屏歌词：一次只显示一句，字号自动 36–82sp，控件默认隐藏并盖在歌词上
@Composable
fun FullScreenLyricsShortContent(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    activeIndices: Set<Int>,
    isLoading: Boolean,
    title: String,
    artist: String,
    highlightColor: Color,
    sungColor: Color?,
    translationColor: Color?,
    romanizationColor: Color?,
    alignment: String,
    secondaryMode: String,
    advancedKaraokeEffect: Boolean,
    hasTranslation: Boolean,
    hasRoma: Boolean,
    isPlaying: Boolean,
    currentPositionProvider: () -> Long,
    lyricPositionProvider: () -> Long,
    duration: Long,
    playMode: PlayMode,
    isPersonalFm: Boolean,
    isPodcast: Boolean,
    controlsVisible: Boolean,
    showAiGuide: Boolean,
    aiGuideTrack: AiGuideTrack?,
    aiGuideViewModel: AiGuideViewModel,
    onToggleControls: () -> Unit,
    onTouchControls: () -> Unit,
    onClose: () -> Unit,
    onMoreClick: () -> Unit,
    onToggleAiGuide: (() -> Unit)?,
    onOpenAiGuideSettings: () -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onPlayNext: () -> Unit,
    onPlayPrevious: () -> Unit,
    onToggleSecondaryMode: () -> Unit,
    onShareLyrics: () -> Unit,
    onLyricsSettingsClick: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    val horizontalInsets = MelodiaShortSideInsets.only(WindowInsetsSides.Horizontal)
    val isPureMusic = lyrics.size == 1 && lyrics[0].text == "纯音乐"
    val showEmptySongInfo = !isLoading && (lyrics.isEmpty() || isPureMusic)

    val activeList = remember(lyrics, currentIndex, activeIndices) {
        resolveShortActiveIndices(lyrics, currentIndex, activeIndices)
    }
    val nextPreviewLine = remember(lyrics, activeList, currentIndex) {
        resolveNextPreviewLine(lyrics, activeList, currentIndex)
    }
    val currentPosition by rememberUpdatedState(lyricPositionProvider)
    val isInterlude by remember(lyrics, activeList, currentIndex) {
        derivedStateOf { shouldFadeOutForInterlude(lyrics, activeList, currentIndex, currentPosition()) }
    }

    val lyricsDimAlpha by animateFloatAsState(
        targetValue = if (controlsVisible) 0.5f else 1f,
        animationSpec = uiTween(260),
        label = "short_lyrics_dim_alpha"
    )

    val activeKey = if (showEmptySongInfo) "empty" else activeList.joinToString("_").ifEmpty { "none" }

    val textAlign = when (alignment) {
        "center" -> TextAlign.Center
        "right" -> TextAlign.End
        else -> TextAlign.Start
    }
    val horizontalAlign = when (alignment) {
        "center" -> Alignment.CenterHorizontally
        "right" -> Alignment.End
        else -> Alignment.Start
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState(onDragDelta),
                onDragStarted = { onDragStart() },
                onDragStopped = { velocity -> onDragRelease(velocity) }
            )
            .pointerInput(Unit) {
                detectTapGestures { onToggleControls() }
            }
            .windowInsetsPadding(horizontalInsets)
    ) {
        // 主内容区（控件浮层不挤动这里）
        when {
            showAiGuide -> {
                AiGuideContent(
                    track = aiGuideTrack,
                    highlightColor = highlightColor,
                    onOpenSettings = onOpenAiGuideSettings,
                    viewModel = aiGuideViewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 56.dp, bottom = 24.dp)
                )
            }
            isLoading && lyrics.isEmpty() -> {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(32.dp)
                        .align(Alignment.Center)
                )
            }
            showEmptySongInfo -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = ShortLeftLyricPadding)
                        .graphicsLayer { alpha = lyricsDimAlpha },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        color = sungColor ?: MelodiaColors.TextPrimary,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (artist.isNotBlank()) {
                        Spacer(modifier = Modifier.height(MelodiaSpacing.sm))
                        Text(
                            text = artist,
                            color = highlightColor,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            else -> {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = if (alignment == "center") ShortRightLyricPadding else ShortLeftLyricPadding,
                            end = if (alignment == "right") ShortLeftLyricPadding else ShortRightLyricPadding,
                            top = 36.dp,
                            bottom = 72.dp
                        )
                        .graphicsLayer { alpha = lyricsDimAlpha }
                ) {
                    val density = LocalDensity.current
                    val measurer = rememberTextMeasurer()
                    // 字宽不取整才严格随字号等比变化，推算出的行宽与渲染一致
                    val baseTextStyle = LocalTextStyle.current.copy(textMotion = TextMotion.Animated)
                    val lyricFontFamily = LocalMelodiaFonts.current.lyrics
                    val containerMaxWidth = maxWidth
                    val maxWidthPx = with(density) { containerMaxWidth.toPx() } - SHORT_LYRIC_WRAP_SLACK_PX
                    val maxHeightPx = with(density) { maxHeight.toPx() }
                    val duetGapPx = with(density) { ShortDuetGap.toPx() }

                    AnimatedContent(
                        targetState = activeKey,
                        transitionSpec = {
                            if (!motion.enabled) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                // 旧句先退场，避免两句大字叠在一起
                                (fadeIn(motion.tween(240, delayMillis = 60)) + slideInVertically(motion.tween(300)) { it / 3 }) togetherWith
                                    (fadeOut(motion.tween(140)) + slideOutVertically(motion.tween(300)) { -it / 3 }) using
                                    SizeTransform(clip = false)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "short_single_lyric_switch"
                    ) { key ->
                        val indices = remember(key, lyrics) {
                            if (key == "none" || key == "empty") {
                                emptyList()
                            } else {
                                key.split("_").mapNotNull { it.toIntOrNull() }.filter { it in lyrics.indices }
                            }
                        }
                        if (indices.isEmpty()) {
                            Spacer(modifier = Modifier.size(1.dp))
                        } else {
                            val isDuet = indices.size >= 2
                            val secondaryColor = if (secondaryMode == "roma") romanizationColor else translationColor
                            val activeLines = indices.map { lyrics[it] }
                            val hasSecondary = activeLines.any { secondaryText(it, secondaryMode) != null }
                            val secondaryFontSize = if (isDuet) ShortDuetSecondaryFontSize else ShortSecondaryFontSize
                            // 副歌词随系统字号变高，预留高度同比放大
                            val secondaryReservePx = with(density) {
                                ShortSecondaryMaxReservedHeight.toPx() * (secondaryFontSize.toDp() / secondaryFontSize.value.dp)
                            }
                            val availableForMainPx = when {
                                isDuet -> ((maxHeightPx - duetGapPx - if (hasSecondary) secondaryReservePx else 0f) / 2f).coerceAtLeast(1f)
                                hasSecondary -> (maxHeightPx - secondaryReservePx).coerceAtLeast(1f)
                                else -> maxHeightPx
                            }
                            val layouts = remember(activeLines, maxWidthPx, availableForMainPx, density, isDuet, lyricFontFamily, baseTextStyle) {
                                val minFontPx = with(density) { SHORT_LYRIC_MIN_FONT_SP.sp.toPx() }
                                val maxFontPx = with(density) { (if (isDuet) 60f else SHORT_LYRIC_MAX_FONT_SP).sp.toPx() }
                                val measure: (String, Float) -> ShortLyricMeasure = { text, fontPx ->
                                    val fontSize = with(density) { fontPx.toSp() }
                                    val result = measurer.measure(
                                        text = text,
                                        style = baseTextStyle.copy(
                                            fontSize = fontSize,
                                            lineHeight = fontSize * SHORT_LYRIC_LINE_HEIGHT_FACTOR,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontFamily = lyricFontFamily
                                        ),
                                        softWrap = false
                                    )
                                    ShortLyricMeasure(
                                        offsets = FloatArray(text.length + 1) { result.getHorizontalPosition(it, usePrimaryDirection = true) },
                                        heightPx = result.size.height.toFloat()
                                    )
                                }
                                val raw = activeLines.map { line ->
                                    computeShortLyricLayout(
                                        text = line.text,
                                        maxWidthPx = maxWidthPx,
                                        maxHeightPx = availableForMainPx,
                                        minFontPx = minFontPx,
                                        maxFontPx = maxFontPx,
                                        measure = measure
                                    )
                                }
                                if (isDuet) {
                                    val sharedFontPx = raw.minOf { it.fontSizePx }
                                    activeLines.map { line ->
                                        computeShortLyricLayout(
                                            text = line.text,
                                            maxWidthPx = maxWidthPx,
                                            maxHeightPx = availableForMainPx,
                                            minFontPx = minOf(minFontPx, sharedFontPx),
                                            maxFontPx = sharedFontPx,
                                            measure = measure
                                        )
                                    }
                                } else {
                                    raw
                                }
                            }

                            // 淡出状态跟着各自那一句，换句时唱完的上一句不会闪回来
                            var isFaded by remember { mutableStateOf(false) }
                            if (key == activeKey) isFaded = isInterlude
                            val lineAlpha by animateFloatAsState(
                                targetValue = if (isFaded) 0f else 1f,
                                animationSpec = uiTween(260),
                                label = "short_lyric_interlude_alpha"
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = lineAlpha },
                                horizontalAlignment = horizontalAlign,
                                verticalArrangement = Arrangement.spacedBy(ShortDuetGap, Alignment.CenterVertically)
                            ) {
                                activeLines.forEachIndexed { idx, sourceLine ->
                                    val layout = layouts[idx]
                                    // 注音可能比原文宽，折行交给注音排版自己算
                                    val hasRuby = sourceLine.words.any { it.ruby.isNotEmpty() }
                                    val line = remember(sourceLine, layout, hasRuby) {
                                        if (hasRuby) sourceLine else sourceLine.withLineBreaks(layout.spaceBreaks)
                                    }
                                    val wrapWidthDp = if (hasRuby) {
                                        containerMaxWidth
                                    } else {
                                        with(density) { (ceil(layout.wrapWidthPx) + SHORT_LYRIC_WRAP_SLACK_PX).toDp() }
                                    }
                                    val mainFontSize = with(density) { layout.fontSizePx.toSp() }
                                    val mainLineHeight = mainFontSize * SHORT_LYRIC_LINE_HEIGHT_FACTOR

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = horizontalAlign
                                    ) {
                                        CompositionLocalProvider(LocalTextStyle provides baseTextStyle) {
                                            Box(modifier = Modifier.widthIn(max = wrapWidthDp)) {
                                                if (line.words.isNotEmpty()) {
                                                    KaraokeLyricRow(
                                                        line = line,
                                                        currentPositionProvider = lyricPositionProvider,
                                                        inactiveColor = highlightColor.copy(alpha = minOf(highlightColor.alpha, 0.45f)),
                                                        activeColor = sungColor ?: MelodiaColors.TextPrimary,
                                                        fontSize = mainFontSize,
                                                        lineHeight = mainLineHeight,
                                                        textAlign = textAlign,
                                                        advancedEffect = advancedKaraokeEffect,
                                                        isPlaying = isPlaying,
                                                        isActive = true
                                                    )
                                                } else {
                                                    Text(
                                                        text = line.text,
                                                        fontSize = mainFontSize,
                                                        lineHeight = mainLineHeight,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontFamily = lyricFontFamily,
                                                        color = sungColor ?: MelodiaColors.TextPrimary,
                                                        textAlign = textAlign,
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                            }
                                        }

                                        val secondary = secondaryText(line, secondaryMode)
                                        if (secondary != null) {
                                            Spacer(modifier = Modifier.height(if (isDuet) 4.dp else 10.dp))
                                            Text(
                                                text = secondary,
                                                fontSize = secondaryFontSize,
                                                lineHeight = if (isDuet) 24.sp else 32.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = lyricFontFamily,
                                                color = secondaryColor ?: MelodiaColors.TextPrimary.copy(alpha = 0.78f),
                                                textAlign = textAlign,
                                                maxLines = if (isDuet) 1 else 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部下一句预告：控件浮出时让位
                AnimatedVisibility(
                    visible = !controlsVisible && nextPreviewLine != null,
                    enter = fadeIn(motion.tween(200)),
                    exit = fadeOut(motion.tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = ShortLeftLyricPadding, end = ShortRightLyricPadding, bottom = ShortNextPreviewBottom)
                ) {
                    nextPreviewLine?.let { next ->
                        Text(
                            text = next.text,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MelodiaColors.TextPrimary.copy(alpha = 0.48f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 顶部浮层控制栏（AI 导听展开时常驻顶部便于切回）
        AnimatedVisibility(
            visible = controlsVisible || showAiGuide,
            enter = fadeIn(uiTween(220)) + slideInVertically(uiTween(220)) { -it / 2 },
            exit = fadeOut(uiTween(180)) + slideOutVertically(uiTween(180)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                            onTouchControls()
                        }
                    }
                }
        ) {
            ShortLyricsTopBar(
                title = title,
                artist = artist,
                showAiGuide = showAiGuide,
                onClose = onClose,
                onMoreClick = onMoreClick,
                onToggleAiGuide = onToggleAiGuide
            )
        }

        // 底部单行浮层控制栏
        AnimatedVisibility(
            visible = controlsVisible && !showAiGuide,
            enter = fadeIn(uiTween(220)) + slideInVertically(uiTween(220)) { it / 2 },
            exit = fadeOut(uiTween(180)) + slideOutVertically(uiTween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                            onTouchControls()
                        }
                    }
                }
        ) {
            ShortLyricsBottomBar(
                isPlaying = isPlaying,
                currentPositionProvider = currentPositionProvider,
                duration = duration,
                isPersonalFm = isPersonalFm,
                isPodcast = isPodcast,
                secondaryMode = secondaryMode,
                hasTranslation = hasTranslation,
                hasRoma = hasRoma,
                onSeek = onSeek,
                onTogglePlay = onTogglePlay,
                onPlayNext = onPlayNext,
                onPlayPrevious = onPlayPrevious,
                onToggleSecondaryMode = onToggleSecondaryMode,
                onShareLyrics = onShareLyrics,
                onLyricsSettingsClick = onLyricsSettingsClick
            )
        }
    }
}

@Composable
private fun ShortLyricsTopBar(
    title: String,
    artist: String,
    showAiGuide: Boolean,
    onClose: () -> Unit,
    onMoreClick: () -> Unit,
    onToggleAiGuide: (() -> Unit)?
) {
    val lyricsStrings = S.player.lyrics
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.lg, vertical = MelodiaSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MelodiaIconButton(onClick = onClose) {
            Icon(
                imageVector = MelodiaIcons.ChevronDown,
                contentDescription = lyricsStrings.collapseLyricsDesc,
                tint = MelodiaColors.TextPrimary,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.width(MelodiaSpacing.sm))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            Text(
                text = title,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (artist.isNotBlank()) {
                Text(
                    text = artist,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = ShortTopBarArtistMaxWidth)
                )
            }
        }
        if (onToggleAiGuide != null) {
            MelodiaIconButton(onClick = onToggleAiGuide) {
                Icon(
                    imageVector = MelodiaIcons.Sparkle,
                    contentDescription = S.player.aiGuide.buttonTitle,
                    tint = if (showAiGuide) MaterialTheme.colorScheme.primary else MelodiaColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        MelodiaIconButton(onClick = onMoreClick) {
            Icon(
                imageVector = MelodiaIcons.MoreVert,
                contentDescription = lyricsStrings.moreOptionsDesc,
                tint = MelodiaColors.TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun ShortLyricsBottomBar(
    isPlaying: Boolean,
    currentPositionProvider: () -> Long,
    duration: Long,
    isPersonalFm: Boolean,
    isPodcast: Boolean,
    secondaryMode: String,
    hasTranslation: Boolean,
    hasRoma: Boolean,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onPlayNext: () -> Unit,
    onPlayPrevious: () -> Unit,
    onToggleSecondaryMode: () -> Unit,
    onShareLyrics: () -> Unit,
    onLyricsSettingsClick: () -> Unit
) {
    val lyricsStrings = S.player.lyrics
    var isSeeking by remember { mutableStateOf(false) }
    var seekPosition by remember { mutableFloatStateOf(0f) }
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentPosition = currentPositionProvider()
    val progress = if (duration > 0L) {
        if (isSeeking) seekPosition else (currentPosition.toFloat() / duration).coerceIn(0f, 1f)
    } else 0f
    val displayPosition = if (isSeeking) (seekPosition * duration).toLong() else currentPosition

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
    ) {
        MelodiaIconButton(
            onClick = onPlayPrevious,
            enabled = !isPersonalFm,
            style = MelodiaPress.Transport
        ) {
            Icon(
                imageVector = MelodiaIcons.SkipPrevious,
                contentDescription = null,
                tint = if (isPersonalFm) MelodiaColors.TextSecondary.copy(alpha = 0.35f) else MelodiaColors.TextPrimary,
                modifier = Modifier.size(26.dp)
            )
        }
        MelodiaIconButton(onClick = onTogglePlay, style = MelodiaPress.Transport) {
            PlayPauseIcon(isPlaying, MelodiaColors.TextPrimary, size = 30.dp)
        }
        MelodiaIconButton(onClick = onPlayNext, style = MelodiaPress.Transport) {
            Icon(
                imageVector = MelodiaIcons.SkipNext,
                contentDescription = null,
                tint = MelodiaColors.TextPrimary,
                modifier = Modifier.size(26.dp)
            )
        }

        Text(
            text = formatTime(displayPosition),
            color = MelodiaColors.TextSecondary,
            fontSize = 11.5.sp,
            style = melodiaNumberStyle()
        )
        FullScreenSeekBar(
            progress = progress,
            duration = duration,
            isSeeking = isSeeking,
            onSeekingChange = { isSeeking = it },
            onSeekPositionChange = { seekPosition = it },
            onSeekCommit = { currentOnSeek((seekPosition * duration).toLong()) },
            modifier = Modifier.weight(1f)
        )
        Text(
            text = formatTime(duration),
            color = MelodiaColors.TextSecondary,
            fontSize = 11.5.sp,
            style = melodiaNumberStyle()
        )

        if (!isPodcast) {
            val hasAnySecondary = hasTranslation || hasRoma
            val badgeText = if (secondaryMode == "roma") lyricsStrings.badgeRomaPrimary else lyricsStrings.badgeTranslationPrimary
            val badgeTint = when {
                !hasAnySecondary -> MelodiaColors.TextSecondary.copy(alpha = 0.35f)
                secondaryMode == "none" -> MelodiaColors.TextSecondary.copy(alpha = 0.65f)
                else -> MelodiaColors.TextPrimary
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .pressable(if (hasAnySecondary) MelodiaPress.Icon else MelodiaPress.None) {
                        if (hasAnySecondary) onToggleSecondaryMode()
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(badgeText, color = badgeTint, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        lyricsStrings.badgeSecondaryChar,
                        color = badgeTint,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(start = 1.dp, bottom = 1.dp)
                    )
                }
            }
            MelodiaIconButton(onClick = onShareLyrics) {
                Icon(
                    imageVector = MelodiaIcons.Share,
                    contentDescription = lyricsStrings.shareLyricsDesc,
                    tint = MelodiaColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            MelodiaIconButton(onClick = onLyricsSettingsClick) {
                Icon(
                    imageVector = MelodiaIcons.Tune,
                    contentDescription = lyricsStrings.lyricSettingsDesc,
                    tint = MelodiaColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
