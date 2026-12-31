package com.lin0721.linmusic.desktop.ui.profile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedCollectedAlbum
import com.lin0721.linmusic.core.platform.repository.UnifiedUserPlaylist
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.theme.paneBackdrop
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.shell.DesktopNavigator
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.profile.ui.PlatformProfileTab
import com.lin0721.linmusic.feature.profile.ui.PlatformProfileUiState
import com.lin0721.linmusic.feature.profile.ui.PlatformProfileViewModel

private val ProfileContentPadding = 24.dp
private val ArtistCardWidth = 168.dp

@Composable
fun PlatformProfilePage(
    viewModel: PlatformProfileViewModel,
    platform: MusicPlatform = viewModel.platform,
    controller: PlaybackController? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    when (val state = uiState) {
        PlatformProfileUiState.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = DesktopColors.Accent)
        }
        PlatformProfileUiState.NoAccount -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PlatformMessages.platformNoAccountTitle(platform), color = DesktopColors.TextGray, fontSize = 14.sp)
        }
        is PlatformProfileUiState.Success -> PlatformProfileContent(
            state = state,
            platform = platform,
            viewModel = viewModel,
            controller = controller,
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlatformProfileContent(
    state: PlatformProfileUiState.Success,
    platform: MusicPlatform,
    viewModel: PlatformProfileViewModel,
    controller: PlaybackController?,
    modifier: Modifier = Modifier
) {
    val navigator = LocalDesktopNavigator.current
    val info = state.userInfo
    val listState = rememberLazyListState()
    val nowPlayingState = controller?.nowPlaying?.collectAsState()
    val currentSongId = nowPlayingState?.value?.songId
    val heroColor by rememberHeroColor(info.accountId.canonical, info.avatarUrl)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = playlistColumns(maxWidth)
        HoverScrollbarBox(listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "header") {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(heroColor, DesktopColors.PageFill)))
                    ) {
                        ProfileHero(
                            avatarUrl = info.avatarUrl,
                            nickname = info.nickname,
                            signature = info.signature,
                            overline = {
                                Text(
                                    platform.displayName,
                                    color = DesktopColors.TextGray,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        ) {
                            if (info.vipLabel.isNotBlank()) VipBadge(info.vipLabel)
                            val playlistCount = state.subcount?.playlistCount?.takeIf { it > 0 } ?: state.playlists.size
                            if (PlatformProfileTab.PLAYLIST in state.tabs && (state.subcount != null || state.playlistTab.loaded)) {
                                StatText(playlistCount.toLong(), S.common.linkTypePlaylist, null)
                            }
                            if (PlatformProfileTab.ALBUM in state.tabs && state.albumTab.loaded) {
                                StatText((state.albumTab.items?.size ?: 0).toLong(), S.common.linkTypeAlbum, null)
                            }
                            val artistCount = state.subcount?.artistCount?.takeIf { it > 0 } ?: state.artistTab.items?.size
                            if (PlatformProfileTab.ARTIST in state.tabs && artistCount != null) {
                                StatText(artistCount.toLong(), S.common.linkTypeArtist, null)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }

                stickyHeader(key = "tabs") {
                    TabBar(
                        tabs = state.tabs,
                        selected = state.selectedTab,
                        label = { tabLabel(it) },
                        onSelect = viewModel::selectTab,
                        modifier = Modifier.fillMaxWidth()
                            .paneBackdrop(DesktopColors.Pane)
                            .padding(horizontal = ProfileContentPadding, vertical = 12.dp)
                    )
                }

                when (state.selectedTab) {
                    PlatformProfileTab.RECORD -> recordTabItems(
                        state = state,
                        currentSongId = currentSongId,
                        onSelectPeriod = viewModel::selectRecordPeriod,
                        onRetry = { viewModel.retryTab(PlatformProfileTab.RECORD) },
                        onPlay = viewModel::playListenRankTrack
                    )
                    PlatformProfileTab.PLAYLIST -> playlistTabItems(
                        state = state,
                        columns = columns,
                        navigator = navigator,
                        onRetry = { viewModel.retryTab(PlatformProfileTab.PLAYLIST) }
                    )
                    PlatformProfileTab.ALBUM -> albumTabItems(
                        state = state,
                        columns = columns,
                        navigator = navigator,
                        onRetry = { viewModel.retryTab(PlatformProfileTab.ALBUM) }
                    )
                    PlatformProfileTab.ARTIST -> artistTabItems(
                        state = state,
                        columns = columns,
                        navigator = navigator,
                        onRetry = { viewModel.retryTab(PlatformProfileTab.ARTIST) }
                    )
                }
            }
        }
    }
}

private fun tabLabel(tab: PlatformProfileTab): String {
    val strings = AppI18n.current
    return when (tab) {
        PlatformProfileTab.RECORD -> strings.social.profile.tabListenRank
        PlatformProfileTab.PLAYLIST -> strings.common.linkTypePlaylist
        PlatformProfileTab.ALBUM -> strings.common.linkTypeAlbum
        PlatformProfileTab.ARTIST -> strings.common.linkTypeArtist
    }
}

private fun LazyListScope.recordTabItems(
    state: PlatformProfileUiState.Success,
    currentSongId: Long?,
    onSelectPeriod: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onPlay: (Int) -> Unit
) {
    item(key = "record_period") {
        TabBar(
            tabs = listOf(true, false),
            selected = state.recordWeekly,
            label = { weekly ->
                if (weekly) AppI18n.current.playlist.recordRecentWeek else AppI18n.current.playlist.recordAllTime
            },
            onSelect = onSelectPeriod,
            modifier = Modifier.padding(horizontal = ProfileContentPadding, vertical = 8.dp),
            small = true
        )
    }
    val tab = state.activeRecordTab
    val items = tab.items.orEmpty()
    when {
        tab.isLoading && items.isEmpty() -> item(key = "record_loading") { LoadingRow() }
        tab.error != null && items.isEmpty() -> item(key = "record_error") {
            TabErrorRow(tab.error.orEmpty(), onRetry)
        }
        tab.loaded && items.isEmpty() -> item(key = "record_empty") {
            EmptyRow(S.desktop.noListeningChartYetTheyMay)
        }
        else -> {
            items(items.size, key = { "record_${state.recordWeekly}_${items[it].track.id.canonical}_$it" }) { index ->
                val record = items[index]
                val track = record.track
                val artistText = track.artists.joinToString(" / ") { it.name }
                ProfileRankRow(
                    index = index,
                    songName = track.name,
                    artistName = artistText,
                    coverUrl = track.coverUrl,
                    playCount = record.playCount,
                    isCurrent = currentSongId == track.id.toDeterministicLegacyId(),
                    onPlay = { onPlay(index) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

private fun LazyListScope.playlistTabItems(
    state: PlatformProfileUiState.Success,
    columns: Int,
    navigator: DesktopNavigator,
    onRetry: () -> Unit
) {
    val tab = state.playlistTab
    val created = state.createdPlaylists
    val collected = state.collectedPlaylists
    when {
        tab.isLoading && created.isEmpty() && collected.isEmpty() -> item(key = "playlists_loading") { LoadingRow() }
        tab.error != null && created.isEmpty() && collected.isEmpty() -> item(key = "playlists_error") {
            TabErrorRow(tab.error.orEmpty(), onRetry)
        }
        tab.loaded && created.isEmpty() && collected.isEmpty() -> item(key = "playlists_empty") {
            EmptyRow(S.social.profile.emptyPlaylistsTitle)
        }
        else -> {
            if (created.isNotEmpty()) {
                item(key = "created_header") {
                    Text(
                        S.social.profile.createdPlaylistsTitle,
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = ProfileContentPadding, end = ProfileContentPadding, top = 8.dp, bottom = 4.dp)
                    )
                }
                playlistRows(
                    keyPrefix = "created",
                    playlists = created,
                    columns = columns,
                    navigator = navigator
                )
            }
            if (collected.isNotEmpty()) {
                item(key = "collected_header") {
                    Text(
                        S.social.profile.collectedPlaylistsTitle,
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = ProfileContentPadding, end = ProfileContentPadding, top = 8.dp, bottom = 4.dp)
                    )
                }
                playlistRows(
                    keyPrefix = "collected",
                    playlists = collected,
                    columns = columns,
                    navigator = navigator
                )
            }
        }
    }
}

private fun LazyListScope.playlistRows(
    keyPrefix: String,
    playlists: List<UnifiedUserPlaylist>,
    columns: Int,
    navigator: DesktopNavigator
) {
    val rows = playlists.chunked(columns)
    items(rows.size, key = { "${keyPrefix}_row_$it" }) { rowIndex ->
        val profileStrings = S.social.profile
        PlaylistCardRow {
            rows[rowIndex].forEach { playlist ->
                val subtitle = if (playlist.trackCount > 0) {
                    profileStrings.playlistTrackCount(playlist.trackCount)
                } else {
                    playlist.creator?.nickname.orEmpty()
                }
                PlaylistCard(
                    name = playlist.name,
                    coverUrl = playlist.coverUrl,
                    subtitle = subtitle,
                    onClick = { navigator.openPlaylistEntity(playlist.id.canonical, playlist.name, false) }
                )
            }
        }
    }
}

private fun LazyListScope.albumTabItems(
    state: PlatformProfileUiState.Success,
    columns: Int,
    navigator: DesktopNavigator,
    onRetry: () -> Unit
) {
    val tab = state.albumTab
    val albums: List<UnifiedCollectedAlbum> = tab.items.orEmpty()
    when {
        tab.isLoading && albums.isEmpty() -> item(key = "albums_loading") { LoadingRow() }
        tab.error != null && albums.isEmpty() -> item(key = "albums_error") {
            TabErrorRow(tab.error.orEmpty(), onRetry)
        }
        tab.loaded && albums.isEmpty() -> item(key = "albums_empty") {
            EmptyRow(S.social.profile.emptyAlbumsTitle)
        }
        else -> {
            val rows = albums.chunked(columns)
            items(rows.size, key = { "album_row_$it" }) { rowIndex ->
                PlaylistCardRow {
                    rows[rowIndex].forEach { album ->
                        PlaylistCard(
                            name = album.name,
                            coverUrl = album.coverUrl,
                            subtitle = album.artists.joinToString(" / ") { it.name },
                            onClick = { navigator.openPlaylistEntity(album.id.canonical, album.name, true) }
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.artistTabItems(
    state: PlatformProfileUiState.Success,
    columns: Int,
    navigator: DesktopNavigator,
    onRetry: () -> Unit
) {
    val tab = state.artistTab
    val artists: List<UnifiedArtist> = tab.items.orEmpty()
    when {
        tab.isLoading && artists.isEmpty() -> item(key = "artists_loading") { LoadingRow() }
        tab.error != null && artists.isEmpty() -> item(key = "artists_error") {
            TabErrorRow(tab.error.orEmpty(), onRetry)
        }
        tab.loaded && artists.isEmpty() -> item(key = "artists_empty") {
            EmptyRow(S.social.profile.emptyArtistsTitle)
        }
        else -> {
            val rows = artists.chunked(columns)
            items(rows.size, key = { "artist_row_$it" }) { rowIndex ->
                PlaylistCardRow {
                    rows[rowIndex].forEach { artist ->
                        ArtistCircleCard(
                            artist = artist,
                            onClick = {
                                val id = artist.id?.canonical ?: return@ArtistCircleCard
                                navigator.openArtistEntity(id, artist.name)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistCircleCard(
    artist: UnifiedArtist,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(ArtistCardWidth)
            .clip(RoundedCornerShape(6.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Cover(artist.avatarUrl, ArtistCardWidth - 16.dp, shape = CircleShape)
        Text(
            artist.name,
            color = DesktopColors.TextPrimary,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun TabErrorRow(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(message, color = DesktopColors.TextGray, fontSize = 14.sp, textAlign = TextAlign.Center)
        DialogButton(S.common.retry, onClick = onRetry, primary = false)
    }
}

@Composable
private fun VipBadge(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(DesktopColors.Vip.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(label, color = DesktopColors.Vip, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
