package com.lin0721.linmusic.desktop.ui.listendata

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.theme.styledCardRadius
import com.lin0721.linmusic.core.ui.theme.styledCoverRadius
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.uiEnter
import com.lin0721.linmusic.desktop.ui.components.uiExit
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import com.lin0721.linmusic.desktop.ui.track.TrackRow
import com.lin0721.linmusic.feature.listendata.domain.FriendListening
import com.lin0721.linmusic.feature.listendata.domain.Highlight
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.RankSong
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.TopArtist
import com.lin0721.linmusic.feature.listendata.domain.toHours

private const val DEFAULT_VISIBLE_SONGS = 5
private const val TOP_ARTIST_GRID_COLUMNS = 6
private val PillShape = RoundedCornerShape(999.dp)

@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = DesktopColors.TextTertiary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.6.sp
        )
        action?.invoke()
    }
}

@Composable
internal fun HighlightSection(
    highlights: List<Highlight>,
    periodLabel: String,
    onPlayHighlight: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (highlights.isEmpty()) return
    val strings = S.social.listenData
    val cardShape = RoundedCornerShape(styledCardRadius(16.dp))
    val coverShape = RoundedCornerShape(styledCoverRadius(10.dp))

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.periodHighlightsTitle(periodLabel))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            highlights.forEachIndexed { idx, item ->
                val isMain = idx == 0
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val baseBg = if (hovered) DesktopColors.Hover else DesktopColors.CardSurface
                val bgModifier = if (isMain) {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(DesktopColors.Accent.copy(alpha = 0.2f), baseBg)
                        )
                    )
                } else {
                    Modifier.background(baseBg)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .then(bgModifier)
                        .hoverable(interaction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onPlayHighlight(item.songId) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Cover(
                        url = item.coverUrl,
                        size = if (isMain) 76.dp else 60.dp,
                        shape = coverShape
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.label,
                            color = DesktopColors.AccentText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = item.songName,
                            color = DesktopColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.valueText.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.valueText,
                                color = DesktopColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                style = numericTextStyle(),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TopSongsSection(
    songs: List<RankSong>,
    currentSongId: Long?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onPlayAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (songs.isEmpty()) return
    val strings = S.social.listenData
    val head = remember(songs) { songs.take(DEFAULT_VISIBLE_SONGS) }
    val tail = remember(songs) { songs.drop(DEFAULT_VISIBLE_SONGS) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = uiTween(300),
        label = "expandArrow"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = strings.mostPlayedTitle,
            action = { PlayAllActionButton(onClick = onPlayAll) }
        )
        head.forEachIndexed { idx, song ->
            TrackRow(
                index = idx,
                track = song.toTrack(),
                qualitySongId = song.id.takeIf { it > 0L },
                isCurrent = currentSongId == song.id,
                onPlay = { onPlayAt(idx) },
                addedAtText = strings.playCountText(song.playCount)
            )
        }
        if (tail.isNotEmpty()) {
            AnimatedVisibility(
                visible = expanded,
                enter = uiEnter(expandVertically(uiTween(400))),
                exit = uiExit(shrinkVertically(uiTween(350)))
            ) {
                Column {
                    tail.forEachIndexed { offset, song ->
                        val idx = DEFAULT_VISIBLE_SONGS + offset
                        TrackRow(
                            index = idx,
                            track = song.toTrack(),
                            qualitySongId = song.id.takeIf { it > 0L },
                            isCurrent = currentSongId == song.id,
                            onPlay = { onPlayAt(idx) },
                            addedAtText = strings.playCountText(song.playCount)
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (hovered) DesktopColors.Hover else Color.Transparent)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (expanded) strings.collapseAction else strings.expandAllSongs(songs.size),
                    color = DesktopColors.TextGray,
                    fontSize = 13.sp
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = MelodiaIcons.ChevronDown,
                    contentDescription = null,
                    tint = DesktopColors.TextGray,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = arrowRotation }
                )
            }
        }
    }
}

@Composable
internal fun TodaySongsSection(
    songs: List<TodaySong>,
    currentSongId: Long?,
    onPlayAt: (Int) -> Unit,
    onPlayAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (songs.isEmpty()) return
    val strings = S.social.listenData
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = strings.todayPlayLabel,
            action = { PlayAllActionButton(onClick = onPlayAll) }
        )
        songs.forEachIndexed { idx, song ->
            TrackRow(
                index = idx,
                track = song.toTrack(),
                qualitySongId = song.id.takeIf { it > 0L },
                isCurrent = currentSongId == song.id,
                onPlay = { onPlayAt(idx) }
            )
        }
    }
}

@Composable
private fun PlayAllActionButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (hovered) DesktopColors.Hover else Color.Transparent)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = MelodiaIcons.Play,
            contentDescription = null,
            tint = DesktopColors.TextGray,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = S.explore.music.playAllDesc,
            color = DesktopColors.TextGray,
            fontSize = 12.sp
        )
    }
}

@Composable
internal fun TopArtistsSection(
    artists: List<TopArtist>,
    onArtistClick: (TopArtist) -> Unit,
    modifier: Modifier = Modifier
) {
    if (artists.isEmpty()) return
    val strings = S.social.listenData
    val shown = remember(artists) { artists.take(TOP_ARTIST_GRID_COLUMNS) }

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.topArtistsTitle)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            shown.forEachIndexed { idx, artist ->
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (hovered) DesktopColors.Hover else Color.Transparent)
                        .hoverable(interaction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onArtistClick(artist) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Cover(artist.coverUrl, 64.dp, shape = CircleShape)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${idx + 1}. ${artist.name}",
                        color = DesktopColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (artist.countText.isNotBlank()) {
                        Text(
                            text = artist.countText,
                            color = DesktopColors.TextTertiary,
                            fontSize = 11.sp,
                            style = numericTextStyle(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TasteSection(
    report: ListenReport,
    modifier: Modifier = Modifier
) {
    val strings = S.social.listenData
    val tasteItems = buildList {
        if (report.genreName.isNotBlank()) {
            add(Triple(strings.prefGenre, report.genreName, report.genrePercent?.takeIf { it > 0 }?.let { "$it%" }))
        }
        if (report.ageLabel.isNotBlank()) {
            add(Triple(strings.prefEra, report.ageLabel, null))
        }
        if (report.languageName.isNotBlank()) {
            add(Triple(strings.prefLanguage, report.languageName, report.languagePercent?.takeIf { it > 0 }?.let { "$it%" }))
        }
    }
    val hasTaste = tasteItems.isNotEmpty()
    val hasPodcast = report.podcastMinutes > 0 || report.podcastEpisodes > 0
    val hasVip = report.vipItems.isNotEmpty()
    if (!hasTaste && !hasPodcast && !hasVip) return

    val cardShape = RoundedCornerShape(styledCardRadius(14.dp))

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.preferencesTitle)
        if (hasTaste) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                tasteItems.forEach { (label, value, highlight) ->
                    TasteCell(
                        label = label,
                        value = value,
                        highlight = highlight,
                        shape = cardShape,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
        if (hasPodcast && hasVip) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MiniStatCard(
                    title = strings.podcastLabel,
                    value = report.podcastMinutes.toString(),
                    unit = strings.unitMinutes,
                    subtitle = if (report.podcastEpisodes > 0) strings.podcastEpisodesCount(report.podcastEpisodes) else "",
                    shape = cardShape,
                    modifier = Modifier.weight(1f)
                )
                val vip = report.vipItems.first()
                MiniStatCard(
                    title = strings.vipUnlimitedLabel,
                    value = vip.mainText,
                    unit = "",
                    subtitle = vip.subText,
                    shape = cardShape,
                    modifier = Modifier.weight(1f)
                )
            }
        } else if (hasPodcast) {
            Spacer(Modifier.height(10.dp))
            CompactStatRow(
                title = strings.podcastLabel,
                subtitle = if (report.podcastEpisodes > 0) strings.podcastEpisodesCount(report.podcastEpisodes) else "",
                value = report.podcastMinutes.toString(),
                unit = strings.unitMinutes,
                shape = cardShape
            )
        } else if (hasVip) {
            val vip = report.vipItems.first()
            Spacer(Modifier.height(10.dp))
            CompactStatRow(
                title = strings.vipUnlimitedLabel,
                subtitle = vip.subText,
                value = vip.mainText,
                unit = "",
                shape = cardShape
            )
        }
    }
}

@Composable
private fun TasteCell(
    label: String,
    value: String,
    highlight: String?,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(DesktopColors.CardSurface)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(text = label, color = DesktopColors.TextTertiary, fontSize = 11.sp, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            color = DesktopColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!highlight.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = highlight,
                color = DesktopColors.AccentText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = numericTextStyle()
            )
        }
    }
}

@Composable
private fun CompactStatRow(
    title: String,
    subtitle: String,
    value: String,
    unit: String,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DesktopColors.CardSurface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = DesktopColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = DesktopColors.TextTertiary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = DesktopColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                style = numericTextStyle()
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(4.dp))
                Text(text = unit, color = DesktopColors.TextGray, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

@Composable
private fun MiniStatCard(
    title: String,
    value: String,
    unit: String,
    subtitle: String,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(DesktopColors.CardSurface)
            .padding(14.dp)
    ) {
        Text(text = title, color = DesktopColors.TextTertiary, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = DesktopColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                style = numericTextStyle()
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(4.dp))
                Text(text = unit, color = DesktopColors.TextGray, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(text = subtitle, color = DesktopColors.TextTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FriendsSection(
    friends: List<FriendListening>,
    keywords: List<String>,
    modifier: Modifier = Modifier
) {
    if (friends.isEmpty() && keywords.isEmpty()) return
    val strings = S.social.listenData
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.friendsListeningTitle)
        friends.forEach { friend ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Cover(friend.avatarUrl, 34.dp, shape = CircleShape)
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = friend.username,
                        color = DesktopColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.friendSongPlayCount(friend.songName, friend.playCount),
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = numericTextStyle()
                    )
                }
            }
        }
        if (keywords.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                keywords.forEach { kw ->
                    Box(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(DesktopColors.SurfaceLight)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(text = "#$kw", color = DesktopColors.TextGray, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TotalFooter(totalSeconds: Long, modifier: Modifier = Modifier) {
    if (totalSeconds <= 0L) return
    val strings = S.social.listenData
    val totalHours = remember(totalSeconds) { toHours(totalSeconds).toInt() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.totalListeningLabel,
            color = DesktopColors.TextTertiary,
            fontSize = 12.sp
        )
        Spacer(Modifier.width(8.dp))
        AnimatedCountText(
            target = totalHours,
            style = numericTextStyle(
                TextStyle(
                    color = DesktopColors.TextGray,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = strings.unitHours,
            color = DesktopColors.TextTertiary,
            fontSize = 12.sp
        )
    }
}

// 排行与今日歌曲接口不含时长与专辑信息，映射到 Track 以复用 TrackRow
private fun RankSong.toTrack(): Track = Track(
    id = id,
    name = name,
    ar = if (artistName.isBlank()) emptyList() else listOf(Artist(id = 0, name = artistName)),
    al = Album(picUrl = coverUrl)
)

private fun TodaySong.toTrack(): Track = Track(
    id = id,
    name = name,
    ar = if (artistName.isBlank()) emptyList() else listOf(Artist(id = 0, name = artistName)),
    al = Album(picUrl = coverUrl)
)
