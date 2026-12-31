package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.plugin.LayoutLyricsPadding
import com.lin0721.linmusic.core.plugin.LayoutLyricsStyle
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val NoLyricsHeight = 56.dp
private const val DEFAULT_LYRICS_MAX_WIDTH = 760f

// 歌词列表与 AI 导听的公用容器：按下点落在某行歌词文字上再拖动时滚歌词，其余位置拖动交给外层整栏滚动
@Composable
fun FullPlayerLyricsPane(
    lyrics: List<LyricLine>,
    isLyricsLoading: Boolean,
    currentLyricIndex: Int,
    activeLyricIndices: Set<Int> = emptySet(),
    highlightColor: Color,
    lyricColors: PluginLyricColors = PluginLyricColors(),
    currentPositionProvider: () -> Long,
    isPlaying: Boolean,
    onLyricClick: (LyricLine) -> Unit,
    onSeek: (Long) -> Unit = {},
    lyricsStyle: LayoutLyricsStyle? = null,
    lyricsPadding: LayoutLyricsPadding? = null,
    lyricsMaxWidth: Float? = null,
    fontSizeOverride: Int? = null,
    loadingColor: Color = MaterialTheme.colorScheme.primary,
    showAiGuide: Boolean = false,
    aiGuideTrack: AiGuideTrack? = null,
    aiGuideViewModel: AiGuideViewModel? = null,
    onOpenAiGuideSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lyricsSettings = rememberLyricsDisplaySettings()
    val scope = rememberCoroutineScope()
    val lyricsListState = rememberLazyListState()
    val lyricsFling = ScrollableDefaults.flingBehavior()
    var lyricsViewportPx by remember { mutableFloatStateOf(0f) }
    var isUserScrollingLyrics by remember { mutableStateOf(false) }
    var resumeJob by remember { mutableStateOf<Job?>(null) }
    val isPlayingState = rememberUpdatedState(isPlaying)

    // 每行歌词文字的实际范围（根坐标），按下时据此判断拖动交给歌词还是外层
    val lineTextBounds = remember { HashMap<Int, Rect>() }
    var lyricsOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    val isPureMusic = lyrics.size == 1 && lyrics[0].text == "纯音乐"
    val hasLyrics = lyrics.isNotEmpty() && !isPureMusic

    LaunchedEffect(lyricsSettings.playNearTop) {
        resumeJob?.cancel()
        isUserScrollingLyrics = false
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying && isUserScrollingLyrics) isUserScrollingLyrics = false
        if (!isPlaying) resumeJob?.cancel()
    }

    val startPadding = (lyricsPadding?.start ?: 0f).dp
    val endPadding = (lyricsPadding?.end ?: 0f).dp
    val maxWidth = (lyricsMaxWidth ?: DEFAULT_LYRICS_MAX_WIDTH).dp

    when {
        showAiGuide && aiGuideViewModel != null -> AiGuideContent(
            track = aiGuideTrack,
            highlightColor = lyricColors.unsung ?: highlightColor,
            onOpenSettings = onOpenAiGuideSettings,
            viewModel = aiGuideViewModel,
            maxContentWidth = maxWidth,
            modifier = modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding)
        )
        isLyricsLoading || hasLyrics -> Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding)
                .onGloballyPositioned { lyricsOriginInRoot = it.positionInRoot() }
                .pointerInput(lyricsListState) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downInRoot = down.position + lyricsOriginInRoot
                        if (lineTextBounds.values.none { it.contains(downInRoot) }) return@awaitEachGesture

                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPointerInputChange(down)
                        var slopOvershoot = 0f
                        val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            change.consume()
                            slopOvershoot = overSlop
                        } ?: return@awaitEachGesture

                        resumeJob?.cancel()
                        isUserScrollingLyrics = true
                        lyricsListState.dispatchRawDelta(-slopOvershoot)
                        verticalDrag(drag.id) { change ->
                            velocityTracker.addPointerInputChange(change)
                            lyricsListState.dispatchRawDelta(-change.positionChange().y)
                            change.consume()
                        }
                        val velocityY = velocityTracker.calculateVelocity().y
                        scope.launch {
                            lyricsListState.scroll {
                                with(lyricsFling) { performFling(-velocityY) }
                            }
                        }
                        if (isPlayingState.value) {
                            resumeJob = scope.launch {
                                delay(LYRICS_RESUME_DELAY_MS)
                                isUserScrollingLyrics = false
                            }
                        }
                    }
                }
        ) {
            FullScreenLyricsList(
                lyrics = lyrics,
                currentIndex = currentLyricIndex,
                activeIndices = activeLyricIndices,
                isLoading = isLyricsLoading,
                isUserScrolling = isUserScrollingLyrics,
                highlightColor = lyricColors.unsung ?: highlightColor,
                lyricsStyle = lyricsStyle,
                maxContentWidth = maxWidth,
                centerByMeasuredHeight = fontSizeOverride != null,
                loadingColor = loadingColor,
                sungColor = lyricColors.sung,
                harmonySungColor = lyricColors.harmonySung,
                harmonyUnsungColor = lyricColors.harmonyUnsung,
                translationColor = lyricColors.translation,
                romanizationColor = lyricColors.romanization,
                currentPositionProvider = currentPositionProvider,
                lazyListState = lyricsListState,
                viewportHeightPx = lyricsViewportPx,
                onViewportHeightChange = { lyricsViewportPx = it },
                gestureModifier = Modifier,
                fontSize = fontSizeOverride ?: lyricsSettings.fontSize,
                alignment = lyricsSettings.alignment,
                secondaryMode = lyricsSettings.secondaryMode,
                lineSpacing = lyricsSettings.lineSpacing,
                secondarySpacing = lyricsSettings.secondarySpacing,
                advancedKaraokeEffect = lyricsSettings.karaokeAdvanced,
                springScrollEnabled = lyricsSettings.springScroll,
                playNearTop = lyricsSettings.playNearTop,
                isPlaying = isPlaying,
                showSeekGuide = true,
                userScrollEnabled = false,
                onLineTextBounds = { index, bounds -> lineTextBounds[index] = bounds },
                onSeek = { timeMs ->
                    resumeJob?.cancel()
                    isUserScrollingLyrics = false
                    onSeek(timeMs)
                },
                onLyricClick = { line ->
                    resumeJob?.cancel()
                    isUserScrollingLyrics = false
                    onLyricClick(line)
                }
            )
        }
        else -> Box(
            modifier = modifier
                .fillMaxWidth()
                .height(NoLyricsHeight)
                .padding(horizontal = MelodiaSpacing.md),
            contentAlignment = Alignment.CenterStart
        ) {
            val lyricsStrings = S.player.lyrics
            Text(
                text = if (isPureMusic) lyricsStrings.pureMusicEnjoy else lyricsStrings.noLyrics,
                color = highlightColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
