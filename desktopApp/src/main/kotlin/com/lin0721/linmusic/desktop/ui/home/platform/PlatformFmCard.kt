package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.format.formatDuration
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.ui.icons.Close
import com.lin0721.linmusic.core.ui.icons.Favorite
import com.lin0721.linmusic.core.ui.icons.FavoriteFilled
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.icons.SkipNext
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

private const val DISABLED_ALPHA = 0.4f
private const val SWITCHING_ALPHA = 0.45f

private enum class FmPlayButtonState { LOADING, PLAYING, PAUSED }

// 酷狗私人 FM 竖卡，宽屏置于每日推荐右侧；播放中和预取态使用同一套版式
@Composable
internal fun PlatformFmVerticalCard(
    state: PlatformPersonalFmUiState,
    isLiked: Boolean,
    positionFlow: StateFlow<Long>?,
    durationFlow: StateFlow<Long>?,
    onPlayOrToggle: () -> Unit,
    onDislike: () -> Unit,
    onToggleLike: () -> Unit,
    onNext: () -> Unit,
    onSkipTo: (Int) -> Unit,
    onSelectMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val showModes = state.modes.isNotEmpty() && (state.isLoggedIn || state.songs.isNotEmpty())
    val contentAlpha by animateFloatAsState(
        targetValue = if (state.isSwitchingMode) SWITCHING_ALPHA else 1f,
        animationSpec = uiTween(FM_DIM_MS),
        label = "fm_vertical_dim"
    )
    val motion = LocalUiMotion.current

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(PlatformCardRadius))
            .background(DesktopColors.CardSurface.copy(alpha = 0.9f))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = S.home.personalFmTitle,
            color = DesktopColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        if (showModes) {
            FmModeTabs(
                modes = state.modes,
                selectedMode = state.selectedMode,
                onSelectMode = onSelectMode
            )
        }

        PlatformContentSwitch(
            targetState = state,
            contentKey = { it.songs.isNotEmpty() },
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) { target ->
            val current = target.songs.firstOrNull()
            val nextSongs = remember(target.songs) { target.songs.drop(1).take(2) }
            if (current != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = contentAlpha },
                        contentAlignment = Alignment.Center
                    ) {
                        FmStackedCovers(
                            current = current,
                            nextSongs = nextSongs,
                            isActive = target.isActive,
                            coverSize = 228.dp,
                            peek = 18.dp,
                            radius = 10.dp,
                            onPlayOrToggle = onPlayOrToggle,
                            onSkipTo = onSkipTo
                        )
                    }
                    AnimatedContent(
                        targetState = current,
                        contentKey = { it.effectiveTrackId.canonical },
                        transitionSpec = { motion.fadeThrough() },
                        label = "fm_track_meta",
                        modifier = Modifier.graphicsLayer { alpha = contentAlpha }
                    ) { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.title,
                                color = DesktopColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                color = DesktopColors.TextGray,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FmClimaxProgressBar(
                        track = current,
                        isActive = target.isActive,
                        positionFlow = positionFlow,
                        durationFlow = durationFlow
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FmRoundIconButton(
                            icon = MelodiaIcons.Close,
                            description = S.player.core.dislikeActionDesc,
                            enabled = target.isActive,
                            onClick = onDislike
                        )
                        FmPrimaryPlayButton(
                            isPlaying = target.isActive && target.isPlaying,
                            isStarting = target.isStarting,
                            onClick = onPlayOrToggle,
                            modifier = Modifier.weight(1f).height(42.dp)
                        )
                        FmRoundIconButton(
                            icon = if (target.isActive && isLiked) MelodiaIcons.FavoriteFilled else MelodiaIcons.Favorite,
                            description = if (target.isActive && isLiked) S.player.core.unlikeActionDesc else S.player.core.likeActionDesc,
                            tint = if (target.isActive && isLiked) DesktopColors.AccentText else DesktopColors.TextPrimary,
                            enabled = target.isActive,
                            onClick = onToggleLike
                        )
                        FmRoundIconButton(
                            icon = MelodiaIcons.SkipNext,
                            description = S.player.core.nextDesc,
                            enabled = target.isActive,
                            onClick = onNext
                        )
                    }

                    PlatformContentSwitch(
                        targetState = nextSongs.firstOrNull(),
                        contentKey = { it?.effectiveTrackId?.canonical },
                        modifier = Modifier.fillMaxWidth()
                    ) { upNext ->
                        if (upNext != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(PlatformInnerRadius))
                                    .background(DesktopColors.Overlay.copy(alpha = 0.08f))
                                    .clickable { if (target.isActive) onSkipTo(1) else onPlayOrToggle() }
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Cover(upNext.coverUrl, 34.dp, shape = RoundedCornerShape(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = upNext.title,
                                        color = DesktopColors.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = S.home.fmUpNext,
                                        color = DesktopColors.TextGray,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = S.home.guessYouLikeSubtitle,
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    FmPrimaryPlayButton(
                        isPlaying = false,
                        isStarting = target.isStarting,
                        onClick = onPlayOrToggle,
                        modifier = Modifier.height(40.dp)
                    )
                }
            }
        }
    }
}

// 酷狗私人 FM 横条（窄屏置于每日推荐下方）与 QQ 猜你喜欢共用样式
@Composable
internal fun PlatformFmCompactBanner(
    title: String,
    subtitle: String,
    state: PlatformPersonalFmUiState,
    showModes: Boolean,
    onPlayOrToggle: () -> Unit,
    onNext: () -> Unit,
    onSkipTo: (Int) -> Unit,
    onSelectMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasModes = showModes && state.modes.isNotEmpty() && (state.isLoggedIn || state.songs.isNotEmpty())
    val contentAlpha by animateFloatAsState(
        targetValue = if (state.isSwitchingMode) SWITCHING_ALPHA else 1f,
        animationSpec = uiTween(FM_DIM_MS),
        label = "fm_banner_dim"
    )
    val motion = LocalUiMotion.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PlatformCardRadius))
            .background(DesktopColors.CardSurface.copy(alpha = 0.88f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasModes) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                FmModeTabs(
                    modes = state.modes,
                    selectedMode = state.selectedMode,
                    onSelectMode = onSelectMode
                )
            }
        }
        PlatformContentSwitch(
            targetState = state,
            contentKey = { it.songs.isNotEmpty() }
        ) { target ->
            val current = target.songs.firstOrNull()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPlayOrToggle),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.graphicsLayer { alpha = contentAlpha }) {
                    if (current != null) {
                        FmStackedCovers(
                            current = current,
                            nextSongs = target.songs.drop(1),
                            isActive = target.isActive,
                            coverSize = 48.dp,
                            peek = 9.dp,
                            radius = 6.dp,
                            onPlayOrToggle = onPlayOrToggle,
                            onSkipTo = onSkipTo
                        )
                    } else {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(DesktopColors.Accent.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                MelodiaIcons.Play,
                                contentDescription = title,
                                tint = DesktopColors.AccentText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                AnimatedContent(
                    targetState = current,
                    contentKey = { it?.effectiveTrackId?.canonical ?: "empty" },
                    transitionSpec = { motion.fadeThrough() },
                    label = "fm_banner_meta",
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = contentAlpha }
                ) { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = item?.title ?: title,
                            color = DesktopColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item?.artist ?: subtitle,
                            color = DesktopColors.TextGray,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (current != null) {
                    IconButton(
                        onClick = onNext,
                        enabled = target.isActive,
                        modifier = Modifier.alpha(if (target.isActive) 1f else DISABLED_ALPHA)
                    ) {
                        Icon(
                            MelodiaIcons.SkipNext,
                            contentDescription = S.player.core.nextDesc,
                            tint = DesktopColors.TextPrimary
                        )
                    }
                }
                val btnState = when {
                    target.isStarting -> FmPlayButtonState.LOADING
                    target.isActive && target.isPlaying -> FmPlayButtonState.PLAYING
                    else -> FmPlayButtonState.PAUSED
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(DesktopColors.Accent)
                        .clickable(enabled = !target.isStarting, onClick = onPlayOrToggle),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = btnState,
                        transitionSpec = { motion.crossfade(ICON_SWITCH_MS) },
                        label = "fm_banner_play_btn"
                    ) { stateValue ->
                        when (stateValue) {
                            FmPlayButtonState.LOADING -> CircularProgressIndicator(
                                color = DesktopColors.OnAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            FmPlayButtonState.PLAYING -> Icon(
                                MelodiaIcons.Pause,
                                contentDescription = S.playlist.pauseDesc,
                                tint = DesktopColors.OnAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            FmPlayButtonState.PAUSED -> Icon(
                                MelodiaIcons.Play,
                                contentDescription = S.playlist.playDesc,
                                tint = DesktopColors.OnAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FmModeTabs(
    modes: List<PersonalFmMode>,
    selectedMode: PersonalFmMode,
    onSelectMode: (PersonalFmMode) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        modes.forEach { mode ->
            PlatformTabHeading(
                text = S.home.fmModeName(mode),
                selected = mode == selectedMode,
                onClick = { onSelectMode(mode) },
                fontSize = 13.sp
            )
        }
    }
}

// 进度只在内部收集，避免整张卡片随播放位置每秒重组
@Composable
private fun FmClimaxProgressBar(
    track: QueueItem,
    isActive: Boolean,
    positionFlow: StateFlow<Long>?,
    durationFlow: StateFlow<Long>?
) {
    val playerPosition = if (isActive && positionFlow != null) {
        positionFlow.collectAsState().value
    } else {
        0L
    }
    val playerDuration = if (isActive && durationFlow != null) {
        durationFlow.collectAsState().value
    } else {
        0L
    }
    val totalMs = (if (isActive && playerDuration > 0L) playerDuration else track.durationMs).coerceAtLeast(0L)
    val playedMs = if (isActive) playerPosition.coerceIn(0L, totalMs.coerceAtLeast(1L)) else 0L
    val climaxStart = track.kugouMeta?.climaxStartMs
    val climaxEnd = track.kugouMeta?.climaxEndMs
    val hasValidClimax = totalMs > 0L && climaxStart != null && climaxEnd != null &&
        climaxStart >= 0L && climaxEnd > climaxStart && climaxEnd <= totalMs

    val trackColor = DesktopColors.Overlay.copy(alpha = 0.14f)
    val accentColor = DesktopColors.Accent
    val playedColor = DesktopColors.TextPrimary.copy(alpha = 0.8f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
            val h = size.height
            val r = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(color = trackColor, size = Size(size.width, h), cornerRadius = r)
            if (totalMs > 0L) {
                if (hasValidClimax) {
                    val startX = (climaxStart.toFloat() / totalMs.toFloat()) * size.width
                    val endX = (climaxEnd.toFloat() / totalMs.toFloat()) * size.width
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.55f),
                        topLeft = Offset(startX, 0f),
                        size = Size((endX - startX).coerceAtLeast(2f), h),
                        cornerRadius = r
                    )
                }
                val playedFraction = (playedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                if (playedFraction > 0f) {
                    drawRoundRect(
                        color = playedColor,
                        size = Size(size.width * playedFraction, h),
                        cornerRadius = r
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                NumericBadgeText(text = formatDuration(playedMs), color = DesktopColors.TextGray, fontSize = 11.sp)
                NumericBadgeText(text = formatDuration(totalMs), color = DesktopColors.TextGray, fontSize = 11.sp)
            }
            if (hasValidClimax) {
                val centerFraction = (climaxStart + climaxEnd) / 2f / totalMs
                NumericBadgeText(
                    text = S.home.fmClimaxRange(formatDuration(climaxStart), formatDuration(climaxEnd)),
                    color = DesktopColors.AccentText,
                    fontSize = 11.sp,
                    modifier = Modifier.centeredAt(centerFraction, sideInset = 34.dp)
                )
            }
        }
    }
}

// 中心对准指定比例处，两侧让开起止时间；卡片在固有高度布局里，不能用 BoxWithConstraints
private fun Modifier.centeredAt(fraction: Float, sideInset: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0))
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
    val inset = sideInset.roundToPx()
    val maxX = (width - inset - placeable.width).coerceAtLeast(inset)
    layout(width, placeable.height) {
        placeable.placeRelative((width * fraction - placeable.width / 2f).roundToInt().coerceIn(inset, maxX), 0)
    }
}

@Composable
private fun FmPrimaryPlayButton(
    isPlaying: Boolean,
    isStarting: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    val btnState = when {
        isStarting -> FmPlayButtonState.LOADING
        isPlaying -> FmPlayButtonState.PLAYING
        else -> FmPlayButtonState.PAUSED
    }
    Button(
        onClick = onClick,
        enabled = !isStarting,
        modifier = modifier,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DesktopColors.Accent,
            contentColor = DesktopColors.OnAccent,
            disabledContainerColor = DesktopColors.Accent.copy(alpha = 0.7f),
            disabledContentColor = DesktopColors.OnAccent
        )
    ) {
        AnimatedContent(
            targetState = btnState,
            transitionSpec = { motion.crossfade(ICON_SWITCH_MS) },
            label = "fm_primary_play_btn"
        ) { stateValue ->
            when (stateValue) {
                FmPlayButtonState.LOADING -> CircularProgressIndicator(
                    color = DesktopColors.OnAccent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                FmPlayButtonState.PLAYING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(MelodiaIcons.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(S.playlist.pauseDesc, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                FmPlayButtonState.PAUSED -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(MelodiaIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(S.playlist.playDesc, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

// 叠放封面：后两张在右侧依次露出 peek 宽，缩小并压暗
@Composable
private fun FmStackedCovers(
    current: QueueItem,
    nextSongs: List<QueueItem>,
    isActive: Boolean,
    coverSize: Dp,
    peek: Dp,
    radius: Dp,
    onPlayOrToggle: () -> Unit,
    onSkipTo: (Int) -> Unit
) {
    val motion = LocalUiMotion.current
    Box(Modifier.size(width = coverSize + peek * 2, height = coverSize)) {
        nextSongs.getOrNull(1)?.let { item ->
            FmBackCover(item, coverSize * 0.72f, radius, dimAlpha = 0.5f, Modifier.align(Alignment.CenterEnd)) {
                if (isActive) onSkipTo(2) else onPlayOrToggle()
            }
        }
        nextSongs.getOrNull(0)?.let { item ->
            FmBackCover(item, coverSize * 0.86f, radius, dimAlpha = 0.3f, Modifier.align(Alignment.CenterEnd).offset(x = -peek)) {
                if (isActive) onSkipTo(1) else onPlayOrToggle()
            }
        }
        AnimatedContent(
            targetState = current,
            contentKey = { it.effectiveTrackId.canonical },
            transitionSpec = { motion.crossfade() },
            label = "fm_main_cover"
        ) { item ->
            Cover(
                url = item.coverUrl,
                size = coverSize,
                shape = RoundedCornerShape(radius),
                modifier = Modifier.clickable(enabled = !isActive, onClick = onPlayOrToggle)
            )
        }
    }
}

@Composable
private fun FmBackCover(
    item: QueueItem,
    size: Dp,
    radius: Dp,
    dimAlpha: Float,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(modifier.size(size).clip(RoundedCornerShape(radius)).clickable(onClick = onClick)) {
        Cover(item.coverUrl, size, shape = RoundedCornerShape(radius))
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = dimAlpha)))
    }
}

@Composable
private fun FmRoundIconButton(
    icon: ImageVector,
    description: String,
    tint: Color = DesktopColors.TextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(CircleShape)
            .background(DesktopColors.Overlay.copy(alpha = 0.1f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(18.dp))
    }
}
