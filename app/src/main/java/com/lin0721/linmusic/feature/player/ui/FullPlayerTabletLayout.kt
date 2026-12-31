package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.preferences.TabletLandscapeStyle
import com.lin0721.linmusic.core.preferences.TabletPortraitStyle
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.coverHeaderTint
import com.lin0721.linmusic.core.ui.theme.immersiveMidFill

internal const val TABLET_PORTRAIT_HERO_KEY = "tablet_portrait_hero"
private const val MV_VEIL_ALPHA = 0.5f

// 平板整幅封面底色：深色取 base，浅色取同色相浅调，不再滑到黑或白
internal fun tabletPlayerBaseColor(base: Color, isDark: Boolean): Color {
    if (!isDark) return coverHeaderTint(base)
    // 黄绿这类亮封面直接铺满整屏托不住白字，压到中调
    val capped = immersiveMidFill(base)
    return if (base.luminance() > capped.luminance()) capped else base
}

// 视频铺满时垫在文字下面的一层底色，亮画面上歌词才看得清；竖屏整幅封面的文字已落在视频自带的压暗区里
private fun mvVeilBrush(baseColor: Color, isLandscape: Boolean, portraitStyle: TabletPortraitStyle): Brush? {
    val veil = baseColor.copy(alpha = MV_VEIL_ALPHA)
    return when {
        isLandscape || portraitStyle == TabletPortraitStyle.LYRICS -> SolidColor(veil)
        portraitStyle == TabletPortraitStyle.FADE -> Brush.verticalGradient(0.18f to veil.copy(alpha = 0f), 0.45f to veil)
        else -> null
    }
}

// 平板全屏播放页入口，按方向和样式分发
@Composable
fun FullPlayerTabletLayout(
    isLandscape: Boolean,
    landscapeStyle: TabletLandscapeStyle = TabletLandscapeStyle.COVER,
    portraitStyle: TabletPortraitStyle = TabletPortraitStyle.COVER,
    parts: FullPlayerLayoutParts,
    listState: LazyListState,
    statusBarTop: Dp,
    navBarBottom: Dp,
    allCardsHidden: Boolean,
    showInfoCards: Boolean,
    allowDragToClose: Boolean,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    onDynamicCoverPlaybackFailed: (String) -> Unit,
    mvBackgroundAlphaProvider: () -> Float,
    isStaticCoverInteractive: Boolean,
    onMvFitCenterYChange: (Float) -> Unit,
    aiGuideTrack: AiGuideTrack?,
    onLyricsVisibleChange: (Boolean) -> Unit,
    lyricsColumnState: MutableState<LazyListState?>,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier,
    centeredNoContent: Boolean = false
) {
    // 竖屏歌词主场不使用外层 listState，切过来时归顶避免 MV/背景层按旧滚动位置偏移
    LaunchedEffect(isLandscape, portraitStyle) {
        if (isLandscape || portraitStyle == TabletPortraitStyle.LYRICS) {
            onMvFitCenterYChange(-1f)
        }
        if (!isLandscape && portraitStyle == TabletPortraitStyle.LYRICS) {
            listState.scrollToItem(0)
        }
    }
    val env = TabletPlayerEnv(
        statusBarTop = statusBarTop,
        navBarBottom = navBarBottom,
        allCardsHidden = allCardsHidden,
        showInfoCards = showInfoCards,
        allowDragToClose = allowDragToClose,
        isPlayerVisible = isPlayerVisible,
        isLyricsFullScreen = isLyricsFullScreen,
        dynamicCoverEnabled = dynamicCoverEnabled,
        dynamicCoverUrl = dynamicCoverUrl,
        dynamicCoverCacheKey = dynamicCoverCacheKey,
        onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
        mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
        isStaticCoverInteractive = isStaticCoverInteractive,
        onMvFitCenterYChange = onMvFitCenterYChange,
        aiGuideTrack = aiGuideTrack,
        onLyricsVisibleChange = onLyricsVisibleChange,
        lyricsColumnState = lyricsColumnState,
        onDragStart = onDragStart,
        onDragDelta = onDragDelta,
        onDragRelease = onDragRelease
    )
    val isDark = MelodiaColors.IsDark
    val baseColor = tabletPlayerBaseColor(parts.colors.base, isDark)
    val mvVeil = remember(baseColor, isLandscape, portraitStyle) { mvVeilBrush(baseColor, isLandscape, portraitStyle) }
    val styleModifier = modifier.drawBehind {
        val mvAlpha = mvBackgroundAlphaProvider().coerceIn(0f, 1f)
        if (mvVeil != null && mvAlpha > 0f) drawRect(brush = mvVeil, alpha = mvAlpha)
    }
    val motion = LocalUiMotion.current
    // 深色下次要文字和图标按整块底色调亮
    ImmersiveTheme(
        backgrounds = listOf(tabletPlayerBaseColor(parts.colors.base, isDark = true)),
        fraction = if (isDark) 1f else 0f
    ) {
        if (isLandscape) {
            if (landscapeStyle == TabletLandscapeStyle.SLEEVE) {
                FullPlayerTabletLandscapeSleeve(
                    parts = parts,
                    env = env,
                    infoCards = infoCards,
                    centeredNoContent = centeredNoContent,
                    modifier = styleModifier
                )
            } else {
                AnimatedContent(
                    targetState = centeredNoContent,
                    transitionSpec = { fadeIn(motion.tween(LYRICS_AREA_MS)) togetherWith fadeOut(motion.tween(LYRICS_AREA_MS)) },
                    label = "tablet_landscape_empty_switch",
                    modifier = styleModifier
                ) { empty ->
                    when {
                        empty -> FullPlayerTabletLandscapeSleeve(
                            parts = parts,
                            env = env,
                            infoCards = infoCards,
                            centeredNoContent = true
                        )
                        landscapeStyle == TabletLandscapeStyle.COVER -> FullPlayerTabletLandscapeCover(
                            parts = parts,
                            env = env,
                            infoCards = infoCards
                        )
                        else -> FullPlayerTabletLandscapeLyrics(
                            parts = parts,
                            env = env,
                            infoCards = infoCards
                        )
                    }
                }
            }
        } else {
            when (portraitStyle) {
                TabletPortraitStyle.COVER -> FullPlayerTabletPortraitCover(
                    parts = parts,
                    env = env,
                    listState = listState,
                    infoCards = infoCards,
                    modifier = styleModifier
                )
                TabletPortraitStyle.FADE -> FullPlayerTabletPortraitFade(
                    parts = parts,
                    env = env,
                    listState = listState,
                    infoCards = infoCards,
                    modifier = styleModifier
                )
                TabletPortraitStyle.LYRICS -> AnimatedContent(
                    targetState = centeredNoContent,
                    transitionSpec = { fadeIn(motion.tween(LYRICS_AREA_MS)) togetherWith fadeOut(motion.tween(LYRICS_AREA_MS)) },
                    label = "tablet_portrait_empty_switch",
                    modifier = styleModifier
                ) { empty ->
                    if (empty) {
                        FullPlayerTabletPortraitCover(
                            parts = parts,
                            env = env,
                            listState = listState,
                            infoCards = infoCards
                        )
                    } else {
                        FullPlayerTabletPortraitLyrics(
                            parts = parts,
                            env = env,
                            infoCards = infoCards
                        )
                    }
                }
            }
        }
    }
}
