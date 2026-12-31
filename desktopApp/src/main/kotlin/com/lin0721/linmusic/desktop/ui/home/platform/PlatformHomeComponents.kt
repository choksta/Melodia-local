package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.UnifiedRankSong
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.search.RowContextMenu
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal val PlatformWideBreakpoint = 720.dp
internal val PlatformHorizontalPadding = 24.dp
internal val PlatformSectionGap = 24.dp
internal val PlatformCardRadius = 10.dp
internal val PlatformInnerRadius = 8.dp

// 歌曲行悬停底色向两侧多出的宽度，铺在页面上时整行左移同样距离，封面才和标题对齐
internal val PlatformSongRowInset = 8.dp
private const val HOVER_ANIM_MS = 140

@Composable
internal fun RankSongInlineText(
    rankSong: UnifiedRankSong?,
    fallbackText: String = "",
    fontSize: TextUnit = 12.sp,
    modifier: Modifier = Modifier
) {
    if (rankSong != null) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = DesktopColors.TextPrimary.copy(alpha = 0.88f))) { append(rankSong.name) }
                if (rankSong.artist.isNotBlank()) append(" ${rankSong.artist}")
            },
            color = DesktopColors.TextGray,
            fontSize = fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    } else if (fallbackText.isNotBlank()) {
        Text(
            text = fallbackText,
            color = DesktopColors.TextPrimary.copy(alpha = 0.82f),
            fontSize = fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    }
}

@Composable
internal fun PlatformAccentPlayButton(
    size: Dp,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = MelodiaIcons.Play,
    containerColor: Color = DesktopColors.Accent,
    iconTint: Color = DesktopColors.OnAccent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = iconTint,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
internal fun PlatformFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = DesktopColors.Overlay.copy(alpha = 0.1f),
    selectedContainerColor: Color = DesktopColors.Accent,
    selectedTextColor: Color = DesktopColors.OnAccent
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = when {
            selected -> selectedContainerColor
            hovered -> DesktopColors.Overlay.copy(alpha = 0.18f)
            else -> containerColor
        },
        animationSpec = uiTween(SELECT_COLOR_MS),
        label = "platformChipBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) selectedTextColor else DesktopColors.TextPrimary.copy(alpha = 0.88f),
        animationSpec = uiTween(SELECT_COLOR_MS),
        label = "platformChipFg"
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PlatformTabHeading(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    fontSize: TextUnit = 20.sp,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val color by animateColorAsState(
        targetValue = when {
            selected -> DesktopColors.TextPrimary
            hovered -> DesktopColors.TextPrimary.copy(alpha = 0.82f)
            else -> DesktopColors.TextGray
        },
        animationSpec = uiTween(SELECT_COLOR_MS),
        label = "platformTabHeadingColor"
    )
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlatformSongRow(
    coverUrl: String,
    title: String,
    artist: String,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    track: UnifiedTrack? = null,
    coverSize: Dp = 48.dp,
    badgeText: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (hovered) DesktopColors.Overlay.copy(alpha = 0.1f) else Color.Transparent,
        animationSpec = uiTween(HOVER_ANIM_MS),
        label = "platformSongRowBg"
    )
    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PlatformInnerRadius))
                .background(bg)
                .hoverable(interaction)
                .combinedClickable(onClick = {}, onDoubleClick = onPlay)
                .padding(horizontal = PlatformSongRowInset, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(coverSize)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Cover(coverUrl, coverSize, shape = RoundedCornerShape(6.dp))
                if (hovered) {
                    Box(
                        Modifier
                            .size(coverSize)
                            .clip(RoundedCornerShape(6.dp))
                            .background(DesktopColors.Scrim.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            MelodiaIcons.Play,
                            contentDescription = S.home.playNow,
                            tint = Color.White,
                            modifier = Modifier.size(coverSize * 0.44f)
                        )
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!badgeText.isNullOrBlank()) {
                        Text(
                            text = badgeText,
                            color = DesktopColors.AccentText,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(DesktopColors.Accent.copy(alpha = 0.14f))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = artist,
                        color = DesktopColors.TextGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                trailing()
            }
        }
    }
    if (track != null) {
        RowContextMenu(
            modifier = modifier,
            menu = { dismiss -> PlatformTrackMenuItems(track, onPlay, dismiss) },
            content = rowContent
        )
    } else {
        Box(modifier) { rowContent() }
    }
}

@Composable
internal fun PlatformInlineError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = message,
            color = DesktopColors.TextGray,
            fontSize = 13.sp
        )
        TextButton(onClick = onRetry) {
            Text(S.common.retry, color = DesktopColors.AccentText)
        }
    }
}

@Composable
internal fun PlatformInlineEmpty(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = message,
            color = DesktopColors.TextGray,
            fontSize = 13.sp
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) {
                Text(S.common.retry, color = DesktopColors.AccentText)
            }
        }
    }
}

@Composable
internal fun PlatformActionPillButton(
    text: String,
    onClick: () -> Unit,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DesktopColors.Accent,
            contentColor = DesktopColors.OnAccent
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
internal fun MusicRegion.displayLabel(): String = when (this) {
    MusicRegion.LATEST -> S.home.filterLatest
    MusicRegion.MAINLAND -> S.home.regionMainland
    MusicRegion.HK_TW -> S.home.regionHkTw
    MusicRegion.WESTERN -> S.home.regionWestern
    MusicRegion.JAPAN -> S.home.regionJapan
    MusicRegion.KOREA -> S.home.regionKorea
}

internal fun formatMonthDay(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    val datePart = trimmed.substringBefore(' ').substringBefore('T')
    val parts = datePart.split('-')
    if (parts.size >= 3) {
        val m = parts[1].trimStart('0').ifBlank { "0" }
        val d = parts[2].trimStart('0').ifBlank { "0" }
        return "$m/$d"
    }
    return datePart
}

internal fun parseIsoDateOrNull(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.trim().take(10), DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()

internal fun formatCompactPlayCount(count: Long): String {
    val current = AppI18n.current
    return current.home.playCountLabel(current.playlist.formatCompactPlayCount(count))
}

@Composable
internal fun NumericBadgeText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = color,
        style = numericTextStyle(),
        fontSize = fontSize,
        lineHeight = fontSize,
        fontWeight = fontWeight,
        maxLines = 1,
        modifier = modifier
    )
}
