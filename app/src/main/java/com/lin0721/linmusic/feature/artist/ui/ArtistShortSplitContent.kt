package com.lin0721.linmusic.feature.artist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.ArtistAlbum
import com.lin0721.linmusic.core.model.ArtistDetailInfo
import com.lin0721.linmusic.core.model.ArtistInfo
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.PlatformBadge
import com.lin0721.linmusic.core.ui.components.PlatformBadgeStyle
import com.lin0721.linmusic.core.ui.components.SelectionAction
import com.lin0721.linmusic.core.ui.components.ShortSplitBackdrop
import com.lin0721.linmusic.core.ui.components.ShortSplitDetailScaffold
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneActions
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneTitle
import com.lin0721.linmusic.core.ui.components.ShortSplitTabsTop
import com.lin0721.linmusic.core.ui.components.TrackSelectionOverlay
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.components.rememberSelectionBottomPadding
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.playlist.ui.SearchBarItem
import com.lin0721.linmusic.feature.playlist.ui.SearchBarRevealState

// 矮屏歌手详情分栏：左栏照片铺满与操作固定，右栏仅固定标签和内容列表，不启用折叠与下拉放大
@Composable
internal fun ArtistShortSplitContent(
    artist: ArtistDetailInfo,
    isFollowed: Boolean,
    fansCount: Long,
    songs: List<Track>,
    songsLoadingMore: Boolean,
    songsLoadMoreError: String?,
    albums: List<ArtistAlbum>,
    albumsLoadingMore: Boolean,
    albumsLoadMoreError: String?,
    similarArtists: List<ArtistInfo>,
    likedSongIds: Set<Long>,
    currentTrackId: String?,
    isPlaying: Boolean,
    isLoggedIn: Boolean,
    platform: MusicPlatform,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    listState: LazyListState,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    searchBarRevealState: SearchBarRevealState,
    songSearch: ArtistSongSearchState,
    onSongSearchQueryChange: (String) -> Unit,
    onLoadMoreSongSearch: () -> Unit,
    onRetrySongs: () -> Unit,
    onLoadMoreAlbums: () -> Unit,
    selectionUi: TrackSelectionUi,
    selectionActions: List<SelectionAction>,
    onToggleSelectAll: (List<Long>) -> Unit,
    onExitSelection: () -> Unit,
    onBack: () -> Unit,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onFollowClick: () -> Unit,
    onMoreClick: () -> Unit,
    onPlaySong: (Track, List<Track>) -> Unit,
    onLikeClick: (Long) -> Unit,
    onQuickLike: (Long) -> Unit,
    showLikedBadge: Boolean,
    onOpenCollectSheet: (Long) -> Unit,
    onOpenMoreOptions: (Track) -> Unit,
    onRequireLogin: () -> Unit,
    onAddToPlayNext: (Track) -> Unit,
    onShowBioDialog: () -> Unit,
    albumEntityIds: Map<Long, String>,
    similarArtistEntityIds: Map<Long, String>,
    onArtistEntityClick: ((String) -> Unit)?,
    onAlbumEntityClick: ((String) -> Unit)?
) {
    val a = S.artist
    val searchOpen = searchBarRevealState.isOpen

    ShortSplitDetailScaffold(
        backdrop = ShortSplitBackdrop.Image(
            url = artist.avatar,
            title = artist.name,
            alignment = Alignment.TopCenter
        ),
        initialColor = dominantColor,
        onColorCalculated = onColorCalculated,
        onBack = {
            if (searchOpen) searchBarRevealState.close() else onBack()
        },
        onSearchClick = if (selectedTab == 0) {
            { if (searchOpen) searchBarRevealState.close() else searchBarRevealState.open() }
        } else {
            null
        },
        leftPaneContent = {
            ShortSplitPaneTitle(title = artist.name, subtitle = "", fontSize = 46.sp)
            val chineseName = (artist.trans?.takeIf { it.isNotBlank() }
                ?: artist.alias?.firstOrNull { it.isNotBlank() })?.takeIf { it != artist.name }
            if (!chineseName.isNullOrBlank() || platform != MusicPlatform.NETEASE) {
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!chineseName.isNullOrBlank()) {
                        Text(
                            text = chineseName,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (platform != MusicPlatform.NETEASE) {
                        PlatformBadge(platform, style = PlatformBadgeStyle.PILL)
                    }
                }
            }
            if (fansCount > 0L) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = a.listenersCount(a.formatFansCount(fansCount)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ShortSplitPaneActions(
                isPlaying = false,
                enabled = songs.isNotEmpty(),
                onPlay = { onPlaySong(songs.first(), songs) },
                onShuffle = { onPlaySong(songs.first(), songs) },
                leadingBleed = 0.dp
            ) {
                ArtistFollowButton(isFollowed = isFollowed, onClick = onFollowClick)
                Spacer(Modifier.width(MelodiaSpacing.xs))
                MelodiaIconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = MelodiaIcons.MoreVert,
                        contentDescription = a.moreActionsDesc,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        rightPaneContent = {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 标签栏自带 12dp 上边距，补到与左上角按钮同一中线
                    Spacer(Modifier.height(ShortSplitTabsTop - 12.dp))
                    ArtistTabBar(
                        selectedTab = selectedTab,
                        onTabSelected = onTabSelected
                    )
                    // 搜索栏收起时藏在顶边之上，要裁掉才不会盖住标签
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationY = searchBarRevealState.revealPx },
                            contentPadding = PaddingValues(
                                bottom = LocalBottomOverlayInset.current + 16.dp + rememberSelectionBottomPadding(selectionUi.active)
                            )
                        ) {
                            when (selectedTab) {
                                0 -> artistMusicTab(
                                    songs = songs,
                                    loadingMore = songsLoadingMore,
                                    loadMoreError = if (songSearch.active) songSearch.loadMoreError else songsLoadMoreError,
                                    onRetryLoadMore = if (songSearch.active) onLoadMoreSongSearch else onRetrySongs,
                                    likedSongIds = likedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    isLoggedIn = isLoggedIn,
                                    songSearch = songSearch,
                                    selectionUi = selectionUi,
                                    onPlaySong = onPlaySong,
                                    onLikeClick = onLikeClick,
                                    onQuickLike = onQuickLike,
                                    showLikedBadge = showLikedBadge,
                                    onOpenCollectSheet = onOpenCollectSheet,
                                    onOpenMoreOptions = onOpenMoreOptions,
                                    onRequireLogin = onRequireLogin,
                                    onSwipeToQueue = onAddToPlayNext
                                )
                                1 -> artistAlbumTab(
                                    albums = albums,
                                    loadingMore = albumsLoadingMore,
                                    loadMoreError = albumsLoadMoreError,
                                    onRetryLoadMore = onLoadMoreAlbums,
                                    onAlbumClick = onAlbumClick,
                                    albumEntityIds = albumEntityIds,
                                    onAlbumEntityClick = onAlbumEntityClick
                                )
                                2 -> artistAboutTab(
                                    artist = artist,
                                    similarArtists = similarArtists,
                                    onShowBioDialog = onShowBioDialog,
                                    onArtistClick = onArtistClick,
                                    similarArtistEntityIds = similarArtistEntityIds,
                                    onArtistEntityClick = onArtistEntityClick
                                )
                            }
                        }

                        if (selectedTab == 0) {
                            SearchBarItem(
                                query = songSearch.query,
                                onQueryChange = onSongSearchQueryChange,
                                topPadding = 0.dp,
                                backgroundColor = dominantColor,
                                placeholder = S.artist.searchSongsPlaceholder,
                                requestFocus = searchOpen,
                                modifier = Modifier
                                    .onSizeChanged { searchBarRevealState.searchBarHeightPx = it.height.toFloat() }
                                    .graphicsLayer {
                                        translationY = searchBarRevealState.revealPx - searchBarRevealState.searchBarHeightPx
                                    }
                            )
                        }
                    }
                }

                val visibleIds = remember(songs, songSearch.active, songSearch.results) {
                    (if (songSearch.active) songSearch.results else songs).map { it.id }
                }
                TrackSelectionOverlay(
                    selectionUi = selectionUi,
                    actions = selectionActions,
                    visibleIds = visibleIds,
                    headerColor = MelodiaColors.Background,
                    onToggleSelectAll = onToggleSelectAll,
                    onExit = onExitSelection
                )
            }
        }
    )
}
