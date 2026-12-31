package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.border
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.player.PodcastSpeedPolicy
import com.lin0721.linmusic.core.ui.components.PlayPauseIcon
import com.lin0721.linmusic.core.ui.interaction.pressable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import com.lin0721.linmusic.core.plugin.ControlVariant
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.plugin.CONTROL_BUTTONS
import com.lin0721.linmusic.core.preferences.PlayerButton
import com.lin0721.linmusic.core.preferences.PlayerButtonLayout
import com.lin0721.linmusic.core.preferences.PlayerButtonLayoutConfig
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.ui.interaction.pressScale
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.TabColorDurationMs
import com.lin0721.linmusic.core.ui.theme.outlinedControls
import com.lin0721.linmusic.core.ui.theme.styledButtonShape
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Repeat
import com.lin0721.linmusic.core.ui.icons.RepeatOne
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.core.ui.icons.SkipNext
import com.lin0721.linmusic.core.ui.icons.SkipPrevious
import com.lin0721.linmusic.core.ui.icons.Delete
import com.lin0721.linmusic.core.ui.icons.Favorite
import com.lin0721.linmusic.core.ui.icons.FavoriteFilled
import com.lin0721.linmusic.core.ui.icons.Forward15
import com.lin0721.linmusic.core.ui.icons.Infinity
import com.lin0721.linmusic.core.ui.icons.Moon
import com.lin0721.linmusic.core.ui.icons.Replay15
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.icons.ThumbDown

// 主控件行：左槽位、上一曲、播放暂停、下一曲、右槽位
// FM 上下文下左槽位是「不喜欢」：随机和循环对一条无穷推荐流没有意义
@Composable
fun PlaybackControls(
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPlayNext: () -> Unit,
    onPlayPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    playMode: PlayMode,
    isRoaming: Boolean = false,
    onDisableRoaming: () -> Unit = {},
    isIntelligence: Boolean = false,
    onDisableIntelligence: () -> Unit = {},
    isPersonalFm: Boolean = false,
    onTrashFm: () -> Unit = {},
    // 播客固定为对称的快退 15 秒 / 快进 15 秒；倍速入口位于底部操作行
    showModeButtons: Boolean = true,
    playerButtonLayout: PlayerButtonLayoutConfig = PlayerButtonLayout.DEFAULT,
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {},
    isHeartModeAvailable: Boolean = true,
    onToggleIntelligence: () -> Unit = {},
    onSeekBack: () -> Unit = {},
    onSeekForward: () -> Unit = {},
    sleepTimerActive: Boolean = false,
    onSleepTimerClick: () -> Unit = {},
    onDislikeNotSupported: () -> Unit = {},
    // 已下达播放意图但还没真正出声（弱网缓冲）。没有这个提示，点下去界面一动不动，
    // 用户会以为按钮没响应（本地定制）
    isBuffering: Boolean = false,
    playButtonSize: Dp = PlayFabBaseSize,
    horizontalPadding: Dp = MelodiaSpacing.lg,
    accentTint: Color = MaterialTheme.colorScheme.primary
) {
    val resolvedButtons = remember(playerButtonLayout, isPersonalFm, showModeButtons) {
        PlayerButtonLayout.resolveControlButtons(
            buttons = CONTROL_BUTTONS,
            config = playerButtonLayout,
            isPersonalFm = isPersonalFm,
            isPodcast = !showModeButtons
        )
    }
    val prevIdx = resolvedButtons.indexOf("previous")
    val nextIdx = resolvedButtons.indexOf("next")
    val leftKey = if (prevIdx > 0) resolvedButtons[0] else null
    val rightKey = if (nextIdx >= 0 && nextIdx < resolvedButtons.lastIndex) resolvedButtons[nextIdx + 1] else null

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = MelodiaSpacing.xs)
    ) {
        val metrics = calculatePlaybackControlsMetrics(maxWidth + MelodiaSpacing.lg * 2)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leftKey != null) {
                if (!isPersonalFm && leftKey == PlayerButton.SHUFFLE.key && (isRoaming || isIntelligence)) {
                    MelodiaIconButton(
                        onClick = {
                            if (isRoaming) onDisableRoaming() else onDisableIntelligence()
                        },
                        modifier = Modifier
                            .offset(x = -metrics.slotOffset)
                            .size(metrics.slotSize)
                    ) {
                        Icon(
                            imageVector = if (isRoaming) MelodiaIcons.Infinity else MelodiaIcons.Sparkle,
                            contentDescription = null,
                            tint = MelodiaColors.TextPrimary,
                            modifier = Modifier.size(metrics.modeIconSize)
                        )
                    }
                } else {
                    PlayerSlotButton(
                        buttonKey = leftKey,
                        playMode = playMode,
                        onToggleShuffle = onToggleShuffle,
                        onToggleRepeat = onToggleRepeat,
                        isPersonalFm = isPersonalFm,
                        onTrashFm = onTrashFm,
                        isLiked = isLiked,
                        onToggleLike = onToggleLike,
                        isHeartModeActive = isIntelligence,
                        isHeartModeAvailable = isHeartModeAvailable,
                        onToggleIntelligence = onToggleIntelligence,
                        onSeekBack = onSeekBack,
                        onSeekForward = onSeekForward,
                        sleepTimerActive = sleepTimerActive,
                        onSleepTimerClick = onSleepTimerClick,
                        onDislikeNotSupported = onDislikeNotSupported,
                        iconSize = metrics.modeIconSize,
                        accentTint = accentTint,
                        modifier = Modifier
                            .offset(x = -metrics.slotOffset)
                            .size(metrics.slotSize)
                    )
                }
            } else {
                Spacer(Modifier.size(metrics.slotSize))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(metrics.transportGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val outlined = outlinedControls
                val transportModifier = Modifier
                    .size(metrics.transportButtonSize)
                    .then(if (outlined) Modifier.border(1.dp, MelodiaColors.Outline, CircleShape) else Modifier)
                MelodiaIconButton(
                    onClick = onPlayPrevious,
                    enabled = !isPersonalFm,
                    style = MelodiaPress.Transport,
                    modifier = transportModifier
                ) {
                    Icon(
                        MelodiaIcons.SkipPrevious,
                        contentDescription = null,
                        tint = if (isPersonalFm) MelodiaColors.TextSecondary.copy(alpha = 0.35f) else MelodiaColors.TextPrimary,
                        modifier = Modifier.size(metrics.transportIconSize)
                    )
                }
                // 缓冲环是本地定制：有播放意图但还没出声时在按钮外圈转
                PlayPauseFab(
                    isPlaying = isPlaying,
                    onTogglePlay = onTogglePlay,
                    scale = metrics.scale,
                    isBuffering = isBuffering,
                    baseSize = playButtonSize
                )
                MelodiaIconButton(onClick = onPlayNext, style = MelodiaPress.Transport, modifier = transportModifier) {
                    Icon(
                        MelodiaIcons.SkipNext,
                        contentDescription = null,
                        tint = MelodiaColors.TextPrimary,
                        modifier = Modifier.size(metrics.transportIconSize)
                    )
                }
            }

            if (rightKey != null) {
                PlayerSlotButton(
                    buttonKey = rightKey,
                    playMode = playMode,
                    onToggleShuffle = onToggleShuffle,
                    onToggleRepeat = onToggleRepeat,
                    isPersonalFm = isPersonalFm,
                    onTrashFm = onTrashFm,
                    isLiked = isLiked,
                    onToggleLike = onToggleLike,
                    isHeartModeActive = isIntelligence,
                    isHeartModeAvailable = isHeartModeAvailable,
                    onToggleIntelligence = onToggleIntelligence,
                    onSeekBack = onSeekBack,
                    onSeekForward = onSeekForward,
                    sleepTimerActive = sleepTimerActive,
                    onSleepTimerClick = onSleepTimerClick,
                    onDislikeNotSupported = onDislikeNotSupported,
                    iconSize = metrics.modeIconSize,
                    accentTint = accentTint,
                    modifier = Modifier
                        .offset(x = metrics.slotOffset)
                        .size(metrics.slotSize)
                )
            } else {
                Spacer(Modifier.size(metrics.slotSize))
            }
        }
    }
}

// 播控行可自定义槽位按钮的统一渲染
@Composable
internal fun PlayerSlotButton(
    buttonKey: String,
    playMode: PlayMode,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    isPersonalFm: Boolean,
    onTrashFm: () -> Unit,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    isHeartModeActive: Boolean,
    isHeartModeAvailable: Boolean,
    onToggleIntelligence: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    sleepTimerActive: Boolean,
    onSleepTimerClick: () -> Unit,
    onDislikeNotSupported: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 28.dp,
    activeTint: Color = MelodiaColors.TextPrimary,
    inactiveTint: Color = MelodiaColors.TextSecondary,
    accentTint: Color = MaterialTheme.colorScheme.primary
) {
    val coreStrings = S.player.core
    when (buttonKey) {
        PlayerButton.SHUFFLE.key -> MelodiaIconButton(onClick = onToggleShuffle, modifier = modifier) {
            Icon(
                MelodiaIcons.Shuffle,
                contentDescription = coreStrings.shuffleDesc,
                tint = if (playMode == PlayMode.SHUFFLE) activeTint else inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.REPEAT.key -> MelodiaIconButton(onClick = onToggleRepeat, modifier = modifier) {
            Icon(
                if (playMode == PlayMode.SINGLE_LOOP) MelodiaIcons.RepeatOne else MelodiaIcons.Repeat,
                contentDescription = coreStrings.repeatDesc,
                tint = if (playMode == PlayMode.SINGLE_LOOP) activeTint else inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.PLAY_MODE.key -> MelodiaIconButton(
            onClick = if (playMode == PlayMode.LIST_LOOP) onToggleRepeat else onToggleShuffle,
            modifier = modifier
        ) {
            Icon(
                when (playMode) {
                    PlayMode.LIST_LOOP -> MelodiaIcons.Repeat
                    PlayMode.SINGLE_LOOP -> MelodiaIcons.RepeatOne
                    PlayMode.SHUFFLE -> MelodiaIcons.Shuffle
                },
                contentDescription = coreStrings.playModeLabel(playMode),
                tint = activeTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.HEART_MODE.key -> {
            val motion = LocalUiMotion.current
            val targetTint = when {
                isHeartModeActive -> accentTint
                !isHeartModeAvailable -> inactiveTint.copy(alpha = 0.35f)
                else -> inactiveTint
            }
            val animatedTint by animateColorAsState(
                targetValue = targetTint,
                animationSpec = uiTween(200),
                label = "heartModeTint"
            )
            val heartScale = remember { Animatable(1f) }
            var hasInitialized by remember { mutableStateOf(false) }
            LaunchedEffect(isHeartModeActive) {
                if (!hasInitialized) {
                    hasInitialized = true
                    return@LaunchedEffect
                }
                if (motion.enabled) {
                    heartScale.snapTo(0.85f)
                    heartScale.animateTo(1f, motion.tween(200))
                } else {
                    heartScale.snapTo(1f)
                }
            }
            MelodiaIconButton(onClick = onToggleIntelligence, modifier = modifier) {
                Icon(
                    MelodiaIcons.Sparkle,
                    contentDescription = coreStrings.heartModeDesc,
                    tint = animatedTint,
                    modifier = Modifier
                        .size(iconSize)
                        .graphicsLayer {
                            scaleX = heartScale.value
                            scaleY = heartScale.value
                        }
                )
            }
        }
        PlayerButton.LIKE.key -> MelodiaIconButton(onClick = onToggleLike, modifier = modifier) {
            Icon(
                if (isLiked) MelodiaIcons.FavoriteFilled else MelodiaIcons.Favorite,
                contentDescription = if (isLiked) coreStrings.unlikeActionDesc else coreStrings.likeActionDesc,
                tint = if (isLiked) accentTint else inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.DISLIKE.key -> MelodiaIconButton(
            onClick = { if (isPersonalFm) onTrashFm() else onDislikeNotSupported() },
            modifier = modifier
        ) {
            Icon(
                if (isPersonalFm) MelodiaIcons.Delete else MelodiaIcons.ThumbDown,
                contentDescription = coreStrings.dislikeActionDesc,
                tint = if (isPersonalFm) inactiveTint else inactiveTint.copy(alpha = 0.65f),
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.SEEK_BACK.key -> MelodiaIconButton(onClick = onSeekBack, modifier = modifier) {
            Icon(
                MelodiaIcons.Replay15,
                contentDescription = coreStrings.seekBack15Desc,
                tint = inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.SEEK_FORWARD.key -> MelodiaIconButton(onClick = onSeekForward, modifier = modifier) {
            Icon(
                MelodiaIcons.Forward15,
                contentDescription = coreStrings.seekForward15Desc,
                tint = inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
        PlayerButton.SLEEP_TIMER.key -> MelodiaIconButton(onClick = onSleepTimerClick, modifier = modifier) {
            Icon(
                MelodiaIcons.Moon,
                contentDescription = coreStrings.sleepTimerDesc,
                tint = if (sleepTimerActive) accentTint else inactiveTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

// 大播放键：按下变淡，松手或点击后恢复
@Composable
internal fun PlayPauseFab(
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    scale: Float = 1f,
    outlined: Boolean = outlinedControls,
    isBuffering: Boolean = false,
    baseSize: Dp = 72.dp
) {
    val motion = LocalUiMotion.current
    val playInteraction = remember { MutableInteractionSource() }
    val isPressed by playInteraction.collectIsPressedAsState()
    val buttonAlpha = remember { Animatable(1f) }
    var clickTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            buttonAlpha.animateTo(0.70f, motion.tween(durationMillis = 80))
        } else if (clickTrigger == 0) {
            buttonAlpha.animateTo(1f, motion.tween(durationMillis = 200, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(clickTrigger) {
        if (clickTrigger > 0) {
            buttonAlpha.snapTo(0.70f)
            buttonAlpha.animateTo(1f, motion.tween(durationMillis = 220, easing = FastOutSlowInEasing))
        }
    }

    Box(contentAlignment = Alignment.Center) {
        val iconRatio = 42f / 72f
        FloatingActionButton(
            onClick = {
                clickTrigger++
                onTogglePlay()
            },
            containerColor = if (outlined) Color.Transparent else MelodiaColors.TextPrimary,
            shape = styledButtonShape(CircleShape),
            elevation = if (outlined) FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp) else FloatingActionButtonDefaults.elevation(),
            interactionSource = playInteraction,
            modifier = Modifier
                .size(baseSize * scale)
                .then(if (outlined) Modifier.border(2.dp, MelodiaColors.TextPrimary, styledButtonShape(CircleShape)) else Modifier)
                .graphicsLayer {
                    alpha = buttonAlpha.value
                }
        ) {
            PlayPauseIcon(isPlaying, if (outlined) MelodiaColors.TextPrimary else MelodiaColors.InverseText, size = baseSize * iconRatio * scale)
        }
        // 外圈转环而不是替换图标：按钮上的暂停图标已经表示"要播了"，
        // 这里补的是"还在等数据"这一层信息，两者不冲突
        if (isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(baseSize * (84f / 72f) * scale),
                color = MelodiaColors.TextPrimary.copy(alpha = 0.55f),
                strokeWidth = 2.dp,
                trackColor = Color.Transparent
            )
        }
    }
}

// 插件布局用的控制行：按给定按钮与顺序排布，播客不显示模式类按钮
@Composable
fun PlaybackControlRow(
    buttons: List<String>,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPlayNext: () -> Unit,
    onPlayPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    playMode: PlayMode,
    showModeButtons: Boolean,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    variant: ControlVariant = ControlVariant.DEFAULT,
    isPersonalFm: Boolean = false,
    onTrashFm: () -> Unit = {},
    playerButtonLayout: PlayerButtonLayoutConfig = PlayerButtonLayout.DEFAULT,
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {},
    isHeartModeActive: Boolean = false,
    isHeartModeAvailable: Boolean = true,
    onToggleIntelligence: () -> Unit = {},
    onSeekBack: () -> Unit = {},
    onSeekForward: () -> Unit = {},
    sleepTimerActive: Boolean = false,
    onSleepTimerClick: () -> Unit = {},
    onDislikeNotSupported: () -> Unit = {}
) {
    val outlined = variant == ControlVariant.OUTLINED || (variant == ControlVariant.DEFAULT && outlinedControls)
    val transportOutline = if (outlined) Modifier.border(1.dp, MelodiaColors.Outline, CircleShape) else Modifier
    val resolvedButtons = remember(buttons, playerButtonLayout, isPersonalFm, showModeButtons) {
        PlayerButtonLayout.resolveControlButtons(
            buttons = buttons,
            config = playerButtonLayout,
            isPersonalFm = isPersonalFm,
            isPodcast = !showModeButtons
        )
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp * scale),
        verticalAlignment = Alignment.CenterVertically
    ) {
        resolvedButtons.forEach { button ->
            when (button) {
                "previous" -> MelodiaIconButton(
                    onClick = onPlayPrevious,
                    enabled = !isPersonalFm,
                    style = MelodiaPress.Transport,
                    modifier = transportOutline
                ) {
                    Icon(
                        MelodiaIcons.SkipPrevious,
                        contentDescription = S.player.core.previousDesc,
                        tint = if (isPersonalFm) MelodiaColors.TextSecondary.copy(alpha = 0.35f) else MelodiaColors.TextPrimary,
                        modifier = Modifier.size(46.dp * scale)
                    )
                }
                // plain：播放键与切歌键同样是无底色图标
                "playPause" -> if (variant == ControlVariant.PLAIN) {
                    MelodiaIconButton(onClick = onTogglePlay, style = MelodiaPress.Transport) {
                        PlayPauseIcon(isPlaying, MelodiaColors.TextPrimary, size = 46.dp * scale)
                    }
                } else {
                    PlayPauseFab(isPlaying, onTogglePlay, scale, outlined)
                }
                "next" -> MelodiaIconButton(onClick = onPlayNext, style = MelodiaPress.Transport, modifier = transportOutline) {
                    Icon(MelodiaIcons.SkipNext, contentDescription = S.player.core.nextDesc, tint = MelodiaColors.TextPrimary, modifier = Modifier.size(46.dp * scale))
                }
                else -> PlayerSlotButton(
                    buttonKey = button,
                    playMode = playMode,
                    onToggleShuffle = onToggleShuffle,
                    onToggleRepeat = onToggleRepeat,
                    isPersonalFm = isPersonalFm,
                    onTrashFm = onTrashFm,
                    isLiked = isLiked,
                    onToggleLike = onToggleLike,
                    isHeartModeActive = isHeartModeActive,
                    isHeartModeAvailable = isHeartModeAvailable,
                    onToggleIntelligence = onToggleIntelligence,
                    onSeekBack = onSeekBack,
                    onSeekForward = onSeekForward,
                    sleepTimerActive = sleepTimerActive,
                    onSleepTimerClick = onSleepTimerClick,
                    onDislikeNotSupported = onDislikeNotSupported,
                    iconSize = 28.dp * scale
                )
            }
        }
    }
}

private val TransportBaseGap = 28.dp
private val TransportMinGap = 8.dp
private val SlotButtonBaseSize = 40.dp
private val TransportButtonBaseSize = 40.dp
private val TransportIconBaseSize = 46.dp
private val ModeIconBaseSize = 28.dp
private val PlayFabBaseSize = 72.dp
private val SlotHorizontalOffset = 10.dp
private const val MinControlScale = 0.6f

internal data class PlaybackControlsMetrics(
    val scale: Float,
    val transportGap: Dp,
    val slotSize: Dp,
    val transportButtonSize: Dp,
    val transportIconSize: Dp,
    val modeIconSize: Dp,
    val slotOffset: Dp
)

// 宽度不足时优先收窄中间间距，极窄场景再整体等比缩放，避免压扁下一曲或挤掉右槽位
internal fun calculatePlaybackControlsMetrics(containerWidth: Dp): PlaybackControlsMetrics {
    val innerWidth = (containerWidth - MelodiaSpacing.lg * 2).coerceAtLeast(0.dp)
    val baseButtonsWidth = SlotButtonBaseSize * 2 + TransportButtonBaseSize * 2 + PlayFabBaseSize
    val minUnscaledInnerWidth = baseButtonsWidth + TransportMinGap * 2
    val scale: Float
    val transportGap: Dp
    if (innerWidth >= minUnscaledInnerWidth) {
        scale = 1f
        transportGap = ((innerWidth - baseButtonsWidth) / 2f).coerceIn(TransportMinGap, TransportBaseGap)
    } else {
        scale = (innerWidth / minUnscaledInnerWidth).coerceIn(MinControlScale, 1f)
        transportGap = TransportMinGap * scale
    }
    return PlaybackControlsMetrics(
        scale = scale,
        transportGap = transportGap,
        slotSize = SlotButtonBaseSize * scale,
        transportButtonSize = TransportButtonBaseSize * scale,
        transportIconSize = TransportIconBaseSize * scale,
        modeIconSize = ModeIconBaseSize * scale,
        slotOffset = SlotHorizontalOffset * scale
    )
}

// 播客倍速：与音质标签同为纯文字，调过速才用强调色；点击区与旁边的图标按钮同高
@Composable
fun PodcastSpeedButton(
    speed: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentTint: Color = MaterialTheme.colorScheme.primary
) {
    val active = PodcastSpeedPolicy.toTenth(speed) != PodcastSpeedPolicy.DEFAULT_TENTH
    val color by animateColorAsState(
        targetValue = if (active) accentTint else MelodiaColors.TextSecondary,
        animationSpec = uiTween(TabColorDurationMs),
        label = "podcast_speed_color"
    )
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .pressable(MelodiaPress.Pill, shape = CircleShape, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = PodcastSpeedPolicy.format(speed),
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}
