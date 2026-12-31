package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformNewAlbumsSectionState
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseAlbumStatus
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseUiState

@Composable
internal fun KugouNewReleaseContent(
    state: PlatformNewReleaseUiState.Success,
    albumStatus: PlatformNewReleaseAlbumStatus,
    listState: LazyListState,
    onRetrySongs: () -> Unit,
    onRetryAlbums: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onOpenAlbum: (UnifiedAlbum) -> Unit,
    onTogglePlayAlbum: (UnifiedAlbum) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= PlatformWideBreakpoint
        val songCols = if (isWide) 3 else 2
        val albumCols = if (isWide) 6 else 3
        HoverScrollbarBox(listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PlatformHorizontalPadding,
                    end = PlatformHorizontalPadding,
                    top = 6.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                item(key = "kugou_new_songs") {
                    NewSongsSection(
                        songsState = state.songs,
                        columns = songCols,
                        isWide = isWide,
                        onRetry = onRetrySongs,
                        onPlaySong = onPlaySong
                    )
                }
                item(key = "kugou_new_albums") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = S.home.newAlbumsSection,
                            color = DesktopColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        when (val albums = state.albums) {
                            PlatformNewAlbumsSectionState.Loading -> SectionLoadingBox()
                            PlatformNewAlbumsSectionState.Empty -> PlatformInlineEmpty(S.home.emptyContent)
                            is PlatformNewAlbumsSectionState.Error -> PlatformInlineError(albums.message, onRetryAlbums)
                            is PlatformNewAlbumsSectionState.Success -> {
                                albums.albums.chunked(albumCols).forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        row.forEach { album ->
                                            NewAlbumGridCard(
                                                album = album,
                                                playing = albumStatus.isAlbumPlaying(album),
                                                onOpen = { onOpenAlbum(album) },
                                                onTogglePlay = { onTogglePlayAlbum(album) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(albumCols - row.size) { Spacer(Modifier.weight(1f)) }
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
