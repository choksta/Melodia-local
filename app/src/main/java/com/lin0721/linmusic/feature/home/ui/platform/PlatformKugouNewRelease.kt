package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.UnifiedFollowNewAlbum
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSong
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.icons.Album
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionSpacing
import com.lin0721.linmusic.feature.home.ui.HomeSectionTitle
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewContent
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewStatus
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewUiState
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumsSectionState
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseAlbumStatus
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseUiState
import com.lin0721.linmusic.feature.music.ui.PlatformNewSongsSectionState
import com.lin0721.linmusic.feature.playlist.ui.PlaylistImportState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformKugouNewReleasePage(
    uiState: PlatformNewReleaseUiState,
    albumStatus: PlatformNewReleaseAlbumStatus,
    supportsFollowNew: Boolean,
    followNewSelected: Boolean,
    onFollowNewSelectedChanged: (Boolean) -> Unit,
    followNewUiState: PlatformFollowNewUiState,
    followNewStatus: PlatformFollowNewStatus,
    followNewImportState: PlaylistImportState,
    listState: LazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onAlbumClick: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    onRetryFollowNew: () -> Unit,
    onLoadMoreFollowNew: () -> Unit,
    onFollowAlbumClick: (UnifiedFollowNewAlbum) -> Unit,
    onFollowTogglePlay: (UnifiedFollowNewAlbum) -> Unit,
    onFollowAddToPlayNext: (UnifiedFollowNewAlbum) -> Unit,
    onFollowPrepareImportTargets: (onReady: () -> Unit) -> Unit,
    onFollowAddToPlaylist: (UnifiedFollowNewAlbum, PlaylistId) -> Unit,
    onFollowCreatePlaylistAndAdd: (UnifiedFollowNewAlbum, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()
    val h = S.home

    PlatformContentSwitch(
        targetState = supportsFollowNew && followNewSelected,
        contentKey = { it },
        modifier = modifier.fillMaxSize()
    ) { followNew ->
        if (followNew) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                PlatformSectionTabRow(
                    items = listOf(h.newSongsAllTab, h.followedArtistsTab),
                    selectedIndex = 1,
                    onSelected = { idx -> onFollowNewSelectedChanged(idx == 1) },
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
                PlatformFollowNewContent(
                    platform = MusicPlatform.KUGOU,
                    uiState = followNewUiState,
                    status = followNewStatus,
                    importState = followNewImportState,
                    onRetry = onRetryFollowNew,
                    onLoadMore = onLoadMoreFollowNew,
                    onAlbumClick = onFollowAlbumClick,
                    onTogglePlay = onFollowTogglePlay,
                    onAddToPlayNext = onFollowAddToPlayNext,
                    onPrepareImportTargets = onFollowPrepareImportTargets,
                    onAddToPlaylist = onFollowAddToPlaylist,
                    onCreatePlaylistAndAdd = onFollowCreatePlaylistAndAdd,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing && uiState !is PlatformNewReleaseUiState.Loading,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LookaheadScope {
                    CompositionLocalProvider(LocalHomeLookaheadScope provides this) {
                        val stateFade = rememberStateFade(uiState::class)
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = 8.dp,
                                bottom = LocalBottomOverlayInset.current + 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(HomeSectionSpacing)
                        ) {
                            if (supportsFollowNew) {
                                item(key = "kugou_new_tabs") {
                                    PlatformSectionTabRow(
                                        items = listOf(h.newSongsAllTab, h.followedArtistsTab),
                                        selectedIndex = 0,
                                        onSelected = { idx -> onFollowNewSelectedChanged(idx == 1) }
                                    )
                                }
                            }

                            when (uiState) {
                                PlatformNewReleaseUiState.Loading -> item(key = "loading") { LoadingIndicator() }
                                PlatformNewReleaseUiState.Disabled -> item(key = "disabled") {
                                    EmptyState(icon = MelodiaIcons.Album, title = PlatformMessages.searchDisabledError(MusicPlatform.KUGOU))
                                }
                                PlatformNewReleaseUiState.Empty -> item(key = "empty") {
                                    EmptyState(icon = MelodiaIcons.Album, title = h.emptyContent)
                                }
                                is PlatformNewReleaseUiState.Error -> item(key = "error") {
                                    ErrorContent(message = uiState.message, onRetry = onRetry)
                                }
                                is PlatformNewReleaseUiState.Success -> {
                                    item(key = "kugou_songs") {
                                        Box(stateFade) {
                                            PlatformNewSongsSection(
                                                density = density,
                                                title = null,
                                                state = uiState.songs,
                                                songRegions = emptyList(),
                                                selectedRegion = uiState.selectedSongRegion,
                                                onSelectRegion = {},
                                                onRetry = onRetrySongs,
                                                onPlaySong = onPlaySong
                                            )
                                        }
                                    }
                                    item(key = "kugou_albums") {
                                        Box(stateFade) {
                                            KugouAlbumsSection(
                                                density = density,
                                                state = uiState.albums,
                                                albumStatus = albumStatus,
                                                onRetry = onRetryAlbums,
                                                onAlbumClick = onAlbumClick,
                                                onTogglePlayAlbum = onTogglePlayAlbum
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
private fun KugouAlbumsSection(
    density: PlatformHomeDensity,
    state: PlatformNewAlbumsSectionState,
    albumStatus: PlatformNewReleaseAlbumStatus,
    onRetry: () -> Unit,
    onAlbumClick: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit
) {
    val columns = when (density) {
        PlatformHomeDensity.Compact -> 3
        PlatformHomeDensity.ExpandedPortrait -> 5
        PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 6
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeSectionTitle(
            text = S.home.newAlbumsSection,
            modifier = Modifier.padding(horizontal = HomeEdgePadding)
        )
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = HomeEdgePadding)) {
            when (state) {
                PlatformNewAlbumsSectionState.Loading -> NewSectionLoadingPlaceholder()
                PlatformNewAlbumsSectionState.Empty -> NewSectionEmptyPlaceholder(S.home.emptyContent)
                is PlatformNewAlbumsSectionState.Error -> NewSectionErrorPlaceholder(state.message, onRetry)
                is PlatformNewAlbumsSectionState.Success -> {
                    PlatformColumnGrid(
                        items = state.albums,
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
                }
            }
        }
    }
}

@Composable
internal fun PlatformNewSongsSection(
    density: PlatformHomeDensity,
    title: String?,
    state: PlatformNewSongsSectionState,
    songRegions: List<MusicRegion>,
    selectedRegion: MusicRegion,
    onSelectRegion: (MusicRegion) -> Unit,
    onRetry: () -> Unit,
    onPlaySong: (Int) -> Unit
) {
    val h = S.home
    val columns = when (density) {
        PlatformHomeDensity.Compact -> 1
        PlatformHomeDensity.ExpandedPortrait -> 2
        PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 3
    }
    val collapsedCount = when (density) {
        PlatformHomeDensity.Compact -> 6
        PlatformHomeDensity.ExpandedPortrait -> 8
        PlatformHomeDensity.ShortLandscape -> 6
        PlatformHomeDensity.ExpandedLandscape -> 12
    }
    var expanded by rememberSaveable(title ?: "kugou_new_songs", selectedRegion.name) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!title.isNullOrBlank()) {
            HomeSectionTitle(
                text = title,
                modifier = Modifier.padding(horizontal = HomeEdgePadding)
            )
        }
        if (songRegions.isNotEmpty()) {
            val labels = songRegions.map { it.label() }
            val selectedIdx = songRegions.indexOf(selectedRegion).coerceAtLeast(0)
            PlatformMiniChipRow(
                items = labels,
                selectedIndex = selectedIdx,
                onSelected = { idx ->
                    expanded = false
                    songRegions.getOrNull(idx)?.let(onSelectRegion)
                },
                contentPadding = PaddingValues(horizontal = HomeEdgePadding)
            )
        }
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = HomeEdgePadding)) {
            PlatformContentSwitch(
                targetState = selectedRegion to state,
                contentKey = { (region, section) -> region to section::class },
                isLoading = { (_, section) -> section is PlatformNewSongsSectionState.Loading },
                modifier = Modifier.fillMaxWidth()
            ) { (_, currentState) ->
                when (currentState) {
                    PlatformNewSongsSectionState.Loading -> NewSectionLoadingPlaceholder()
                    PlatformNewSongsSectionState.Empty -> NewSectionEmptyPlaceholder(h.emptyContent)
                    is PlatformNewSongsSectionState.Error -> NewSectionErrorPlaceholder(currentState.message, onRetry)
                    is PlatformNewSongsSectionState.Success -> {
                        val expandState = rememberExpandState(expanded)
                        val head = currentState.songs.take(collapsedCount)
                        val tail = currentState.songs.drop(collapsedCount)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                PlatformColumnGrid(
                                    items = head,
                                    columns = columns,
                                    horizontalSpacing = 14.dp,
                                    verticalSpacing = 4.dp
                                ) { index, song, itemMod ->
                                    PlatformNewSongRow(
                                        song = song,
                                        onClick = { onPlaySong(index) },
                                        modifier = itemMod.homeReflowBounds()
                                    )
                                }
                                if (tail.isNotEmpty()) {
                                    PlatformExpandable(state = expandState) {
                                        PlatformColumnGrid(
                                            items = tail,
                                            columns = columns,
                                            horizontalSpacing = 14.dp,
                                            verticalSpacing = 4.dp,
                                            modifier = Modifier.padding(top = 4.dp)
                                        ) { index, song, itemMod ->
                                            PlatformNewSongRow(
                                                song = song,
                                                onClick = { onPlaySong(index + collapsedCount) },
                                                modifier = itemMod
                                            )
                                        }
                                    }
                                }
                            }
                            if (currentState.songs.size > collapsedCount) {
                                PlatformMoreRow(
                                    text = if (expanded) h.collapse else h.viewAllSongs(currentState.songs.size),
                                    onClick = { expanded = !expanded }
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
private fun PlatformNewSongRow(
    song: UnifiedNewSong,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PlatformCoverImage(
            url = song.track.coverUrl,
            contentDescription = song.track.name,
            modifier = Modifier.size(48.dp),
            cornerRadius = 6.dp,
            sizeParam = "200y200"
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = song.track.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (song.tag.isNotBlank()) {
                    Text(
                        text = song.tag,
                        color = MelodiaColors.AccentText,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MelodiaColors.Accent.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                Text(
                    text = song.track.artistNames,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (song.publishDate.isNotBlank()) {
            Text(
                text = formatShortMonthDay(song.publishDate),
                color = MelodiaColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun PlatformNewAlbumCard(
    album: UnifiedAlbum,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.pressable(MelodiaPress.Card, onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            PlatformCoverImage(
                url = album.coverUrl,
                contentDescription = album.name,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = RadiusCompact,
                sizeParam = "300y300"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onPlay)
                    .clip(CircleShape)
                    .background(if (isPlaying) MelodiaColors.Accent else MelodiaColors.Scrim.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) MelodiaIcons.Pause else MelodiaIcons.Play,
                    contentDescription = if (isPlaying) S.explore.newWorks.pauseDesc else S.explore.newWorks.playDesc,
                    tint = if (isPlaying) MelodiaColors.OnAccent else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Text(
            text = album.name,
            color = MelodiaColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp)
        )
        Text(
            text = album.artists.joinToString("/") { it.name },
            color = MelodiaColors.TextSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun NewSectionLoadingPlaceholder() {
    Box(
        modifier = Modifier.fillMaxWidth().height(120.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = MelodiaColors.Accent,
            strokeWidth = 2.dp,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
internal fun NewSectionEmptyPlaceholder(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.Overlay.copy(alpha = 0.05f))
            .padding(vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = message, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
    }
}

@Composable
internal fun NewSectionErrorPlaceholder(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.Overlay.copy(alpha = 0.05f))
            .padding(vertical = 24.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(text = message, color = MelodiaColors.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        MelodiaButton(onClick = onRetry) { Text(S.common.retry) }
    }
}
