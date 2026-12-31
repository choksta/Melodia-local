package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.TabColorDurationMs
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

// 酷狗私人 FM 通栏区块（手机与平板竖屏使用）
@Composable
internal fun KugouFmSection(
    state: PlatformPersonalFmUiState,
    onPlayOrToggle: () -> Unit,
    onNext: () -> Unit,
    onSkipTo: (Int) -> Unit,
    onSelectMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    val motion = LocalUiMotion.current
    val controlsEnabled = state.isActive
    val contentAlpha by animateFloatAsState(
        targetValue = if (state.isSwitchingMode) 0.45f else 1f,
        animationSpec = uiTween(HomeFmDimMs),
        label = "kugou_fm_compact_dim"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = h.personalFmTitle,
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            if (state.isLoggedIn && state.modes.isNotEmpty()) {
                FmModeTabRow(
                    modes = state.modes,
                    selectedMode = state.selectedMode,
                    onSelectMode = onSelectMode
                )
            }
        }

        PlatformContentSwitch(
            targetState = state.songs,
            contentKey = { it.isEmpty() },
            modifier = Modifier.fillMaxWidth()
        ) { songs ->
            val currentSong = songs.firstOrNull()
            if (currentSong == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onPlayOrToggle),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = h.guessYouLikeSubtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FmPlayCircleButton(
                        isPlaying = false,
                        isStarting = state.isStarting,
                        contentDescription = S.explore.newWorks.playDesc,
                        onClick = onPlayOrToggle,
                        size = 42.dp,
                        iconSize = 20.dp
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AnimatedContent(
                        targetState = songs,
                        contentKey = { list -> list.joinToString("|") { it.effectiveTrackId.canonical } },
                        transitionSpec = { motion.crossfade() },
                        label = "kugou_fm_compact_covers",
                        modifier = Modifier.graphicsLayer { alpha = contentAlpha }
                    ) { list ->
                        StackedCovers(
                            coverUrls = list.map { it.coverUrl },
                            primarySize = 56.dp,
                            isActive = state.isActive,
                            onPrimaryClick = onPlayOrToggle,
                            onBackCoverClick = { offset -> if (state.isActive) onSkipTo(offset) else onPlayOrToggle() }
                        )
                    }
                    AnimatedContent(
                        targetState = currentSong,
                        contentKey = { it.effectiveTrackId.canonical },
                        transitionSpec = { motion.fadeThrough() },
                        label = "kugou_fm_compact_info",
                        modifier = Modifier.weight(1f).graphicsLayer { alpha = contentAlpha }
                    ) { song ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = song.title.ifBlank { h.personalFmTitle },
                                color = MelodiaColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (song.artist.isNotBlank()) {
                                Text(
                                    text = song.artist,
                                    color = MelodiaColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .alpha(if (controlsEnabled) 1f else 0.38f)
                            .then(
                                if (controlsEnabled) {
                                    Modifier.pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onNext)
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.SkipNext,
                            contentDescription = S.player.core.nextDesc,
                            tint = MelodiaColors.TextPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    FmPlayCircleButton(
                        isPlaying = state.isActive && state.isPlaying,
                        isStarting = state.isStarting,
                        contentDescription = if (state.isActive && state.isPlaying) S.explore.newWorks.pauseDesc else S.explore.newWorks.playDesc,
                        onClick = onPlayOrToggle,
                        size = 42.dp,
                        iconSize = 20.dp
                    )
                }
            }
        }
    }
}

// 酷狗私人 FM 竖卡（平板横屏右侧 300dp）
@Composable
internal fun KugouFmVerticalCard(
    state: PlatformPersonalFmUiState,
    isLiked: Boolean,
    positionFlow: StateFlow<Long>,
    durationFlow: StateFlow<Long>,
    onPlayOrToggle: () -> Unit,
    onDislike: () -> Unit,
    onToggleLike: () -> Unit,
    onNext: () -> Unit,
    onSkipTo: (Int) -> Unit,
    onSelectMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    val motion = LocalUiMotion.current
    val cardBg = MelodiaColors.Overlay.copy(alpha = 0.08f)
    val controlsEnabled = state.isActive
    val contentAlpha by animateFloatAsState(
        targetValue = if (state.isSwitchingMode) 0.45f else 1f,
        animationSpec = uiTween(HomeFmDimMs),
        label = "kugou_fm_vertical_dim"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(cardBg)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = h.personalFmTitle,
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            if (state.isLoggedIn && state.modes.isNotEmpty()) {
                FmModeTabRow(
                    modes = state.modes,
                    selectedMode = state.selectedMode,
                    onSelectMode = onSelectMode
                )
            }
        }

        PlatformContentSwitch(
            targetState = state.songs,
            contentKey = { it.isEmpty() },
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) { songs ->
            val currentSong = songs.firstOrNull()
            if (currentSong == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = h.guessYouLikeSubtitle,
                            color = MelodiaColors.TextSecondary,
                            fontSize = 13.5.sp
                        )
                        FmPlayCircleButton(
                            isPlaying = false,
                            isStarting = state.isStarting,
                            contentDescription = h.personalFmTitle,
                            onClick = onPlayOrToggle,
                            size = 52.dp,
                            iconSize = 24.dp
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AnimatedContent(
                        targetState = songs,
                        contentKey = { list -> list.joinToString("|") { it.effectiveTrackId.canonical } },
                        transitionSpec = { motion.crossfade() },
                        label = "kugou_fm_vertical_covers",
                        modifier = Modifier.graphicsLayer { alpha = contentAlpha }
                    ) { list ->
                        StackedVerticalCovers(
                            coverUrls = list.map { it.coverUrl },
                            isActive = state.isActive,
                            onPrimaryClick = onPlayOrToggle,
                            onBackCoverClick = { offset -> if (state.isActive) onSkipTo(offset) else onPlayOrToggle() }
                        )
                    }
                    AnimatedContent(
                        targetState = currentSong,
                        contentKey = { it.effectiveTrackId.canonical },
                        transitionSpec = { motion.fadeThrough() },
                        label = "kugou_fm_vertical_info",
                        modifier = Modifier.graphicsLayer { alpha = contentAlpha }
                    ) { song ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = song.title.ifBlank { h.personalFmTitle },
                                color = MelodiaColors.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (song.artist.isNotBlank()) {
                                Text(
                                    text = song.artist,
                                    color = MelodiaColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 进度收集隔离在单独组件内，避免整张卡片每秒重组
                    FmClimaxProgressBar(
                        song = currentSong,
                        isActive = state.isActive,
                        positionFlow = positionFlow,
                        durationFlow = durationFlow
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FmSecondaryIconButton(
                            icon = MelodiaIcons.Close,
                            contentDescription = S.player.core.dislikeActionDesc,
                            enabled = controlsEnabled,
                            onClick = onDislike
                        )
                        val buttonState = when {
                            state.isStarting -> 0
                            state.isActive && state.isPlaying -> 1
                            else -> 2
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .pressable(MelodiaPress.Pill, shape = RoundedCornerShape(20.dp), role = Role.Button, onClick = onPlayOrToggle)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MelodiaColors.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = buttonState,
                                transitionSpec = { motion.crossfade(HomeIconSwitchMs) },
                                label = "kugou_fm_vertical_play_btn"
                            ) { mode ->
                                if (mode == 0) {
                                    CircularProgressIndicator(
                                        color = MelodiaColors.OnAccent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (mode == 1) MelodiaIcons.Pause else MelodiaIcons.Play,
                                            contentDescription = null,
                                            tint = MelodiaColors.OnAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (mode == 1) S.explore.newWorks.pauseDesc else S.explore.newWorks.playDesc,
                                            color = MelodiaColors.OnAccent,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        FmSecondaryIconButton(
                            icon = if (isLiked && controlsEnabled) MelodiaIcons.FavoriteFilled else MelodiaIcons.Favorite,
                            tint = if (isLiked && controlsEnabled) MelodiaColors.Accent else MelodiaColors.TextPrimary,
                            contentDescription = if (isLiked) S.player.core.unlikeActionDesc else S.player.core.likeActionDesc,
                            enabled = controlsEnabled,
                            onClick = onToggleLike
                        )
                        FmSecondaryIconButton(
                            icon = MelodiaIcons.SkipNext,
                            contentDescription = S.player.core.nextDesc,
                            enabled = controlsEnabled,
                            onClick = onNext
                        )
                    }

                    PlatformContentSwitch(
                        targetState = songs.getOrNull(1),
                        contentKey = { it?.effectiveTrackId?.canonical },
                        modifier = Modifier.fillMaxWidth()
                    ) { nextSong ->
                        if (nextSong != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MelodiaColors.Overlay.copy(alpha = 0.08f))
                                    .clickable { if (state.isActive) onSkipTo(1) else onPlayOrToggle() }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PlatformCoverImage(
                                    url = nextSong.coverUrl,
                                    contentDescription = nextSong.title,
                                    modifier = Modifier.size(36.dp),
                                    cornerRadius = 6.dp,
                                    sizeParam = "200y200"
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = nextSong.title,
                                        color = MelodiaColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = h.fmUpNext,
                                        color = MelodiaColors.TextSecondary,
                                        fontSize = 11.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FmModeTabRow(
    modes: List<PersonalFmMode>,
    selectedMode: PersonalFmMode,
    onSelectMode: (PersonalFmMode) -> Unit
) {
    val h = S.home
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        modes.forEach { mode ->
            val selected = mode == selectedMode
            val textColor by animateColorAsState(
                targetValue = if (selected) MelodiaColors.TextPrimary else MelodiaColors.TextSecondary,
                animationSpec = uiTween(TabColorDurationMs),
                label = "fm_mode_tab_color"
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clickable(role = Role.Tab) { onSelectMode(mode) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = h.fmModeName(mode),
                    color = textColor,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FmClimaxProgressBar(
    song: QueueItem,
    isActive: Boolean,
    positionFlow: StateFlow<Long>,
    durationFlow: StateFlow<Long>
) {
    val positionMs by positionFlow.collectAsStateWithLifecycle()
    val playerDurationMs by durationFlow.collectAsStateWithLifecycle()
    val totalMs = if (isActive && playerDurationMs > 0L) playerDurationMs else song.durationMs
    val currentMs = if (isActive) positionMs.coerceIn(0L, totalMs.coerceAtLeast(0L)) else 0L
    val climaxStartMs = song.kugouMeta?.climaxStartMs
    val climaxEndMs = song.kugouMeta?.climaxEndMs
    val hasValidClimax = climaxStartMs != null && climaxEndMs != null &&
        totalMs > 0L && climaxStartMs >= 0L && climaxEndMs > climaxStartMs && climaxEndMs <= totalMs
    val progressFraction = if (totalMs > 0L) (currentMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f

    val railColor = MelodiaColors.Overlay.copy(alpha = 0.14f)
    val climaxColor = MelodiaColors.Accent.copy(alpha = 0.55f)
    val playedColor = MelodiaColors.TextPrimary

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(railColor, cornerRadius = radius)
            if (hasValidClimax) {
                val startX = size.width * climaxStartMs / totalMs
                val endX = size.width * climaxEndMs / totalMs
                drawRoundRect(climaxColor, topLeft = Offset(startX, 0f), size = Size(endX - startX, size.height), cornerRadius = radius)
            }
            if (progressFraction > 0f) {
                drawRoundRect(playedColor, size = Size(size.width * progressFraction, size.height), cornerRadius = radius)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Text(
                text = formatDuration(currentMs),
                color = MelodiaColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            if (hasValidClimax) {
                Text(
                    text = S.home.fmClimaxRange(formatDuration(climaxStartMs), formatDuration(climaxEndMs)),
                    color = MelodiaColors.AccentText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.centeredAt((climaxStartMs + climaxEndMs) / 2f / totalMs, sideInset = 34.dp)
                )
            }
            Text(
                text = formatDuration(totalMs),
                color = MelodiaColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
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
private fun FmPlayCircleButton(
    isPlaying: Boolean,
    isStarting: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp
) {
    val motion = LocalUiMotion.current
    val buttonState = when {
        isStarting -> 0
        isPlaying -> 1
        else -> 2
    }
    Box(
        modifier = Modifier
            .size(size)
            .pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onClick)
            .clip(CircleShape)
            .background(MelodiaColors.Accent),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = buttonState,
            transitionSpec = { motion.crossfade(HomeIconSwitchMs) },
            label = "fm_play_circle_state"
        ) { mode ->
            if (mode == 0) {
                CircularProgressIndicator(
                    color = MelodiaColors.OnAccent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(iconSize)
                )
            } else {
                Icon(
                    imageVector = if (mode == 1) MelodiaIcons.Pause else MelodiaIcons.Play,
                    contentDescription = contentDescription,
                    tint = MelodiaColors.OnAccent,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

@Composable
private fun FmSecondaryIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: Color = MelodiaColors.TextPrimary
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .then(
                if (enabled) {
                    Modifier.pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .clip(CircleShape)
            .background(MelodiaColors.Overlay.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

// 叠放封面：后两张在右侧露出、依次缩小并盖暗层，不旋转、不半透明
@Composable
private fun StackedCovers(
    coverUrls: List<String>,
    primarySize: Dp,
    isActive: Boolean,
    onPrimaryClick: () -> Unit,
    onBackCoverClick: (Int) -> Unit
) {
    val shown = coverUrls.take(3)
    Box(modifier = Modifier.width(primarySize + 24.dp).height(primarySize)) {
        if (shown.size > 2) {
            DimmedCoverLayer(
                url = shown[2],
                dimAlpha = 0.45f,
                cornerRadius = 8.dp,
                onClick = { onBackCoverClick(2) },
                modifier = Modifier
                    .size(primarySize - 12.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = 30.dp)
                    .zIndex(0f)
            )
        }
        if (shown.size > 1) {
            DimmedCoverLayer(
                url = shown[1],
                dimAlpha = 0.25f,
                cornerRadius = 8.dp,
                onClick = { onBackCoverClick(1) },
                modifier = Modifier
                    .size(primarySize - 6.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = 16.dp)
                    .zIndex(1f)
            )
        }
        PlatformCoverImage(
            url = shown.firstOrNull().orEmpty(),
            contentDescription = null,
            modifier = Modifier
                .size(primarySize)
                .align(Alignment.CenterStart)
                .zIndex(2f)
                .then(if (!isActive) Modifier.clickable(onClick = onPrimaryClick) else Modifier),
            cornerRadius = 8.dp,
            sizeParam = "200y200"
        )
    }
}

@Composable
private fun StackedVerticalCovers(
    coverUrls: List<String>,
    isActive: Boolean,
    onPrimaryClick: () -> Unit,
    onBackCoverClick: (Int) -> Unit
) {
    val shown = coverUrls.take(3)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.18f)
    ) {
        if (shown.size > 2) {
            DimmedCoverLayer(
                url = shown[2],
                dimAlpha = 0.45f,
                cornerRadius = 12.dp,
                onClick = { onBackCoverClick(2) },
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .aspectRatio(1f)
                    .align(Alignment.CenterEnd)
                    .zIndex(0f)
            )
        }
        if (shown.size > 1) {
            DimmedCoverLayer(
                url = shown[1],
                dimAlpha = 0.25f,
                cornerRadius = 12.dp,
                onClick = { onBackCoverClick(1) },
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .aspectRatio(1f)
                    .align(Alignment.CenterEnd)
                    .offset(x = (-18).dp)
                    .zIndex(1f)
            )
        }
        PlatformCoverImage(
            url = shown.firstOrNull().orEmpty(),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f)
                .align(Alignment.CenterStart)
                .zIndex(2f)
                .then(if (!isActive) Modifier.clickable(onClick = onPrimaryClick) else Modifier),
            cornerRadius = 12.dp,
            sizeParam = "400y400"
        )
    }
}

@Composable
private fun DimmedCoverLayer(
    url: String,
    dimAlpha: Float,
    cornerRadius: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .clickable(onClick = onClick)
    ) {
        PlatformCoverImage(
            url = url,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = cornerRadius,
            sizeParam = "300y300"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dimAlpha))
        )
    }
}

// QQ「猜你喜欢」横条
@Composable
internal fun QqGuessYouLikeBar(
    state: PlatformPersonalFmUiState,
    fallbackCoverUrls: List<String>,
    onPlayOrToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    val coverUrls = state.songs.map { it.coverUrl }.filter { it.isNotBlank() }.ifEmpty { fallbackCoverUrls }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.Overlay.copy(alpha = 0.08f))
            .clickable(onClick = onPlayOrToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (coverUrls.isNotEmpty()) {
            Box(modifier = Modifier.width(68.dp).height(42.dp)) {
                coverUrls.take(3).forEachIndexed { index, url ->
                    PlatformCoverImage(
                        url = url,
                        contentDescription = null,
                        modifier = Modifier
                            .size(40.dp)
                            .offset(x = (index * 14).dp)
                            .zIndex((3 - index).toFloat()),
                        cornerRadius = 20.dp,
                        sizeParam = "200y200"
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = h.guessYouLikeTitle,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = h.guessYouLikeSubtitle,
                color = MelodiaColors.TextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        FmPlayCircleButton(
            isPlaying = state.isActive && state.isPlaying,
            isStarting = state.isStarting,
            contentDescription = if (state.isActive && state.isPlaying) S.explore.newWorks.pauseDesc else S.explore.newWorks.playDesc,
            onClick = onPlayOrToggle,
            size = 40.dp,
            iconSize = 20.dp
        )
    }
}
