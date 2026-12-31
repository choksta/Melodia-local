package com.lin0721.linmusic.feature.search.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.localmusic.data.LocalSearchAlbumItem
import com.lin0721.linmusic.core.localmusic.data.LocalSearchArtistItem
import com.lin0721.linmusic.core.localmusic.data.LocalSearchCatalog
import com.lin0721.linmusic.core.localmusic.data.LocalSearchSongItem
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.EntityCoverShape
import com.lin0721.linmusic.core.ui.components.EntityRow
import com.lin0721.linmusic.core.ui.components.EntityRowData
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.SearchOff
import com.lin0721.linmusic.feature.localmusic.domain.LocalLibraryIndex
import com.lin0721.linmusic.feature.localmusic.domain.LocalTrack
import com.lin0721.linmusic.feature.localmusic.domain.albumTitle
import com.lin0721.linmusic.feature.localmusic.domain.queueSongId
import com.lin0721.linmusic.feature.localmusic.ui.components.LocalSectionHeader
import com.lin0721.linmusic.feature.localmusic.ui.components.rememberLocalCoverUrl
import com.lin0721.linmusic.feature.player.ui.formatTime
import com.lin0721.linmusic.feature.search.store.LocalSearchUiState

internal fun LocalLibraryIndex.toSearchCatalog(): LocalSearchCatalog = LocalSearchCatalog(
    songs = tracks.map { track ->
        LocalSearchSongItem(
            id = track.uri.toString(),
            title = track.title,
            artist = track.artist,
            album = track.albumTitle
        )
    },
    albums = knownAlbums.map { album ->
        LocalSearchAlbumItem(
            key = album.key,
            name = album.name,
            artist = album.artist,
            trackCount = album.tracks.size
        )
    },
    artists = artists.map { artist ->
        LocalSearchArtistItem(
            name = artist.name,
            trackCount = artist.tracks.size,
            albumCount = artist.albumCount
        )
    }
)

@Composable
internal fun LocalSearchResultsContent(
    state: LocalSearchUiState,
    localIndex: LocalLibraryIndex,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTracks: (List<LocalTrack>, LocalTrack) -> Unit,
    onSwipeToQueue: (LocalTrack) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit
) {
    val strings = S.localMusic
    if (state.query.isBlank()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = MelodiaIcons.Search,
                title = strings.searchLibraryPlaceholder
            )
        }
        return
    }

    val result = state.result
    if (result.isEmpty) {
        if (!state.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = MelodiaIcons.SearchOff,
                    title = strings.searchEmptyTitle,
                    subtitle = strings.searchEmptySubtitle
                )
            }
        }
        return
    }

    val tracksByUri = remember(localIndex) {
        localIndex.tracks.associateBy { it.uri.toString() }
    }
    val matchedTracks = remember(result.songs, tracksByUri) {
        result.songs.mapNotNull { tracksByUri[it.id] }
    }
    // 结果变化时从顶部开始，返回页面时恢复离开前的位置
    val listState = rememberSaveable(result, saver = LazyListState.Saver) { LazyListState() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomOverlayInset.current + 16.dp)
    ) {
        if (result.songs.isNotEmpty()) {
            item(key = "local_songs_header") {
                LocalSectionHeader(title = strings.searchSectionSongs(result.songs.size))
            }
            items(result.songs, key = { "local_song_${it.id}" }) { songItem ->
                val matchedTrack = tracksByUri[songItem.id]
                val coverUrl = rememberLocalCoverUrl(matchedTrack?.uri)
                val displayArtist = strings.displayArtist(songItem.artist)
                SongRow(
                    data = SongRowData(
                        id = matchedTrack?.let { it.songId ?: it.mediaStoreId } ?: songItem.id.hashCode().toLong(),
                        title = songItem.title,
                        artist = strings.trackSubtitle(displayArtist, songItem.album),
                        coverUrl = coverUrl,
                        durationText = matchedTrack?.durationMs?.takeIf { it > 0 }?.let(::formatTime),
                        copyArtist = displayArtist,
                        qualitySongId = matchedTrack?.songId,
                        localQualityLevel = matchedTrack?.qualityLevel,
                        checkAvailability = false
                    ),
                    isActive = matchedTrack != null && currentTrackId == matchedTrack.queueSongId.toString(),
                    isPlaying = isPlaying,
                    copyable = true,
                    showDownloadBadge = false,
                    onClick = {
                        val target = matchedTrack ?: return@SongRow
                        onPlayTracks(matchedTracks, target)
                    },
                    onSwipeToQueue = matchedTrack?.let { target -> { onSwipeToQueue(target) } }
                )
            }
        }

        if (result.albums.isNotEmpty()) {
            item(key = "local_albums_header") {
                LocalSectionHeader(title = strings.searchSectionAlbums(result.albums.size))
            }
            items(result.albums, key = { "local_album_${it.key}" }) { album ->
                val coverUrl = rememberLocalCoverUrl(localIndex.album(album.key)?.coverSourceUri)
                EntityRow(
                    data = EntityRowData(
                        id = album.key.hashCode().toLong(),
                        title = strings.displayAlbum(album.name),
                        subtitle = strings.albumSummary(strings.displayArtist(album.artist), album.trackCount),
                        coverUrl = coverUrl,
                        coverShape = EntityCoverShape.Rounded
                    ),
                    onClick = { onAlbumClick(album.key) }
                )
            }
        }

        if (result.artists.isNotEmpty()) {
            item(key = "local_artists_header") {
                LocalSectionHeader(title = strings.searchSectionArtists(result.artists.size))
            }
            items(result.artists, key = { "local_artist_${it.name}" }) { artist ->
                val coverUrl = rememberLocalCoverUrl(localIndex.artist(artist.name)?.tracks?.firstOrNull()?.uri)
                EntityRow(
                    data = EntityRowData(
                        id = artist.name.hashCode().toLong(),
                        title = strings.displayArtist(artist.name),
                        subtitle = strings.artistLibrarySummary(artist.trackCount, artist.albumCount),
                        coverUrl = coverUrl,
                        coverShape = EntityCoverShape.Circle
                    ),
                    onClick = { onArtistClick(artist.name) }
                )
            }
        }
    }
}
