package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.ui.skin.CoverGroup
import com.lin0721.linmusic.core.ui.skin.isCoverBackdrop
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing

private const val FULL_COVER_LYRIC_DEFAULT_SIZE = 32f
private const val SLEEVE_LYRIC_DEFAULT_SIZE = 30f
private const val LANDSCAPE_LYRICS_DEFAULT_SIZE = 42f

// 整幅封面往歌名和歌词方向渐隐
private val LandscapeCoverVerticalMask = Brush.verticalGradient(*smoothFadeStops(0.36f, 0.88f))
private val LandscapeCoverHorizontalMask = Brush.horizontalGradient(*smoothFadeStops(0.60f, 1f))

@Composable
internal fun FullPlayerTabletLandscapeCover(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = if (hasSkinBackdrop) SkinBackdropScrim else baseColor
    val lyricsState = rememberTabletLandscapeLyricsState(parts, FULL_COVER_LYRIC_DEFAULT_SIZE)
    val dragModifier = rememberTabletDragModifier(env)
    val topBarTop = maxOf(env.statusBarTop, MelodiaSpacing.md) + 12.dp

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletLandscapeMetrics(maxWidth, maxHeight)

        TabletCoverLayer(
            parts = parts,
            env = env,
            verticalMask = { LandscapeCoverVerticalMask },
            horizontalMask = LandscapeCoverHorizontalMask,
            topScrimColor = scrimColor,
            topScrimIsDark = isDark,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(metrics.coverSize)
                .then(dragModifier)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = metrics.horizontalInset - ActionIconInset,
                    bottom = maxOf(env.navBarBottom, metrics.bottomPadding)
                )
                .width(metrics.controlsWidth + ActionIconInset * 2)
                .then(dragModifier),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TabletSongInfo(
                parts = parts,
                titleFontSize = 34.sp,
                artistFontSize = 17.sp,
                likeIconSize = 30.dp
            )
            TabletProgress(parts = parts)
            TabletControls(parts = parts, playButtonSize = 72.dp)
            TabletActions(parts = parts, showLyricsControls = lyricsState.showLyricsArea)
        }

        TabletLyricsCardsColumn(
            parts = parts,
            env = env,
            baseColor = baseColor,
            showLyricsArea = lyricsState.showLyricsArea,
            showInfoCards = env.showInfoCards && !env.allCardsHidden,
            showAiGuide = lyricsState.showAiGuide,
            fontSizeOverride = lyricsState.fontSize,
            infoCards = infoCards,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    // 歌词行和卡片各自带一档左右留白，这里先扣掉，文字才能和上方来源对齐
                    start = metrics.rightColumnStart - MelodiaSpacing.md,
                    end = metrics.rightColumnEnd - MelodiaSpacing.md,
                    top = topBarTop + 44.dp
                )
        )

        TabletSourceText(
            playContext = parts.playContext,
            podcastRadioName = parts.podcastRadioName,
            onClick = parts.onPlaylistClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    start = metrics.rightColumnStart,
                    end = metrics.topButtonInset + TopEndButtonsReserveWidth,
                    top = topBarTop + 6.dp
                )
        )

        FullPlayerCollapseButtons(
            onClose = parts.onClose,
            onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
            isSidebarFullscreen = parts.isSidebarFullscreen,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.topButtonInset, top = topBarTop)
        )

        TabletTopEndButtons(
            showLyricsArea = lyricsState.showLyricsArea,
            aiGuideAvailable = parts.aiGuideAvailable,
            aiGuideActive = lyricsState.showAiGuide,
            onAiGuideClick = { lyricsState.toggleAiGuide(parts.onOpenFullScreenAiGuide) },
            onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
            onMoreClick = parts.onMoreClick,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = metrics.topButtonInset, top = topBarTop)
        )
    }
}

// 横屏「唱片封套」：完整圆角封面在左，歌词在右，底部通栏放进度与三段播控；无内容时封面平移居中
@Composable
internal fun FullPlayerTabletLandscapeSleeve(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier,
    centeredNoContent: Boolean = false
) {
    val isDark = MelodiaColors.IsDark
    val motion = LocalUiMotion.current
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val lyricsState = rememberTabletLandscapeLyricsState(parts, SLEEVE_LYRIC_DEFAULT_SIZE)
    val dragModifier = rememberTabletDragModifier(env)
    val centerProgress by animateFloatAsState(
        targetValue = if (centeredNoContent) 1f else 0f,
        animationSpec = motion.tween(LYRICS_AREA_MS),
        label = "sleeve_center_progress"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletSleeveMetrics(maxWidth, maxHeight)
        val topButtonY = maxOf(metrics.topButtonY, env.statusBarTop + 8.dp)
        val coverTopY = maxOf(metrics.coverTopY, topButtonY + 46.dp)

        Column(modifier = Modifier.fillMaxSize()) {
            // 上方主区按剩余高度决定封面边长，保证底部通栏字号放大后也不盖封面
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val availableCoverHeight = (maxHeight - coverTopY - 30.dp).coerceAtLeast(160.dp)
                val coverSize = minOf(metrics.coverSize, availableCoverHeight)
                val centeredStart = ((maxWidth - coverSize) / 2f).coerceAtLeast(metrics.horizontalPadding)
                val coverStart = lerp(metrics.horizontalPadding, centeredStart, centerProgress)

                TabletRoundedCover(
                    parts = parts,
                    env = env,
                    cornerRadius = 10.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = coverStart, top = coverTopY)
                        .size(coverSize)
                        .then(dragModifier)
                )

                if (centerProgress < 1f) {
                    TabletLyricsCardsColumn(
                        parts = parts,
                        env = env,
                        baseColor = baseColor,
                        showLyricsArea = lyricsState.showLyricsArea,
                        showInfoCards = env.showInfoCards && !env.allCardsHidden,
                        showAiGuide = lyricsState.showAiGuide,
                        fontSizeOverride = lyricsState.fontSize,
                        infoCards = infoCards,
                        bottomFadeHeight = 32.dp,
                        bottomSpacer = 16.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = 1f - centerProgress }
                            .padding(
                                start = metrics.rightColumnStart - MelodiaSpacing.md,
                                end = metrics.horizontalPadding - MelodiaSpacing.md,
                                // 卡片自带 8dp 上边距，扣掉后首张卡片与封面上沿对齐
                                top = (coverTopY - MelodiaSpacing.sm).coerceAtLeast(topButtonY + 38.dp),
                                bottom = 30.dp
                            )
                    )
                }
            }

            // 底部通栏按内容自然高度排布
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(dragModifier)
                    .padding(
                        start = metrics.horizontalPadding,
                        end = metrics.horizontalPadding,
                        bottom = maxOf(env.navBarBottom, metrics.bottomPadding)
                    )
            ) {
                TabletProgress(
                    parts = parts,
                    horizontalPadding = 0.dp,
                    timeBesideTrack = true
                )
                Spacer(modifier = Modifier.height(metrics.progressTopGap))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = metrics.transportRowMinHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = MelodiaSpacing.md),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        TabletSongInfo(
                            parts = parts,
                            titleFontSize = 25.sp,
                            artistFontSize = 15.sp,
                            likeIconSize = 27.dp,
                            horizontalPadding = 0.dp,
                            likeNextToTitle = true,
                            likeGap = 20.dp
                        )
                    }
                    Box(
                        modifier = Modifier.width(metrics.centerControlsWidth),
                        contentAlignment = Alignment.Center
                    ) {
                        TabletControls(
                            parts = parts,
                            playButtonSize = metrics.playButtonSize,
                            horizontalPadding = 0.dp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = MelodiaSpacing.md)
                            .extendHorizontally(start = 0.dp, end = ActionIconInset),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        TabletActions(
                            parts = parts,
                            showLyricsControls = lyricsState.showLyricsArea,
                            horizontalPadding = 0.dp,
                            packToEnd = true
                        )
                    }
                }
            }
        }

        val sourceReserve = metrics.horizontalPadding + TopEndButtonsReserveWidth
        Box(
            contentAlignment = BiasAlignment(horizontalBias = centerProgress - 1f, verticalBias = -1f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = lerp(metrics.rightColumnStart, sourceReserve, centerProgress),
                    end = sourceReserve,
                    top = topButtonY + 6.dp
                )
        ) {
            TabletSourceText(
                playContext = parts.playContext,
                podcastRadioName = parts.podcastRadioName,
                onClick = parts.onPlaylistClick
            )
        }

        FullPlayerCollapseButtons(
            onClose = parts.onClose,
            onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
            isSidebarFullscreen = parts.isSidebarFullscreen,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.horizontalPadding, top = topButtonY)
        )

        TabletTopEndButtons(
            showLyricsArea = lyricsState.showLyricsArea,
            aiGuideAvailable = parts.aiGuideAvailable,
            aiGuideActive = lyricsState.showAiGuide,
            onAiGuideClick = { lyricsState.toggleAiGuide(parts.onOpenFullScreenAiGuide) },
            onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
            onMoreClick = parts.onMoreClick,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = metrics.horizontalPadding, top = topButtonY)
        )
    }
}

// 横屏「歌词主场」：左侧大歌词（无歌词时放卡片），右侧窄栏放封面、歌名与控件
@Composable
internal fun FullPlayerTabletLandscapeLyrics(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val lyricsState = rememberTabletLandscapeLyricsState(parts, LANDSCAPE_LYRICS_DEFAULT_SIZE)
    val dragModifier = rememberTabletDragModifier(env)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletLandscapeLyricsMetrics(maxWidth, maxHeight)
        val topBarY = maxOf(metrics.topBarY, env.statusBarTop + 8.dp)
        val rightPaneTopY = maxOf(metrics.rightPaneTopY, topBarY + 46.dp)

        // 先 padding 再定宽，否则宽度会被 padding 吃掉
        TabletLyricsCardsColumn(
            parts = parts,
            env = env,
            baseColor = baseColor,
            showLyricsArea = lyricsState.showLyricsArea,
            showInfoCards = env.showInfoCards && !env.allCardsHidden,
            showAiGuide = lyricsState.showAiGuide,
            fontSizeOverride = lyricsState.fontSize,
            infoCards = infoCards,
            bottomFadeHeight = 32.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    start = metrics.leftPadding - MelodiaSpacing.md,
                    top = (rightPaneTopY - MelodiaSpacing.sm).coerceAtLeast(topBarY + 38.dp)
                )
                .width(metrics.lyricsWidth + MelodiaSpacing.md * 2)
                .fillMaxHeight()
        )

        // 工具行左右放宽 ActionIconInset，其余控件缩进同样的量，图标图形与封面左右对齐
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .padding(
                    top = rightPaneTopY,
                    end = metrics.rightPadding - ActionIconInset,
                    bottom = maxOf(env.navBarBottom, metrics.rightPaneBottomPadding)
                )
                .width(metrics.rightPaneWidth + ActionIconInset * 2)
                .then(dragModifier),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .padding(horizontal = ActionIconInset)
                    .padding(bottom = 12.dp)
            ) {
                TabletRoundedCover(
                    parts = parts,
                    env = env,
                    cornerRadius = 10.dp,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f)
                        .align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(20.dp))
                TabletSongInfo(
                    parts = parts,
                    titleFontSize = 25.sp,
                    artistFontSize = 15.sp,
                    likeIconSize = 27.dp,
                    horizontalPadding = 0.dp
                )
            }
            TabletProgress(parts = parts, horizontalPadding = ActionIconInset)
            TabletControls(parts = parts, playButtonSize = 72.dp, horizontalPadding = ActionIconInset)
            TabletActions(parts = parts, showLyricsControls = lyricsState.showLyricsArea, horizontalPadding = 0.dp)
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    start = metrics.leftPadding,
                    end = metrics.rightPadding + TopEndButtonsReserveWidth,
                    top = topBarY
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            FullPlayerCollapseButtons(
                onClose = parts.onClose,
                onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
                isSidebarFullscreen = parts.isSidebarFullscreen
            )
            TabletSourceText(
                playContext = parts.playContext,
                podcastRadioName = parts.podcastRadioName,
                onClick = parts.onPlaylistClick,
                modifier = Modifier.weight(1f, fill = false)
            )
        }

        TabletTopEndButtons(
            showLyricsArea = lyricsState.showLyricsArea,
            aiGuideAvailable = parts.aiGuideAvailable,
            aiGuideActive = lyricsState.showAiGuide,
            onAiGuideClick = { lyricsState.toggleAiGuide(parts.onOpenFullScreenAiGuide) },
            onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
            onMoreClick = parts.onMoreClick,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = metrics.rightPadding, top = topBarY)
        )
    }
}
