package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.UnifiedFollowNewAlbum
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSong
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverReveal
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.home.PlatformFollowNewTab
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewStatus
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewUiState
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseAlbumStatus
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseUiState
import com.lin0721.linmusic.feature.music.ui.PlatformNewSongsSectionState
import com.lin0721.linmusic.feature.playlist.ui.PlaylistImportState

private const val NEW_SONGS_COLLAPSED_WIDE = 12
private const val NEW_SONGS_COLLAPSED_NARROW = 8

@Composable
fun PlatformNewReleasePage(
    platform: MusicPlatform,
    uiState: PlatformNewReleaseUiState,
    albumStatus: PlatformNewReleaseAlbumStatus,
    listState: LazyListState,
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    onRetry: () -> Unit,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onSelectSongRegion: (MusicRegion) -> Unit,
    onSelectAlbumRegion: (MusicRegion?) -> Unit,
    onPlaySong: (Int) -> Unit,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    followNewState: PlatformFollowNewUiState,
    followNewStatus: PlatformFollowNewStatus,
    followNewImportState: PlaylistImportState,
    followNewGridState: LazyGridState,
    onFollowNewRetry: () -> Unit,
    onFollowNewLoadMore: () -> Unit,
    onFollowNewAlbumClick: (UnifiedFollowNewAlbum) -> Unit,
    onFollowNewTogglePlay: (UnifiedFollowNewAlbum) -> Unit,
    onFollowNewAddToPlayNext: (UnifiedFollowNewAlbum) -> Unit,
    onFollowNewPrepareImportTargets: (onReady: () -> Unit) -> Unit,
    onFollowNewAddToPlaylist: (UnifiedFollowNewAlbum, PlaylistId) -> Unit,
    onFollowNewCreatePlaylistAndAdd: (UnifiedFollowNewAlbum, String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (platform == MusicPlatform.KUGOU) {
        Column(modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlatformHorizontalPadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlatformTabHeading(
                    text = S.home.newSongsAllTab,
                    selected = selectedSubTab == 0,
                    onClick = { onSelectSubTab(0) },
                    fontSize = 18.sp
                )
                PlatformTabHeading(
                    text = S.home.followedArtistsTab,
                    selected = selectedSubTab == 1,
                    onClick = { onSelectSubTab(1) },
                    fontSize = 18.sp
                )
            }
            PlatformContentSwitch(
                targetState = selectedSubTab,
                modifier = Modifier.weight(1f)
            ) { tab ->
                if (tab == 1) {
                    PlatformFollowNewTab(
                        platform = platform,
                        uiState = followNewState,
                        status = followNewStatus,
                        importState = followNewImportState,
                        gridState = followNewGridState,
                        onRetry = onFollowNewRetry,
                        onLoadMore = onFollowNewLoadMore,
                        onAlbumClick = onFollowNewAlbumClick,
                        onTogglePlay = onFollowNewTogglePlay,
                        onAddToPlayNext = onFollowNewAddToPlayNext,
                        onPrepareImportTargets = onFollowNewPrepareImportTargets,
                        onAddToPlaylist = onFollowNewAddToPlaylist,
                        onCreatePlaylistAndAdd = onFollowNewCreatePlaylistAndAdd,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    NewReleaseBody(
                        platform = platform,
                        uiState = uiState,
                        albumStatus = albumStatus,
                        listState = listState,
                        onRetry = onRetry,
                        onRetrySongs = onRetrySongs,
                        onRetryAlbums = onRetryAlbums,
                        onSelectSongRegion = onSelectSongRegion,
                        onSelectAlbumRegion = onSelectAlbumRegion,
                        onPlaySong = onPlaySong,
                        onOpenAlbum = onOpenAlbum,
                        onTogglePlayAlbum = onTogglePlayAlbum,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    } else {
        NewReleaseBody(
            platform = platform,
            uiState = uiState,
            albumStatus = albumStatus,
            listState = listState,
            onRetry = onRetry,
            onRetrySongs = onRetrySongs,
            onRetryAlbums = onRetryAlbums,
            onSelectSongRegion = onSelectSongRegion,
            onSelectAlbumRegion = onSelectAlbumRegion,
            onPlaySong = onPlaySong,
            onOpenAlbum = onOpenAlbum,
            onTogglePlayAlbum = onTogglePlayAlbum,
            modifier = modifier.fillMaxSize()
        )
    }
}

@Composable
private fun NewReleaseBody(
    platform: MusicPlatform,
    uiState: PlatformNewReleaseUiState,
    albumStatus: PlatformNewReleaseAlbumStatus,
    listState: LazyListState,
    onRetry: () -> Unit,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onSelectSongRegion: (MusicRegion) -> Unit,
    onSelectAlbumRegion: (MusicRegion?) -> Unit,
    onPlaySong: (Int) -> Unit,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    AnimatedContent(
        targetState = uiState,
        contentKey = { it::class },
        transitionSpec = { motion.crossfade() },
        label = "platform_new_release_state",
        modifier = modifier
    ) { state ->
        when (state) {
            PlatformNewReleaseUiState.Loading -> HomeTabLoading()
            PlatformNewReleaseUiState.Disabled -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(PlatformMessages.searchDisabledError(platform), color = DesktopColors.TextGray)
            }
            PlatformNewReleaseUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(S.home.emptyContent, color = DesktopColors.TextGray)
            }
            is PlatformNewReleaseUiState.Error -> HomeTabError(state.message, onRetry)
            is PlatformNewReleaseUiState.Success -> {
                if (platform == MusicPlatform.QQ) {
                    QqNewReleaseContent(
                        state = state,
                        albumStatus = albumStatus,
                        listState = listState,
                        onRetrySongs = onRetrySongs,
                        onRetryAlbums = onRetryAlbums,
                        onSelectSongRegion = onSelectSongRegion,
                        onSelectAlbumRegion = onSelectAlbumRegion,
                        onPlaySong = onPlaySong,
                        onOpenAlbum = onOpenAlbum,
                        onTogglePlayAlbum = onTogglePlayAlbum
                    )
                } else {
                    KugouNewReleaseContent(
                        state = state,
                        albumStatus = albumStatus,
                        listState = listState,
                        onRetrySongs = onRetrySongs,
                        onRetryAlbums = onRetryAlbums,
                        onPlaySong = onPlaySong,
                        onOpenAlbum = onOpenAlbum,
                        onTogglePlayAlbum = onTogglePlayAlbum
                    )
                }
            }
        }
    }
}

@Composable
internal fun NewSongsSection(
    songsState: PlatformNewSongsSectionState,
    columns: Int,
    isWide: Boolean,
    onRetry: () -> Unit,
    onPlaySong: (Int) -> Unit,
    region: MusicRegion? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val expandState = rememberExpandState(expanded)
    val collapsedLimit = if (isWide) NEW_SONGS_COLLAPSED_WIDE else NEW_SONGS_COLLAPSED_NARROW
    PlatformContentSwitch(
        targetState = region to songsState,
        contentKey = { (region, state) -> region to state::class },
        isLoading = { (_, state) -> state is PlatformNewSongsSectionState.Loading }
    ) { (_, target) ->
        when (target) {
            PlatformNewSongsSectionState.Loading -> SectionLoadingBox()
            PlatformNewSongsSectionState.Empty -> PlatformInlineEmpty(S.home.emptyContent)
            is PlatformNewSongsSectionState.Error -> PlatformInlineError(target.message, onRetry)
            is PlatformNewSongsSectionState.Success -> {
                val allSongs = target.songs
                val headSongs = allSongs.take(collapsedLimit)
                val extraSongs = allSongs.drop(collapsedLimit)
                Column {
                    NewSongRows(headSongs, columns, indexOffset = 0, onPlaySong = onPlaySong)
                    if (extraSongs.isNotEmpty()) {
                        PlatformExpandable(expandState) {
                            Column {
                                Spacer(Modifier.height(4.dp))
                                NewSongRows(extraSongs, columns, indexOffset = collapsedLimit, onPlaySong = onPlaySong)
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { expanded = !expanded }) {
                                PlatformContentSwitch(targetState = expanded) { isExp ->
                                    Text(
                                        text = if (isExp) S.home.collapse else S.home.viewAllSongs(allSongs.size),
                                        color = DesktopColors.TextGray,
                                        fontSize = 12.sp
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
private fun NewSongRows(
    songs: List<UnifiedNewSong>,
    columns: Int,
    indexOffset: Int,
    onPlaySong: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        songs.chunked(columns).forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                row.forEachIndexed { colIdx, item ->
                    val idx = indexOffset + rowIdx * columns + colIdx
                    NewSongRow(
                        song = item,
                        onPlay = { onPlaySong(idx) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun NewSongRow(
    song: UnifiedNewSong,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    PlatformSongRow(
        coverUrl = song.track.coverUrl,
        title = song.track.name,
        artist = song.track.artistNames,
        track = song.track,
        badgeText = song.tag.takeIf { it.isNotBlank() },
        onPlay = onPlay,
        modifier = modifier,
        trailing = {
            val dateText = formatMonthDay(song.publishDate)
            if (dateText.isNotBlank()) {
                Text(
                    text = dateText,
                    color = DesktopColors.TextGray,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    )
}

@Composable
internal fun NewAlbumGridCard(
    album: UnifiedAlbum,
    playing: Boolean,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        modifier = modifier
            .hoverable(interaction)
            .clip(RoundedCornerShape(PlatformInnerRadius))
            .clickable(onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box {
            Cover(
                url = album.coverUrl,
                size = 140.dp,
                shape = RoundedCornerShape(PlatformInnerRadius),
                modifier = Modifier.fillMaxWidth().aspectRatio(1f)
            )
            HoverReveal(
                revealed = hovered || playing,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
            ) {
                PlatformAccentPlayButton(
                    size = 32.dp,
                    description = if (playing) S.playlist.pauseDesc else S.desktop.homePlayTitleDesc(album.name),
                    icon = if (playing) MelodiaIcons.Pause else MelodiaIcons.Play,
                    onClick = onTogglePlay
                )
            }
        }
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

@Composable
internal fun SectionLoadingBox() {
    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = DesktopColors.Accent)
    }
}
