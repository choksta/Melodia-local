package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.CoverPlaceholder
import com.lin0721.linmusic.core.ui.icons.Medal
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Mic
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.feature.listendata.domain.FriendListening
import com.lin0721.linmusic.feature.listendata.domain.Highlight
import com.lin0721.linmusic.feature.listendata.domain.TopArtist
import com.lin0721.linmusic.feature.listendata.domain.YearStat
import com.lin0721.linmusic.feature.listendata.domain.toHours
import com.lin0721.linmusic.feature.listendata.domain.toHoursText

@Composable
fun SectionEyebrow(
    text: String,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = MelodiaSpacing.sm + MelodiaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            color = MelodiaColors.TextTertiary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.6.sp,
            maxLines = 1
        )
        trailing?.invoke()
    }
}

// ======================= 亮点 =======================

@Composable
fun ListenHighlightsSection(
    highlights: List<Highlight>,
    periodLabel: String,
    onSongClick: (Long) -> Unit
) {
    if (highlights.isEmpty()) return
    val ld = S.social.listenData
    val cardShape = RoundedCornerShape(InfoCardRadius)
    val accent = MelodiaColors.Accent
    val cardSurface = MelodiaColors.CardSurface

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(
            text = ld.periodHighlightsTitle(periodLabel),
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
        ) {
            itemsIndexed(highlights, key = { index, item -> "${item.songId}_${item.type}_$index" }) { index, item ->
                val isMain = index == 0
                val coverSize = if (isMain) 80.dp else 64.dp
                val bgBrush = if (isMain) {
                    Brush.linearGradient(
                        colors = listOf(accent.copy(alpha = 0.22f), cardSurface)
                    )
                } else {
                    Brush.linearGradient(colors = listOf(cardSurface, cardSurface))
                }
                Row(
                    modifier = Modifier
                        .width(if (isMain) 276.dp else 236.dp)
                        .clip(cardShape)
                        .background(bgBrush)
                        .pressable(MelodiaPress.Card) { onSongClick(item.songId) }
                        .padding(MelodiaSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
                ) {
                    SubcomposeAsyncImage(
                        model = "${item.coverUrl}?param=300y300",
                        contentDescription = item.songName,
                        contentScale = ContentScale.Crop,
                        loading = { CoverPlaceholder() },
                        error = { CoverPlaceholder() },
                        modifier = Modifier
                            .size(coverSize)
                            .clip(RoundedCornerShape(RadiusCompact))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        if (item.label.isNotBlank()) {
                            Text(
                                text = item.label,
                                color = MelodiaColors.AccentText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = item.songName,
                            color = MelodiaColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = MelodiaSpacing.xxs)
                        )
                        if (item.valueText.isNotBlank()) {
                            Text(
                                text = item.valueText,
                                style = melodiaNumberStyle(
                                    LocalTextStyle.current.copy(
                                        color = MelodiaColors.TextPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                ),
                                maxLines = 1,
                                modifier = Modifier.padding(top = MelodiaSpacing.xs)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ======================= 最爱歌手 =======================

@Composable
fun ListenTopArtistsSection(
    artists: List<TopArtist>,
    onArtistClick: (Long) -> Unit
) {
    if (artists.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(
            text = S.social.listenData.topArtistsTitle,
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
        )
        if (artists.size <= 4) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MelodiaSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
            ) {
                artists.forEachIndexed { index, artist ->
                    TopArtistItem(
                        rank = index + 1,
                        artist = artist,
                        onClick = { onArtistClick(artist.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = MelodiaSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
            ) {
                itemsIndexed(artists, key = { index, artist -> "${artist.id}_$index" }) { index, artist ->
                    TopArtistItem(
                        rank = index + 1,
                        artist = artist,
                        onClick = { onArtistClick(artist.id) },
                        modifier = Modifier.width(76.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopArtistItem(
    rank: Int,
    artist: TopArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.pressable(MelodiaPress.Card, onClick = onClick)
    ) {
        SubcomposeAsyncImage(
            model = "${artist.coverUrl}?param=200y200",
            contentDescription = artist.name,
            contentScale = ContentScale.Crop,
            loading = { CoverPlaceholder() },
            error = { CoverPlaceholder() },
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
        )
        Text(
            text = "$rank. ${artist.name}",
            color = MelodiaColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MelodiaSpacing.sm)
        )
        if (artist.countText.isNotBlank()) {
            Text(
                text = artist.countText,
                style = melodiaNumberStyle(
                    LocalTextStyle.current.copy(
                        color = MelodiaColors.TextTertiary,
                        fontSize = 11.sp
                    )
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

// ======================= 你的口味 + 播客 / VIP =======================

@Composable
fun ListenTasteSection(
    genreName: String,
    genrePercent: Int?,
    ageLabel: String,
    languageName: String,
    languagePercent: Int?,
    podcastMinutes: Int,
    podcastEpisodes: Int,
    vipMainText: String,
    vipSubText: String,
    progress: Float
) {
    val ld = S.social.listenData
    val tasteItems = buildList {
        if (genreName.isNotBlank()) {
            add(Triple(ld.prefGenre, genreName, genrePercent?.takeIf { it > 0 }?.let { "$it%" }))
        }
        if (ageLabel.isNotBlank()) {
            add(Triple(ld.prefEra, ageLabel, null))
        }
        if (languageName.isNotBlank()) {
            add(Triple(ld.prefLanguage, languageName, languagePercent?.takeIf { it > 0 }?.let { "$it%" }))
        }
    }
    val hasTaste = tasteItems.isNotEmpty()
    val hasPodcast = podcastMinutes > 0 || podcastEpisodes > 0
    val hasVip = vipMainText.isNotBlank()
    if (!hasTaste && !hasPodcast && !hasVip) return

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(text = ld.preferencesTitle)

        if (hasTaste) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
            ) {
                tasteItems.forEach { (label, value, highlight) ->
                    TasteCell(
                        label = label,
                        value = value,
                        highlight = highlight,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }

        if (hasPodcast && hasVip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (hasTaste) MelodiaSpacing.sm else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
            ) {
                MiniStatCard(
                    icon = MelodiaIcons.Mic,
                    label = ld.podcastLabel,
                    value = podcastMinutes.byProgress(progress).toString(),
                    unit = ld.unitMinutes,
                    subtitle = ld.podcastEpisodesCount(podcastEpisodes),
                    modifier = Modifier.weight(1f)
                )
                val numeric = vipMainText.filter { it.isDigit() }.toIntOrNull()
                val valueStr = numeric?.byProgress(progress)?.toString() ?: vipMainText
                val unitStr = if (numeric != null) {
                    vipMainText.filter { !it.isDigit() }.trim().ifBlank { ld.unitSongsFallback }
                } else {
                    ""
                }
                MiniStatCard(
                    icon = MelodiaIcons.Medal,
                    label = ld.vipUnlimitedLabel,
                    value = valueStr,
                    unit = unitStr,
                    subtitle = vipSubText,
                    modifier = Modifier.weight(1f)
                )
            }
        } else if (hasPodcast) {
            CompactStatRow(
                icon = MelodiaIcons.Mic,
                label = ld.podcastLabel,
                subtitle = ld.podcastEpisodesCount(podcastEpisodes),
                value = podcastMinutes.byProgress(progress).toString(),
                unit = ld.unitMinutes,
                modifier = Modifier.padding(top = if (hasTaste) MelodiaSpacing.sm else 0.dp)
            )
        } else if (hasVip) {
            val numeric = vipMainText.filter { it.isDigit() }.toIntOrNull()
            val valueStr = numeric?.byProgress(progress)?.toString() ?: vipMainText
            val unitStr = if (numeric != null) {
                vipMainText.filter { !it.isDigit() }.trim().ifBlank { ld.unitSongsFallback }
            } else {
                ""
            }
            CompactStatRow(
                icon = MelodiaIcons.Medal,
                label = ld.vipUnlimitedLabel,
                subtitle = vipSubText,
                value = valueStr,
                unit = unitStr,
                modifier = Modifier.padding(top = if (hasTaste) MelodiaSpacing.sm else 0.dp)
            )
        }
    }
}

@Composable
private fun TasteCell(
    label: String,
    value: String,
    highlight: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.CardSurface)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            color = MelodiaColors.TextTertiary,
            fontSize = 11.sp,
            maxLines = 1
        )
        Text(
            text = value,
            color = MelodiaColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MelodiaSpacing.xs)
        )
        if (!highlight.isNullOrBlank()) {
            Text(
                text = highlight,
                style = melodiaNumberStyle(
                    LocalTextStyle.current.copy(
                        color = MelodiaColors.AccentText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                ),
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun CompactStatRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.CardSurface)
            .padding(horizontal = MelodiaSpacing.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MelodiaColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(MelodiaSpacing.sm))
            Column {
                Text(
                    text = label,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = MelodiaColors.TextTertiary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = melodiaNumberStyle(
                    LocalTextStyle.current.copy(
                        color = MelodiaColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                ),
                maxLines = 1
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(MelodiaSpacing.xs))
                Text(
                    text = unit,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniStatCard(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.CardSurface)
            .padding(MelodiaSpacing.md)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MelodiaColors.TextTertiary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(MelodiaSpacing.xs))
            Text(text = label, color = MelodiaColors.TextTertiary, fontSize = 11.sp, maxLines = 1)
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.padding(top = MelodiaSpacing.sm)
        ) {
            Text(
                text = value,
                style = melodiaNumberStyle(
                    LocalTextStyle.current.copy(
                        color = MelodiaColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                ),
                maxLines = 1
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(MelodiaSpacing.xs))
                Text(
                    text = unit,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = MelodiaColors.TextTertiary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = MelodiaSpacing.xxs)
            )
        }
    }
}

// ======================= 好友也在听 + 关键词 =======================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListenFriendsSection(
    friends: List<FriendListening>,
    keywords: List<String>
) {
    if (friends.isEmpty() && keywords.isEmpty()) return
    val ld = S.social.listenData

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(text = ld.friendsListeningTitle)
        friends.forEach { friend ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = MelodiaSpacing.xs + 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SubcomposeAsyncImage(
                    model = "${friend.avatarUrl}?param=100y100",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    loading = { CoverPlaceholder() },
                    error = { CoverPlaceholder() },
                    modifier = Modifier.size(34.dp).clip(CircleShape)
                )
                Spacer(Modifier.width(MelodiaSpacing.sm + MelodiaSpacing.xs))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = friend.username,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (friend.playCount > 0) {
                            ld.friendSongPlayCount(friend.songName, friend.playCount)
                        } else {
                            friend.songName
                        },
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (keywords.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs + 2.dp),
                verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs + 2.dp),
                modifier = Modifier.padding(top = if (friends.isNotEmpty()) MelodiaSpacing.sm + MelodiaSpacing.xs else 0.dp)
            ) {
                keywords.forEach { keyword ->
                    Text(
                        text = "#$keyword",
                        color = MelodiaColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(PillRadius))
                            .background(MelodiaColors.CardSurface)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

// ======================= 历年收听 =======================

@Composable
fun ListenYearBarsSection(
    stats: List<YearStat>,
    displayYear: Int,
    progress: Float
) {
    if (stats.isEmpty()) return
    val ld = S.social.listenData
    val sorted = stats.sortedByDescending { it.year }
    val maxDuration = sorted.maxOf { it.durationSeconds }.coerceAtLeast(1L)
    val bestStat = sorted.maxByOrNull { it.durationSeconds }
    val barShape = RoundedCornerShape(RadiusCompact)

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(text = ld.yearlyStatsTitle)

        if (bestStat != null) {
            Text(
                text = ld.yearBestStatement(bestStat.year, toHoursText(bestStat.durationSeconds)),
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 28.sp
            )
            Spacer(Modifier.height(MelodiaSpacing.md))
        }

        sorted.forEachIndexed { index, stat ->
            val grow = itemProgress(progress, index, sorted.size)
            val isDisplayYear = stat.year == displayYear
            val ratio = (stat.durationSeconds.toFloat() / maxDuration * grow).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = MelodiaSpacing.xs + 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
            ) {
                Text(
                    text = stat.year.toString(),
                    style = melodiaNumberStyle(
                        LocalTextStyle.current.copy(
                            color = if (isDisplayYear) MelodiaColors.TextPrimary else MelodiaColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (isDisplayYear) FontWeight.Bold else FontWeight.Normal
                        )
                    ),
                    modifier = Modifier.width(42.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .clip(barShape)
                        .background(MelodiaColors.CardSurface)
                ) {
                    if (ratio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio)
                                .height(22.dp)
                                .clip(barShape)
                                .background(
                                    if (isDisplayYear) MelodiaColors.Accent
                                    else MelodiaColors.Accent.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
                Text(
                    text = "${toHoursText(stat.durationSeconds)} ${ld.unitHours}",
                    style = melodiaNumberStyle(
                        LocalTextStyle.current.copy(
                            color = if (isDisplayYear) MelodiaColors.TextPrimary else MelodiaColors.TextTertiary,
                            fontSize = 12.sp
                        )
                    ),
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(72.dp),
                    maxLines = 1
                )
            }
        }
    }
}

// ======================= 页尾累计时长 =======================

@Composable
fun ListenTotalFooter(
    totalSeconds: Long,
    modifier: Modifier = Modifier
) {
    if (totalSeconds <= 0L) return
    val ld = S.social.listenData
    val totalHours = toHours(totalSeconds).toInt()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = MelodiaSpacing.lg, bottom = MelodiaSpacing.xs),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = ld.totalListeningLabel,
            color = MelodiaColors.TextTertiary,
            fontSize = 12.sp
        )
        Spacer(Modifier.width(MelodiaSpacing.sm))
        AnimatedCountText(
            target = totalHours,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MelodiaColors.TextSecondary,
            letterSpacing = 0.sp
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = ld.unitHours,
            color = MelodiaColors.TextTertiary,
            fontSize = 12.sp
        )
    }
}
