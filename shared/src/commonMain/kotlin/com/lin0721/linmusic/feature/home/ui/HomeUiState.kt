package com.lin0721.linmusic.feature.home.ui

import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleRecommend
import com.lin0721.linmusic.core.player.LocalRecentPlaylist
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.home.data.PersonalizedPlaylist
import com.lin0721.linmusic.feature.home.data.DailySong
import com.lin0721.linmusic.feature.recent.domain.RecentAlbum
import com.lin0721.linmusic.feature.recent.domain.RecentPlaylist
import com.lin0721.linmusic.feature.home.domain.HomeShelf
import com.lin0721.linmusic.feature.home.domain.ToplistInfo

// 首页 UI 状态
sealed interface HomeUiState {
    data object Loading : HomeUiState

    // 加载成功，携带聚合后的首页数据
    data class Success(val data: HomeFeedData) : HomeUiState

    data class Error(val message: String) : HomeUiState
}

// 按平台隔离的首页数据快照，切换平台或账号时互不串数据
data class PlatformHomeState(
    val platform: MusicPlatform,
    val accountKey: String = "",
    val discoverTracks: List<UnifiedTrack> = emptyList(),
    val newSongs: List<UnifiedTrack> = emptyList(),
    val newAlbums: List<UnifiedAlbum> = emptyList(),
    val styleRecommend: UnifiedStyleRecommend? = null,
    val dailySongs: List<UnifiedDailySong> = emptyList(),
    val playlists: List<UnifiedPlaylist> = emptyList(),
    val toplists: List<UnifiedRank> = emptyList(),
    val recentPlaylists: List<LocalRecentPlaylist> = emptyList(),
    val playlistPage: Int = 1,
    val hasMore: Boolean = false
)

// 首页聚合数据。货架序列由服务端编排下发，其余几项供顶部固定区块使用
data class HomeFeedData(
    val shelves: List<HomeShelf> = emptyList(),
    val recommendPlaylists: List<PersonalizedPlaylist> = emptyList(),
    val recentPlaylists: List<RecentPlaylist> = emptyList(),
    val recentAlbums: List<RecentAlbum> = emptyList(),
    val dailySongs: List<DailySong> = emptyList(),
    val toplistItems: List<ToplistInfo> = emptyList(),
    // 翻页游标，null 表示服务端已无更多货架
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadMoreError: String? = null,
    val browsePlatform: MusicPlatform = MusicPlatform.NETEASE,
    val platformStates: Map<MusicPlatform, PlatformHomeState> = emptyMap()
) {
    fun platformState(platform: MusicPlatform = browsePlatform): PlatformHomeState? =
        platformStates[platform]
}
