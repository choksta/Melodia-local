package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.icons.Album
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.TabColorDurationMs
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionSpacing
import com.lin0721.linmusic.feature.home.ui.HomeSectionTitle
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumDay
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumsSectionState
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseAlbumStatus
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseUiState
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformQqNewReleasePage(
    uiState: PlatformNewReleaseUiState,
    albumStatus: PlatformNewReleaseAlbumStatus,
    listState: LazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectSongRegion: (MusicRegion) -> Unit,
    onSelectAlbumRegion: (MusicRegion?) -> Unit,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onAlbumClick: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()
    val h = S.home

    PullToRefreshBox(
        isRefreshing = isRefreshing && uiState !is PlatformNewReleaseUiState.Loading,
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
    ) {
        LookaheadScope {
            CompositionLocalProvider(LocalHomeLookaheadScope provides this) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().then(rememberStateFade(uiState::class)),
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = LocalBottomOverlayInset.current + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(HomeSectionSpacing)
                ) {
                    when (uiState) {
                        PlatformNewReleaseUiState.Loading -> item(key = "loading") { LoadingIndicator() }
                        PlatformNewReleaseUiState.Disabled -> item(key = "disabled") {
                            EmptyState(icon = MelodiaIcons.Album, title = PlatformMessages.searchDisabledError(MusicPlatform.QQ))
                        }
                        PlatformNewReleaseUiState.Empty -> item(key = "empty") {
                            EmptyState(icon = MelodiaIcons.Album, title = h.emptyContent)
                        }
                        is PlatformNewReleaseUiState.Error -> item(key = "error") {
                            ErrorContent(message = uiState.message, onRetry = onRetry)
                        }
                        is PlatformNewReleaseUiState.Success -> {
                            item(key = "qq_albums") {
                                QqWeeklyAlbumsSection(
                                    density = density,
                                    state = uiState.albums,
                                    albumRegions = uiState.albumRegions,
                                    selectedRegion = uiState.selectedAlbumRegion,
                                    albumStatus = albumStatus,
                                    onSelectRegion = onSelectAlbumRegion,
                                    onRetry = onRetryAlbums,
                                    onAlbumClick = onAlbumClick,
                                    onTogglePlayAlbum = onTogglePlayAlbum
                                )
                            }
                            item(key = "qq_songs") {
                                PlatformNewSongsSection(
                                    density = density,
                                    title = h.tabNew,
                                    state = uiState.songs,
                                    songRegions = uiState.songRegions,
                                    selectedRegion = uiState.selectedSongRegion,
                                    onSelectRegion = onSelectSongRegion,
                                    onRetry = onRetrySongs,
                                    onPlaySong = onPlaySong
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QqWeeklyAlbumsSection(
    density: PlatformHomeDensity,
    state: PlatformNewAlbumsSectionState,
    albumRegions: List<MusicRegion>,
    selectedRegion: MusicRegion?,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onSelectRegion: (MusicRegion?) -> Unit,
    onRetry: () -> Unit,
    onAlbumClick: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit
) {
    val h = S.home
    var selectedDayIndex by rememberSaveable { mutableIntStateOf(0) }
    var dayAlbumsExpanded by rememberSaveable(selectedRegion?.name ?: "ALL", selectedDayIndex) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSectionTitle(
            text = h.newAlbumsThisWeek,
            modifier = Modifier.padding(horizontal = HomeEdgePadding)
        )
        val regionLabels = listOf(h.filterAll) + albumRegions.map { it.label() }
        val selectedRegionIndex = if (selectedRegion == null) 0 else (albumRegions.indexOf(selectedRegion) + 1).coerceAtLeast(0)
        PlatformMiniChipRow(
            items = regionLabels,
            selectedIndex = selectedRegionIndex,
            onSelected = { idx ->
                selectedDayIndex = 0
                dayAlbumsExpanded = false
                if (idx == 0) onSelectRegion(null) else albumRegions.getOrNull(idx - 1)?.let(onSelectRegion)
            },
            contentPadding = PaddingValues(horizontal = HomeEdgePadding)
        )

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = HomeEdgePadding)) {
            PlatformContentSwitch(
                targetState = selectedRegion to state,
                contentKey = { (region, section) -> region to section::class },
                isLoading = { (_, section) -> section is PlatformNewAlbumsSectionState.Loading },
                modifier = Modifier.fillMaxWidth()
            ) { (_, currentState) ->
                when (currentState) {
                    PlatformNewAlbumsSectionState.Loading -> NewSectionLoadingPlaceholder()
                    PlatformNewAlbumsSectionState.Empty -> NewSectionEmptyPlaceholder(h.emptyContent)
                    is PlatformNewAlbumsSectionState.Error -> NewSectionErrorPlaceholder(currentState.message, onRetry)
                    is PlatformNewAlbumsSectionState.Success -> {
                        if (currentState.days.isEmpty()) {
                            NewSectionEmptyPlaceholder(h.emptyContent)
                        } else if (density == PlatformHomeDensity.ExpandedLandscape) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                currentState.days.forEach { day ->
                                    QqDayAlbumColumn(
                                        day = day,
                                        albumStatus = albumStatus,
                                        onAlbumClick = onAlbumClick,
                                        onTogglePlayAlbum = onTogglePlayAlbum,
                                        modifier = Modifier.weight(1f).homeReflowBounds()
                                    )
                                }
                            }
                        } else {
                            val safeIdx = selectedDayIndex.coerceIn(0, currentState.days.lastIndex)
                            val columns = when (density) {
                                PlatformHomeDensity.ShortLandscape -> 6
                                PlatformHomeDensity.ExpandedPortrait -> 5
                                else -> 2
                            }
                            val collapsedCount = when (density) {
                                PlatformHomeDensity.ShortLandscape -> 6
                                PlatformHomeDensity.ExpandedPortrait -> 10
                                else -> 4
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    currentState.days.forEachIndexed { idx, day ->
                                        QqDaySelectorChip(
                                            day = day,
                                            selected = idx == safeIdx,
                                            onClick = {
                                                selectedDayIndex = idx
                                                dayAlbumsExpanded = false
                                            },
                                            singleLine = density == PlatformHomeDensity.ShortLandscape,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                PlatformContentSwitch(
                                    targetState = currentState.days[safeIdx],
                                    contentKey = { it.date },
                                    modifier = Modifier.fillMaxWidth()
                                ) { activeDay ->
                                    val expandState = rememberExpandState(dayAlbumsExpanded)
                                    val headAlbums = activeDay.albums.take(collapsedCount)
                                    val tailAlbums = activeDay.albums.drop(collapsedCount)
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            PlatformColumnGrid(
                                                items = headAlbums,
                                                columns = columns,
                                                horizontalSpacing = 12.dp,
                                                verticalSpacing = 14.dp
                                            ) { _, album, itemMod ->
                                                PlatformNewAlbumCard(
                                                    album = album,
                                                    isPlaying = albumStatus.isAlbumPlaying(album),
                                                    onClick = { onAlbumClick(album) },
                                                    onPlay = { onTogglePlayAlbum(album) },
                                                    modifier = itemMod.homeReflowBounds()
                                                )
                                            }
                                            if (tailAlbums.isNotEmpty()) {
                                                PlatformExpandable(state = expandState) {
                                                    PlatformColumnGrid(
                                                        items = tailAlbums,
                                                        columns = columns,
                                                        horizontalSpacing = 12.dp,
                                                        verticalSpacing = 14.dp,
                                                        modifier = Modifier.padding(top = 14.dp)
                                                    ) { _, album, itemMod ->
                                                        PlatformNewAlbumCard(
                                                            album = album,
                                                            isPlaying = albumStatus.isAlbumPlaying(album),
                                                            onClick = { onAlbumClick(album) },
                                                            onPlay = { onTogglePlayAlbum(album) },
                                                            modifier = itemMod
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (activeDay.albums.size > collapsedCount) {
                                            PlatformMoreRow(
                                                text = if (dayAlbumsExpanded) h.collapse else h.viewAllAlbums(activeDay.albums.size),
                                                onClick = { dayAlbumsExpanded = !dayAlbumsExpanded }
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
    }
}

@Composable
private fun QqDaySelectorChip(
    day: PlatformNewAlbumDay,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false
) {
    val parsed = parseLocalDate(day.date)
    val dayNumber = parsed?.dayOfMonth?.toString() ?: day.date.takeLast(2)
    val label = dayLabel(parsed)
    val colorSpec = uiTween<Color>(TabColorDurationMs)
    val bgColor by animateColorAsState(
        targetValue = if (selected) MelodiaColors.Accent else MelodiaColors.Overlay.copy(alpha = 0.08f),
        animationSpec = colorSpec,
        label = "day_chip_bg"
    )
    val titleColor by animateColorAsState(
        targetValue = if (selected) MelodiaColors.OnAccent else MelodiaColors.TextPrimary,
        animationSpec = colorSpec,
        label = "day_chip_title"
    )
    val subColor by animateColorAsState(
        targetValue = if (selected) MelodiaColors.OnAccent.copy(alpha = 0.85f) else MelodiaColors.TextSecondary,
        animationSpec = colorSpec,
        label = "day_chip_sub"
    )
    val chipModifier = modifier
        .clip(RoundedCornerShape(10.dp))
        .background(bgColor)
        .clickable(onClick = onClick)
    val texts: @Composable () -> Unit = {
        if (label.isNotBlank()) {
            Text(
                text = label,
                color = subColor,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
        Text(
            text = dayNumber,
            color = titleColor,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = S.home.newAlbumCount(day.albums.size),
            color = subColor,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    if (singleLine) {
        Row(
            modifier = chipModifier.height(40.dp).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) { texts() }
    } else {
        Column(
            modifier = chipModifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) { texts() }
    }
}

private const val DAY_COLUMN_COLLAPSED = 6

@Composable
private fun QqDayAlbumColumn(
    day: PlatformNewAlbumDay,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onAlbumClick: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val parsed = parseLocalDate(day.date)
    val dayNumber = parsed?.dayOfMonth?.toString() ?: day.date.takeLast(2)
    val isToday = parsed == LocalDate.now()
    var expanded by rememberSaveable(day.date) { mutableStateOf(false) }
    val expandState = rememberExpandState(expanded)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = dayNumber,
                    color = if (isToday) MelodiaColors.Accent else MelodiaColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 26.sp
                )
                Column {
                    Text(
                        text = dayLabel(parsed),
                        color = MelodiaColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = S.home.newAlbumCount(day.albums.size),
                        color = MelodiaColors.TextSecondary,
                        fontSize = 10.5.sp,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(if (isToday) MelodiaColors.Accent else MelodiaColors.Overlay.copy(alpha = 0.16f))
            )
        }
        val first = day.albums.firstOrNull()
        if (first != null) {
            PlatformNewAlbumCard(
                album = first,
                isPlaying = albumStatus.isAlbumPlaying(first),
                onClick = { onAlbumClick(first) },
                onPlay = { onTogglePlayAlbum(first) }
            )
        }
        val headRows = day.albums.take(DAY_COLUMN_COLLAPSED).drop(1)
        val tailRows = day.albums.drop(DAY_COLUMN_COLLAPSED)
        headRows.forEach { album ->
            QqDayAlbumMiniRow(album = album, onClick = { onAlbumClick(album) })
        }
        if (tailRows.isNotEmpty()) {
            Column {
                PlatformExpandable(state = expandState) {
                    Column(modifier = Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        tailRows.forEach { album ->
                            QqDayAlbumMiniRow(album = album, onClick = { onAlbumClick(album) })
                        }
                    }
                }
                PlatformMoreRow(
                    text = if (expanded) S.home.collapse else S.home.viewAllAlbums(day.albums.size),
                    onClick = { expanded = !expanded }
                )
            }
        }
    }
}

@Composable
private fun QqDayAlbumMiniRow(
    album: UnifiedAlbum,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PlatformCoverImage(
            url = album.coverUrl,
            contentDescription = album.name,
            modifier = Modifier.size(36.dp),
            cornerRadius = 5.dp,
            sizeParam = "200y200"
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = album.artists.joinToString("/") { it.name },
                color = MelodiaColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun parseLocalDate(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.trim().take(10)) }.getOrNull()

@Composable
private fun dayLabel(date: LocalDate?): String {
    if (date == null) return ""
    val h = S.home
    return if (date == LocalDate.now()) h.todayLabel else h.weekdayShort(date.dayOfWeek.value)
}
