package com.lin0721.linmusic.feature.player.ui

import android.media.AudioDeviceInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.lin0721.linmusic.core.player.PodcastSpeedPolicy
import com.lin0721.linmusic.core.preferences.PlayerButtonLayout
import com.lin0721.linmusic.core.preferences.PlayerButtonLayoutConfig
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Queue
import com.lin0721.linmusic.core.ui.icons.Computer
import com.lin0721.linmusic.core.ui.icons.Devices
import com.lin0721.linmusic.core.ui.icons.Subtitles
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.icons.Share
import com.lin0721.linmusic.core.ui.icons.Comment
import com.lin0721.linmusic.core.ui.icons.Moon
import com.lin0721.linmusic.core.ui.icons.Tune

// 插件布局用的操作行：按给定按钮与顺序排布
@Composable
fun PlayerActionRow(
    buttons: List<String>,
    onOutputDeviceClick: () -> Unit,
    onQueueClick: () -> Unit,
    onShareClick: () -> Unit,
    onMoreClick: () -> Unit,
    connectedDevice: AudioDeviceInfo?,
    qualityLabel: String?,
    modifier: Modifier = Modifier,
    remoteDeviceName: String? = null,
    onQualityClick: (() -> Unit)? = null,
    onSleepTimerClick: () -> Unit = {},
    sleepTimerActive: Boolean = false,
    onCommentsClick: () -> Unit = {},
    onLyricsClick: () -> Unit = {},
    onLyricsSettingsClick: () -> Unit = {},
    playerButtonLayout: PlayerButtonLayoutConfig = PlayerButtonLayout.DEFAULT,
    isPodcast: Boolean = false,
    playbackSpeed: Float = PodcastSpeedPolicy.DEFAULT_SPEED,
    onSpeedClick: (() -> Unit)? = null
) {
    val resolvedButtons = remember(buttons, playerButtonLayout) {
        PlayerButtonLayout.resolveActionButtons(buttons, playerButtonLayout)
    }
    val coreStrings = S.player.core
    val lyricsStrings = S.player.lyrics
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        resolvedButtons.forEach { button ->
            when (button) {
                "device" -> MelodiaIconButton(onClick = onOutputDeviceClick) {
                    Icon(
                        when {
                            remoteDeviceName != null -> MelodiaIcons.Computer
                            connectedDevice != null -> deviceIcon(connectedDevice.type)
                            else -> MelodiaIcons.Devices
                        },
                        contentDescription = coreStrings.connectDeviceDesc,
                        tint = MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                "queue" -> MelodiaIconButton(onClick = onQueueClick) {
                    Icon(MelodiaIcons.Queue, contentDescription = coreStrings.queueDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "share" -> MelodiaIconButton(onClick = onShareClick) {
                    Icon(MelodiaIcons.Share, contentDescription = coreStrings.shareDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "quality" -> if (isPodcast && onSpeedClick != null) {
                    PodcastSpeedButton(speed = playbackSpeed, onClick = onSpeedClick)
                } else {
                    QualityBadgeText(label = qualityLabel, onClick = onQualityClick)
                }
                "more" -> MelodiaIconButton(onClick = onMoreClick) {
                    Icon(MelodiaIcons.MoreVert, contentDescription = coreStrings.moreDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "sleepTimer" -> MelodiaIconButton(onClick = onSleepTimerClick) {
                    Icon(
                        MelodiaIcons.Moon,
                        contentDescription = coreStrings.sleepTimerDesc,
                        tint = if (sleepTimerActive) MaterialTheme.colorScheme.primary else MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                "comments" -> MelodiaIconButton(onClick = onCommentsClick) {
                    Icon(MelodiaIcons.Comment, contentDescription = coreStrings.commentsDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "lyrics" -> MelodiaIconButton(onClick = onLyricsClick) {
                    Icon(MelodiaIcons.Subtitles, contentDescription = coreStrings.fullscreenLyricsDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "lyricsSettings" -> MelodiaIconButton(onClick = onLyricsSettingsClick) {
                    Icon(MelodiaIcons.Tune, contentDescription = lyricsStrings.lyricSettingsDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (isPodcast && onSpeedClick != null && "quality" !in resolvedButtons) {
            PodcastSpeedButton(speed = playbackSpeed, onClick = onSpeedClick)
        }
    }
}

// 音质短标签：默认跟随主题色，文案变化与出现/消失淡入淡出，点击弹出详情
@Composable
internal fun QualityBadgeText(
    label: String?,
    onClick: (() -> Unit)?,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val motion = LocalUiMotion.current
    AnimatedContent(
        targetState = label,
        transitionSpec = {
            motion.transform(
                ContentTransform(
                    targetContentEnter = fadeIn(tween(220, delayMillis = 60)),
                    initialContentExit = fadeOut(tween(160)),
                    sizeTransform = null
                )
            )
        },
        label = "playbackQualityBadge"
    ) { text ->
        if (text != null) {
            Text(
                text = text,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .pressable(MelodiaPress.Pill, onClick = onClick)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                } else {
                    Modifier
                }
            )
        }
    }
}

// 控件区底部次级入口：默认布局为左设备（连接非扬声器时高亮并附带设备名）、中音质/倍速居中、右分享与队列；
// 自定义布局按用户顺序均匀分布并仅展示设备图标，平板横屏下在末尾整合歌词控制（文A/音A切换、歌词设置）
@Composable
fun ActionButtons(
    onOutputDeviceClick: () -> Unit,
    onQueueClick: () -> Unit,
    onShareClick: () -> Unit,
    connectedDevice: AudioDeviceInfo? = null,
    remoteDeviceName: String? = null,
    // 实际音质短标签，为空时不显示
    qualityLabel: String? = null,
    onQualityClick: (() -> Unit)? = null,
    showLyricsControls: Boolean = false,
    secondaryMode: String = "translation",
    hasTranslation: Boolean = false,
    hasRoma: Boolean = false,
    onToggleSecondaryMode: (() -> Unit)? = null,
    onLyricsSettingsClick: (() -> Unit)? = null,
    playerButtonLayout: PlayerButtonLayoutConfig = PlayerButtonLayout.DEFAULT,
    onMoreClick: () -> Unit = {},
    onSleepTimerClick: () -> Unit = {},
    sleepTimerActive: Boolean = false,
    onCommentsClick: () -> Unit = {},
    onLyricsClick: () -> Unit = {},
    isPodcast: Boolean = false,
    playbackSpeed: Float = PodcastSpeedPolicy.DEFAULT_SPEED,
    onSpeedClick: (() -> Unit)? = null,
    bottomPadding: Dp = MelodiaSpacing.md,
    horizontalPadding: Dp = MelodiaSpacing.md,
    accentTint: Color = MaterialTheme.colorScheme.primary,
    packToEnd: Boolean = false
) {
    val resolvedActions = remember(playerButtonLayout) {
        PlayerButtonLayout.resolveActionButtons(emptyList(), playerButtonLayout)
    }
    val isDefaultActionLayout = remember(playerButtonLayout) {
        PlayerButtonLayout.normalize(playerButtonLayout).actionButtons == PlayerButtonLayout.DEFAULT_ACTIONS
    }
    val showPodcastSpeed = isPodcast && onSpeedClick != null
    val outputDeviceIcon = when {
        remoteDeviceName != null -> MelodiaIcons.Computer
        connectedDevice != null -> deviceIcon(connectedDevice.type)
        else -> MelodiaIcons.Devices
    }

    val isDeviceHighlighted = remoteDeviceName != null || connectedDevice != null
    val outputDeviceTint = if (isDeviceHighlighted) accentTint else MelodiaColors.TextSecondary
    val outputDeviceLabel = remoteDeviceName ?: connectedDevice?.let { deviceLabel(it) }

    val lyricsControls: @Composable () -> Unit = {
        if (showLyricsControls) {
            WideLyricsControlButtons(
                secondaryMode = secondaryMode,
                hasTranslation = hasTranslation,
                hasRoma = hasRoma,
                onToggleSecondaryMode = onToggleSecondaryMode,
                onLyricsSettingsClick = onLyricsSettingsClick,
                accentTint = accentTint
            )
        }
    }

    val coreStrings = S.player.core
    // 外层水平边距取 md (16dp)，配合 40dp 按钮内 24dp 图标自带的 8dp 留白，视觉边缘与上方 lg (24dp) 对齐且不破坏相邻间距
    val rowModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = horizontalPadding)
        .padding(top = MelodiaSpacing.sm, bottom = bottomPadding)

    if (isDefaultActionLayout && !packToEnd) {
        // 未自定义时维持经典三段式：左设备、中音质/倍速居中、右分享与队列靠右成组
        DefaultActionRowLayout(modifier = rowModifier) {
            if (outputDeviceLabel != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        // 点击反馈交给内层图标按钮，外层只把设备名一并纳入点击区
                        .pressable(MelodiaPress.None, onClick = onOutputDeviceClick)
                ) {
                    MelodiaIconButton(onClick = onOutputDeviceClick) {
                        Icon(
                            outputDeviceIcon,
                            contentDescription = coreStrings.connectDeviceDesc,
                            tint = outputDeviceTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = outputDeviceLabel,
                        color = outputDeviceTint,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .offset(x = (-4).dp)
                            .padding(end = 4.dp)
                    )
                }
            } else {
                MelodiaIconButton(onClick = onOutputDeviceClick) {
                    Icon(
                        outputDeviceIcon,
                        contentDescription = coreStrings.connectDeviceDesc,
                        tint = outputDeviceTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Box {
                if (showPodcastSpeed) {
                    PodcastSpeedButton(
                        speed = playbackSpeed,
                        onClick = onSpeedClick,
                        accentTint = accentTint
                    )
                } else {
                    QualityBadgeText(label = qualityLabel, onClick = onQualityClick, color = accentTint)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)
            ) {
                lyricsControls()
                MelodiaIconButton(onClick = onShareClick) {
                    Icon(
                        imageVector = MelodiaIcons.Share,
                        contentDescription = coreStrings.shareDesc,
                        tint = MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                MelodiaIconButton(onClick = onQueueClick) {
                    Icon(
                        MelodiaIcons.Queue,
                        contentDescription = coreStrings.queueDesc,
                        tint = MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        return
    }

    ActionRowLayout(modifier = rowModifier, packToEnd = packToEnd) {
        resolvedActions.forEach { actionKey ->
            when (actionKey) {
                "device" -> MelodiaIconButton(onClick = onOutputDeviceClick) {
                    Icon(
                        outputDeviceIcon,
                        contentDescription = coreStrings.connectDeviceDesc,
                        tint = MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                "quality" -> if (showPodcastSpeed) {
                    PodcastSpeedButton(
                        speed = playbackSpeed,
                        onClick = onSpeedClick,
                        accentTint = accentTint
                    )
                } else {
                    Box(modifier = Modifier.layoutId(ActionRowQualityId)) {
                        QualityBadgeText(label = qualityLabel, onClick = onQualityClick, color = accentTint)
                    }
                }
                "share" -> {
                    // 默认布局下歌词控制排在分享前，与三段式的顺序一致
                    if (isDefaultActionLayout) lyricsControls()
                    MelodiaIconButton(onClick = onShareClick) {
                        Icon(
                            imageVector = MelodiaIcons.Share,
                            contentDescription = coreStrings.shareDesc,
                            tint = MelodiaColors.TextSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                "queue" -> MelodiaIconButton(onClick = onQueueClick) {
                    Icon(MelodiaIcons.Queue, contentDescription = coreStrings.queueDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "more" -> MelodiaIconButton(onClick = onMoreClick) {
                    Icon(MelodiaIcons.MoreVert, contentDescription = coreStrings.moreDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "sleepTimer" -> MelodiaIconButton(onClick = onSleepTimerClick) {
                    Icon(
                        MelodiaIcons.Moon,
                        contentDescription = coreStrings.sleepTimerDesc,
                        tint = if (sleepTimerActive) accentTint else MelodiaColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                "comments" -> MelodiaIconButton(onClick = onCommentsClick) {
                    Icon(MelodiaIcons.Comment, contentDescription = coreStrings.commentsDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
                "lyrics" -> MelodiaIconButton(onClick = onLyricsClick) {
                    Icon(MelodiaIcons.Subtitles, contentDescription = coreStrings.fullscreenLyricsDesc, tint = MelodiaColors.TextSecondary, modifier = Modifier.size(24.dp))
                }
            }
        }

        if (showPodcastSpeed && "quality" !in resolvedActions) {
            PodcastSpeedButton(
                speed = playbackSpeed,
                onClick = onSpeedClick,
                accentTint = accentTint
            )
        }

        if (!isDefaultActionLayout) lyricsControls()
    }
}

// 平板横屏底部整合的歌词控制按钮（文A/音A 切换、歌词设置）
@Composable
private fun WideLyricsControlButtons(
    secondaryMode: String,
    hasTranslation: Boolean,
    hasRoma: Boolean,
    onToggleSecondaryMode: (() -> Unit)?,
    onLyricsSettingsClick: (() -> Unit)?,
    accentTint: Color
) {
    val lyricsStrings = S.player.lyrics
    val hasAnySecondary = hasTranslation || hasRoma
    val (badgeText, badgeSub) = when (secondaryMode) {
        "roma" -> lyricsStrings.badgeRomaPrimary to lyricsStrings.badgeSecondaryChar
        else -> lyricsStrings.badgeTranslationPrimary to lyricsStrings.badgeSecondaryChar
    }
    val badgeTint = when {
        !hasAnySecondary -> MelodiaColors.TextSecondary.copy(alpha = 0.35f)
        secondaryMode == "none" -> MelodiaColors.TextSecondary.copy(alpha = 0.65f)
        else -> accentTint
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .pressable(if (hasAnySecondary && onToggleSecondaryMode != null) MelodiaPress.Icon else MelodiaPress.None) {
                if (hasAnySecondary) onToggleSecondaryMode?.invoke()
            },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = badgeText,
                color = badgeTint,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = badgeSub,
                color = badgeTint,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 1.dp, bottom = 1.dp)
            )
        }
    }

    if (onLyricsSettingsClick != null) {
        MelodiaIconButton(onClick = onLyricsSettingsClick) {
            Icon(
                imageVector = MelodiaIcons.Tune,
                contentDescription = lyricsStrings.lyricSettingsDesc,
                tint = MelodiaColors.TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

internal data class DefaultActionRowPlacement(
    val showCenter: Boolean,
    val centerX: Int,
    val deviceMaxWidth: Int,
    val buttonsX: Int
)

// 先按整行居中测定音质/倍速槽位，再把音质左侧（或无音质时的右侧按钮前）的剩余宽度交给设备名，防止设备名挤走居中项
internal fun calculateDefaultActionRowLayout(
    totalWidth: Int,
    buttonsWidth: Int,
    centerWidth: Int,
    gapPx: Int,
    minQualityWidthPx: Int,
    minDeviceIconWidthPx: Int
): DefaultActionRowPlacement {
    val buttonsX = (totalWidth - buttonsWidth).coerceAtLeast(0)
    val maxRightForCenter = (buttonsX - gapPx).coerceAtLeast(0)
    val minCenterX = if (minDeviceIconWidthPx > 0) minDeviceIconWidthPx + gapPx else 0
    val availableForCenter = (maxRightForCenter - minCenterX).coerceAtLeast(0)
    val maxCenterX = (maxRightForCenter - centerWidth).coerceAtLeast(minCenterX)
    val idealCenterX = (totalWidth - centerWidth) / 2
    val centerX = idealCenterX.coerceIn(minCenterX, maxCenterX)
    val showCenter = centerWidth > 0 &&
        availableForCenter >= minQualityWidthPx &&
        centerX + centerWidth <= maxRightForCenter
    val deviceMaxWidth = ((if (showCenter) centerX else buttonsX) - gapPx).coerceAtLeast(0)
    return DefaultActionRowPlacement(
        showCenter = showCenter,
        centerX = centerX,
        deviceMaxWidth = deviceMaxWidth,
        buttonsX = buttonsX
    )
}

// 默认底部操作行：左设备（可带设备名）、中音质/倍速尽量居中、右按钮靠右成组；空间不足时隐藏中间项避免重叠
@Composable
private fun DefaultActionRowLayout(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = MelodiaSpacing.sm.roundToPx()
        val minQualityWidth = MinQualityDisplayWidth.roundToPx()
        val minDeviceIconWidth = DefaultDeviceIconButtonSize.roundToPx()
        val buttons = measurables[2].measure(loose)
        val buttonsX = (width - buttons.width).coerceAtLeast(0)
        val centerMaxWidth = (buttonsX - gap - minDeviceIconWidth - gap).coerceAtLeast(0)
        val center = measurables[1].measure(loose.copy(maxWidth = centerMaxWidth))
        val placement = calculateDefaultActionRowLayout(
            totalWidth = width,
            buttonsWidth = buttons.width,
            centerWidth = center.width,
            gapPx = gap,
            minQualityWidthPx = minQualityWidth,
            minDeviceIconWidthPx = minDeviceIconWidth
        )
        val device = measurables[0].measure(loose.copy(maxWidth = placement.deviceMaxWidth))
        val height = maxOf(device.height, if (placement.showCenter) center.height else 0, buttons.height)
        layout(width, height) {
            if (device.width > 0) device.placeRelative(0, (height - device.height) / 2)
            if (placement.showCenter) center.placeRelative(placement.centerX, (height - center.height) / 2)
            buttons.placeRelative(placement.buttonsX, (height - buttons.height) / 2)
        }
    }
}

private const val ActionRowQualityId = "actionRowQuality"
private val MinQualityDisplayWidth = 36.dp
private val DefaultDeviceIconButtonSize = 40.dp

// 按钮排成几行才放得下：从一行起均分，直到每行都不超宽，返回每行个数
internal fun actionsPerLine(widths: List<Int>, maxWidth: Int): Int {
    if (widths.isEmpty()) return 0
    for (lines in 1..widths.size) {
        val perLine = (widths.size + lines - 1) / lines
        if (widths.chunked(perLine).all { it.sum() <= maxWidth }) return perLine
    }
    return 1
}

// 底部操作行：默认在整行内等距分布，空间不足时压缩间距或隐藏音质标签；
// packToEnd 为真时整组靠右、间距不超过 xs，一行放不下就连同音质标签一起换行
@Composable
private fun ActionRowLayout(
    modifier: Modifier = Modifier,
    packToEnd: Boolean = false,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val minGap = MelodiaSpacing.xs.roundToPx()
        val minQualityWidth = MinQualityDisplayWidth.roundToPx()

        val qualityIdx = measurables.indexOfFirst { it.layoutId == ActionRowQualityId }
        val measured = arrayOfNulls<Placeable>(measurables.size)
        var fixedWidth = 0
        var fixedVisibleCount = 0

        measurables.forEachIndexed { index, measurable ->
            if (index == qualityIdx) return@forEachIndexed
            val placeable = measurable.measure(loose)
            if (placeable.width > 0) {
                measured[index] = placeable
                fixedWidth += placeable.width
                fixedVisibleCount++
            }
        }

        if (qualityIdx >= 0) {
            val availableForQuality = if (packToEnd) width else width - fixedWidth - minGap * fixedVisibleCount
            if (availableForQuality >= minQualityWidth) {
                val qualityPlaceable = measurables[qualityIdx].measure(loose.copy(maxWidth = availableForQuality))
                if (qualityPlaceable.width > 0) {
                    measured[qualityIdx] = qualityPlaceable
                }
            }
        }

        val visibleItems = measured.filterNotNull()
        val lineHeight = visibleItems.maxOfOrNull { it.height } ?: 0
        if (packToEnd && visibleItems.isNotEmpty()) {
            val lines = visibleItems.chunked(actionsPerLine(visibleItems.map { it.width }, width))
            return@Layout layout(width, lineHeight * lines.size) {
                lines.forEachIndexed { lineIndex, line ->
                    val lineWidth = line.sumOf { it.width }
                    val gap = if (line.size > 1) ((width - lineWidth) / (line.size - 1)).coerceIn(0, minGap) else 0
                    var x = (width - lineWidth - gap * (line.size - 1)).coerceAtLeast(0)
                    line.forEach { item ->
                        item.placeRelative(x, lineHeight * lineIndex + (lineHeight - item.height) / 2)
                        x += item.width + gap
                    }
                }
            }
        }
        layout(width, lineHeight) {
            val remaining = width - visibleItems.sumOf { it.width }
            val gaps = (visibleItems.size - 1).coerceAtLeast(1)
            var placedWidth = 0
            visibleItems.forEachIndexed { index, item ->
                item.placeRelative(placedWidth + (remaining * index) / gaps, (lineHeight - item.height) / 2)
                placedWidth += item.width
            }
        }
    }
}
