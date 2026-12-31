package com.lin0721.linmusic.feature.profile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.AdaptiveContentWidth
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaGridColumns
import com.lin0721.linmusic.feature.home.ui.platform.PlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.platform.rememberPlatformHomeDensity
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
fun PlatformProfileScreen(
    platform: MusicPlatform,
    viewModel: PlatformProfileViewModel = koinViewModel(
        key = "platform_profile_${platform.key}",
        parameters = { parametersOf(platform) }
    ),
    controller: PlaybackController = koinInject(),
    onBack: () -> Unit,
    onPlaylistEntityClick: (String) -> Unit,
    onAlbumEntityClick: (String) -> Unit,
    onArtistEntityClick: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val nowPlaying by controller.nowPlaying.collectAsStateWithLifecycle()
    val isPlaying by controller.playWhenReady.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MelodiaColors.PageFill)
            .statusBarsPadding()
    ) {
        TopNavigationBar(isSelf = true, onBack = onBack, onMoreClick = {})
        when (val state = uiState) {
            PlatformProfileUiState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MelodiaColors.Accent, modifier = Modifier.size(36.dp))
            }
            PlatformProfileUiState.NoAccount -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Person, title = PlatformMessages.platformNoAccountTitle(platform))
            }
            is PlatformProfileUiState.Success -> PlatformProfileContent(
                state = state,
                currentSongId = nowPlaying?.songId,
                isPlaying = isPlaying,
                onSelectTab = viewModel::selectTab,
                onSelectRecordPeriod = viewModel::selectRecordPeriod,
                onRetryTab = viewModel::retryTab,
                onPlayRecord = viewModel::playListenRankTrack,
                onPlaylistClick = onPlaylistEntityClick,
                onAlbumClick = onAlbumEntityClick,
                onArtistClick = onArtistEntityClick
            )
        }
    }
}

@Composable
private fun PlatformProfileContent(
    state: PlatformProfileUiState.Success,
    currentSongId: Long?,
    isPlaying: Boolean,
    onSelectTab: (PlatformProfileTab) -> Unit,
    onSelectRecordPeriod: (Boolean) -> Unit,
    onRetryTab: (PlatformProfileTab) -> Unit,
    onPlayRecord: (Int) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit
) {
    val strings = S
    val wide = rememberPlatformHomeDensity() == PlatformHomeDensity.ExpandedLandscape
    // 横屏平板排网格，其余和手机一样排成行
    val gridColumns = if (wide) rememberMelodiaGridColumns(compact = 2, expandedPortrait = 4, expandedLandscape = 6) else 0
    val list: @Composable () -> Unit = {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomOverlayInset.current + MelodiaSpacing.md)
        ) {
            item(key = "header") { PlatformProfileHeader(state = state, wide = wide) }
            item(key = "tabs") {
                UnderlineTabRow(
                    items = state.tabs.map { it.label(strings) },
                    selectedIndex = state.tabs.indexOf(state.selectedTab),
                    onSelected = { onSelectTab(state.tabs[it]) },
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    spacing = 28.dp
                )
            }
            val onRetry = { onRetryTab(state.selectedTab) }
            when (state.selectedTab) {
                PlatformProfileTab.RECORD ->
                    platformRecordItems(state, strings, currentSongId, isPlaying, onSelectRecordPeriod, onRetry, onPlayRecord)
                PlatformProfileTab.PLAYLIST -> platformPlaylistItems(state, strings, gridColumns, onRetry, onPlaylistClick)
                PlatformProfileTab.ALBUM -> platformAlbumItems(state.albumTab, strings, gridColumns, onRetry, onAlbumClick)
                PlatformProfileTab.ARTIST -> platformArtistItems(state.artistTab, strings, onRetry, onArtistClick)
            }
        }
    }
    if (wide) list() else AdaptiveContentWidth { list() }
}

private fun PlatformProfileTab.label(strings: MelodiaStrings): String = when (this) {
    PlatformProfileTab.RECORD -> strings.social.profile.tabListenRank
    PlatformProfileTab.PLAYLIST -> strings.social.profile.tabPlaylists
    PlatformProfileTab.ALBUM -> strings.social.profile.tabAlbums
    PlatformProfileTab.ARTIST -> strings.localMusic.tabArtists
}

@Composable
private fun PlatformProfileHeader(state: PlatformProfileUiState.Success, wide: Boolean) {
    val strings = S
    val stats = listOf(
        PlatformProfileTab.PLAYLIST to (state.subcount?.playlistCount?.takeIf { it > 0 } ?: state.playlists.size),
        PlatformProfileTab.ALBUM to state.albumTab.items.orEmpty().size,
        PlatformProfileTab.ARTIST to (state.subcount?.artistCount?.takeIf { it > 0 } ?: state.artistTab.items.orEmpty().size)
    ).filter { (tab, count) -> tab in state.tabs && count > 0 }
    val statsRow: @Composable () -> Unit = {
        Row(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            stats.forEach { (tab, count) ->
                Column {
                    Text(
                        text = count.toString(),
                        color = MelodiaColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        style = melodiaNumberStyle()
                    )
                    Text(text = tab.label(strings), color = MelodiaColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = MelodiaSpacing.sm)) {
        ProfileUserIdentityRow(
            avatarUrl = state.userInfo.avatarUrl,
            nickname = state.userInfo.nickname,
            signature = state.userInfo.signature,
            badgeText = state.userInfo.vipLabel.takeIf { it.isNotBlank() },
            avatarSize = if (wide) 160.dp else 60.dp,
            nicknameSize = if (wide) 40.sp else 20.sp,
            footer = statsRow.takeIf { wide }
        )
        if (!wide) statsRow()
    }
}
