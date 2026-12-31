package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumDay
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumsSectionState
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseAlbumStatus
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseUiState
import java.time.LocalDate

@Composable
internal fun QqNewReleaseContent(
    state: PlatformNewReleaseUiState.Success,
    albumStatus: PlatformNewReleaseAlbumStatus,
    listState: LazyListState,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onSelectSongRegion: (MusicRegion) -> Unit,
    onSelectAlbumRegion: (MusicRegion?) -> Unit,
    onPlaySong: (Int) -> Unit,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit
) {
    var selectedDayIndex by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= PlatformWideBreakpoint
        val songCols = if (isWide) 3 else 2
        HoverScrollbarBox(listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PlatformHorizontalPadding,
                    end = PlatformHorizontalPadding,
                    top = 8.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "qq_new_albums") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = S.home.newAlbumsThisWeek,
                                color = DesktopColors.TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.weight(1f))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item(key = "album_region_all") {
                                    PlatformFilterChip(
                                        text = S.home.filterAll,
                                        selected = state.selectedAlbumRegion == null,
                                        onClick = { onSelectAlbumRegion(null) }
                                    )
                                }
                                items(state.albumRegions, key = { it.name }) { region ->
                                    PlatformFilterChip(
                                        text = region.displayLabel(),
                                        selected = state.selectedAlbumRegion == region,
                                        onClick = { onSelectAlbumRegion(region) }
                                    )
                                }
                            }
                        }

                        PlatformContentSwitch(
                            targetState = state.selectedAlbumRegion to state.albums,
                            contentKey = { (region, albums) -> region to albums::class },
                            isLoading = { (_, albums) -> albums is PlatformNewAlbumsSectionState.Loading }
                        ) { (_, albums) ->
                            when (albums) {
                                PlatformNewAlbumsSectionState.Loading -> SectionLoadingBox()
                                PlatformNewAlbumsSectionState.Empty -> PlatformInlineEmpty(S.home.emptyContent)
                                is PlatformNewAlbumsSectionState.Error -> PlatformInlineError(albums.message, onRetryAlbums)
                                is PlatformNewAlbumsSectionState.Success -> {
                                    val days = albums.days.take(5)
                                    if (days.isEmpty()) {
                                        PlatformInlineEmpty(S.home.emptyContent)
                                    } else if (isWide) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            days.forEachIndexed { idx, day ->
                                                AlbumDayColumn(
                                                    day = day,
                                                    isLatest = idx == 0,
                                                    albumStatus = albumStatus,
                                                    onOpenAlbum = onOpenAlbum,
                                                    onTogglePlayAlbum = onTogglePlayAlbum,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            repeat(5 - days.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    } else {
                                        val safeIdx = selectedDayIndex.coerceIn(0, days.lastIndex)
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                days.forEachIndexed { idx, day ->
                                                    val date = parseIsoDateOrNull(day.date)
                                                    val label = date?.dayOfMonth?.toString() ?: day.date
                                                    PlatformFilterChip(
                                                        text = label,
                                                        selected = idx == safeIdx,
                                                        onClick = { selectedDayIndex = idx }
                                                    )
                                                }
                                            }
                                            PlatformContentSwitch(
                                                targetState = days[safeIdx],
                                                contentKey = { it.date }
                                            ) { activeDay ->
                                                AlbumDayGrid(
                                                    day = activeDay,
                                                    isLatest = activeDay.date == days.first().date,
                                                    albumStatus = albumStatus,
                                                    onOpenAlbum = onOpenAlbum,
                                                    onTogglePlayAlbum = onTogglePlayAlbum,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "qq_new_songs") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = S.home.tabNew,
                                color = DesktopColors.TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(state.songRegions, key = { it.name }) { region ->
                                    PlatformFilterChip(
                                        text = region.displayLabel(),
                                        selected = state.selectedSongRegion == region,
                                        onClick = { onSelectSongRegion(region) }
                                    )
                                }
                            }
                        }
                        NewSongsSection(
                            songsState = state.songs,
                            columns = songCols,
                            isWide = isWide,
                            onRetry = onRetrySongs,
                            onPlaySong = onPlaySong,
                            region = state.selectedSongRegion
                        )
                    }
                }
            }
        }
    }
}

private const val DAY_ALBUMS_COLLAPSED = 6

@Composable
private fun AlbumDayColumn(
    day: PlatformNewAlbumDay,
    isLatest: Boolean,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val parsed = remember(day.date) { parseIsoDateOrNull(day.date) }
    val dayText = parsed?.dayOfMonth?.toString() ?: day.date
    val weekdayText = parsed?.let { weekdayLabel(it) }.orEmpty()
    var expanded by rememberSaveable(day.date) { mutableStateOf(false) }
    val expandState = rememberExpandState(expanded)
    val headAlbums = day.albums.take(DAY_ALBUMS_COLLAPSED)
    val extraAlbums = day.albums.drop(DAY_ALBUMS_COLLAPSED)

    Column(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NumericBadgeText(
                    text = dayText,
                    color = if (isLatest) DesktopColors.Accent else DesktopColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black
                )
                Column(Modifier.padding(bottom = 2.dp)) {
                    if (weekdayText.isNotBlank()) {
                        Text(weekdayText, color = DesktopColors.TextGray, fontSize = 10.sp, maxLines = 1)
                    }
                    Text(S.home.newAlbumCount(day.albums.size), color = DesktopColors.TextGray, fontSize = 10.sp, maxLines = 1)
                }
            }
            val first = headAlbums.firstOrNull()
            if (first != null) {
                NewAlbumGridCard(
                    album = first,
                    playing = albumStatus.isAlbumPlaying(first),
                    onOpen = { onOpenAlbum(first) },
                    onTogglePlay = { onTogglePlayAlbum(first) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            headAlbums.drop(1).forEach { album ->
                AlbumCompactRow(album, onOpenAlbum)
            }
        }
        if (extraAlbums.isNotEmpty()) {
            PlatformExpandable(expandState) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    extraAlbums.forEach { album ->
                        AlbumCompactRow(album, onOpenAlbum)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            DayExpandToggle(day.albums.size, expanded) { expanded = !expanded }
        }
    }
}

@Composable
private fun AlbumCompactRow(album: UnifiedAlbum, onOpenAlbum: (UnifiedAlbum) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onOpenAlbum(album) }
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(album.coverUrl, 34.dp, shape = RoundedCornerShape(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = album.name,
                color = DesktopColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = album.artists.joinToString(" / ") { it.name },
                color = DesktopColors.TextGray,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlbumDayGrid(
    day: PlatformNewAlbumDay,
    isLatest: Boolean,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val parsed = remember(day.date) { parseIsoDateOrNull(day.date) }
    val dayText = parsed?.dayOfMonth?.toString() ?: day.date
    val weekdayText = parsed?.let { weekdayLabel(it) }.orEmpty()
    var expanded by rememberSaveable(day.date) { mutableStateOf(false) }
    val expandState = rememberExpandState(expanded)
    val headAlbums = day.albums.take(DAY_ALBUMS_COLLAPSED)
    val extraAlbums = day.albums.drop(DAY_ALBUMS_COLLAPSED)

    Column(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NumericBadgeText(
                    text = dayText,
                    color = if (isLatest) DesktopColors.Accent else DesktopColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black
                )
                if (weekdayText.isNotBlank()) {
                    Text(weekdayText, color = DesktopColors.TextGray, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
                }
                Text(S.home.newAlbumCount(day.albums.size), color = DesktopColors.TextGray, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
            }
            AlbumDayGridRows(headAlbums, albumStatus, onOpenAlbum, onTogglePlayAlbum)
        }
        if (extraAlbums.isNotEmpty()) {
            PlatformExpandable(expandState) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    AlbumDayGridRows(extraAlbums, albumStatus, onOpenAlbum, onTogglePlayAlbum)
                }
            }
            Spacer(Modifier.height(10.dp))
            DayExpandToggle(day.albums.size, expanded) { expanded = !expanded }
        }
    }
}

@Composable
private fun AlbumDayGridRows(
    albums: List<UnifiedAlbum>,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        albums.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { album ->
                    NewAlbumGridCard(
                        album = album,
                        playing = albumStatus.isAlbumPlaying(album),
                        onOpen = { onOpenAlbum(album) },
                        onTogglePlay = { onTogglePlayAlbum(album) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayExpandToggle(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) {
        PlatformContentSwitch(targetState = expanded) { isExp ->
            Text(
                text = if (isExp) S.home.collapse else S.home.viewAllAlbums(count),
                color = DesktopColors.TextGray,
                fontSize = 12.sp
            )
        }
    }
}

// 最新一天不一定是今天，按日期判断
@Composable
private fun weekdayLabel(date: LocalDate): String {
    val label = S.home.weekdayShort(date.dayOfWeek.value)
    return if (date == LocalDate.now()) "${S.home.todayLabel} $label" else label
}
