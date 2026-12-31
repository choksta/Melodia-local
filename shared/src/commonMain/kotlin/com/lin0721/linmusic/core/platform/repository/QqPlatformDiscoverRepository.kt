package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class QqPlatformDiscoverRepository(
    private val discoverService: QqDiscoverService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformDiscoverRepository {

    override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getDailyRecommendSongs().map { tracks ->
                tracks.map { UnifiedDailySong(track = it) }
            }
        )
    }

    override fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode
    ): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRadioTracks())
    }

    override fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long
    ): Flow<Result<Unit>> = flow {
        emit(Result.success(Unit))
    }

    override fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int,
        pageSize: Int
    ): Flow<Result<UnifiedDiscoverPlaylistPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getRecommendedPlaylists(page = page, size = pageSize).map { res ->
                UnifiedDiscoverPlaylistPage(
                    playlists = res.playlists,
                    page = page.coerceAtLeast(1),
                    hasMore = res.hasMore
                )
            }
        )
    }

    override fun getCategoryCovers(platform: MusicPlatform, categoryIds: List<Int>): Flow<Result<Map<Int, String>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getCategoryCovers(categoryIds))
    }

    override fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag): List<PlaylistCategorySort> =
        listOf(PlaylistCategorySort.HOT)

    override fun getCategoryPlaylists(
        platform: MusicPlatform,
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String?
    ): Flow<Result<UnifiedCategoryPlaylistsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        emit(
            discoverService.getCategoryPlaylists(category.id, page, CATEGORY_PAGE_SIZE).map { data ->
                val next = if (data.hasMore && data.playlists.isNotEmpty()) (page + 1).toString() else null
                UnifiedCategoryPlaylistsPage(playlists = data.playlists, nextCursor = next)
            }
        )
    }

    override fun getPlaylistTags(platform: MusicPlatform): Flow<Result<List<UnifiedPlaylistTag>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getPlaylistTags())
    }

    override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRankList())
    }

    override fun getRankPeriods(rank: UnifiedRank): Flow<Result<List<UnifiedRankPeriod>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRankPeriods(rank))
    }

    override fun getRankTracks(
        rank: UnifiedRank,
        page: Int,
        pageSize: Int,
        query: UnifiedRankQuery
    ): Flow<Result<UnifiedRankTracksPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        // QQ 榜单无筛选维度，忽略 query.filter
        emit(discoverService.getRankTracks(rank = rank, page = page, pageSize = pageSize, query = query))
    }

    override fun getRadioGroups(platform: MusicPlatform): Flow<Result<List<UnifiedRadioGroup>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRadioGroups())
    }

    override fun getRadioTracks(
        station: UnifiedRadioStation,
        offset: Int
    ): Flow<Result<UnifiedRadioTracks>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val radioId = station.id.toIntOrNull()
        if (radioId == null || radioId <= 0) {
            emit(Result.failure(IllegalArgumentException("无效 QQ 电台 ID: ${station.id}")))
            return@flow
        }
        emit(
            discoverService.getStationTracks(radioId = radioId, num = 10).map { tracks ->
                UnifiedRadioTracks(tracks = tracks, nextOffset = -1)
            }
        )
    }

    override fun getArtistLibrary(
        platform: MusicPlatform,
        query: UnifiedArtistQuery,
        page: Int
    ): Flow<Result<UnifiedArtistsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getArtistLibrary(query = query, page = page))
    }

    override fun getNewSongs(
        platform: MusicPlatform,
        region: MusicRegion,
        page: Int
    ): Flow<Result<UnifiedNewSongsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getNewSongItems(type = region.toQqNewSongType()).map { items ->
                UnifiedNewSongsPage(songs = items, page = 1, hasMore = false)
            }
        )
    }

    override fun getNewAlbums(
        platform: MusicPlatform,
        region: MusicRegion?,
        page: Int
    ): Flow<Result<UnifiedNewAlbumsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val safePage = page.coerceAtLeast(1)
        if (region != null) {
            val area = region.toQqNewAlbumArea()
            emit(
                discoverService.getNewAlbums(area = area, page = safePage, num = NEW_ALBUM_PAGE_SIZE).map { res ->
                    UnifiedNewAlbumsPage(
                        albums = res.albums,
                        page = safePage,
                        hasMore = safePage * NEW_ALBUM_PAGE_SIZE < res.total
                    )
                }
            )
            return@flow
        }
        val result = runCatchingCancellable {
            coroutineScope {
                val deferreds = ALBUM_REGIONS.map { r ->
                    async { discoverService.getNewAlbums(area = r.toQqNewAlbumArea(), page = safePage, num = NEW_ALBUM_PAGE_SIZE) }
                }
                val results = deferreds.map { it.await() }
                val successes = results.mapNotNull { it.getOrNull() }
                if (successes.isEmpty()) {
                    throw (results.firstNotNullOfOrNull { it.exceptionOrNull() }
                        ?: IllegalStateException("获取 QQ 新碟上架失败"))
                }
                val seen = HashSet<String>()
                val merged = buildList {
                    for (res in successes) {
                        for (album in res.albums) {
                            val key = album.id?.canonical ?: "${album.name}:${album.artists.joinToString { it.name }}"
                            if (seen.add(key)) add(album)
                        }
                    }
                }
                val hasMore = successes.any { safePage * NEW_ALBUM_PAGE_SIZE < it.total }
                UnifiedNewAlbumsPage(albums = merged, page = safePage, hasMore = hasMore)
            }
        }
        emit(result)
    }

    override fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean
    ): Flow<Result<UnifiedDiscoverFeed>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val result = runCatchingCancellable {
            coroutineScope {
                val dailyDeferred = async { discoverService.getDailyRecommendSongs() }
                val playlistDeferred = async { discoverService.getRecommendedPlaylists(page = 1, size = 25) }

                val dailyRes = dailyDeferred.await()
                val playlistRes = playlistDeferred.await()
                val primaryPlaylists = playlistRes.getOrNull()?.playlists.orEmpty()
                // 推荐歌单为空时才补请求 getHomeFeed
                val homeFeedRes = if (primaryPlaylists.isEmpty()) {
                    discoverService.getHomeFeed()
                } else {
                    null
                }

                val allFailed = dailyRes.isFailure &&
                    playlistRes.isFailure &&
                    homeFeedRes?.isSuccess != true
                if (allFailed) {
                    throw (playlistRes.exceptionOrNull()
                        ?: homeFeedRes?.exceptionOrNull()
                        ?: dailyRes.exceptionOrNull()
                        ?: IllegalStateException("获取 QQ 音乐发现页数据失败"))
                }

                UnifiedDiscoverFeed(
                    platform = MusicPlatform.QQ,
                    dailySongs = dailyRes.getOrNull().orEmpty().map { UnifiedDailySong(track = it) },
                    recommendPlaylists = primaryPlaylists.ifEmpty {
                        homeFeedRes?.getOrNull()?.playlists.orEmpty()
                    },
                    recommendPlaylistsHasMore = playlistRes.getOrNull()?.hasMore ?: false
                )
            }
        }
        emit(result)
    }

    internal companion object {
        const val NEW_ALBUM_PAGE_SIZE = 50
        val ALBUM_REGIONS = listOf(
            MusicRegion.MAINLAND,
            MusicRegion.HK_TW,
            MusicRegion.WESTERN,
            MusicRegion.KOREA,
            MusicRegion.JAPAN
        )

        // 新歌与新碟的地区编码不同，分别映射
        fun MusicRegion.toQqNewSongType(): Int = when (this) {
            MusicRegion.LATEST -> 5
            MusicRegion.MAINLAND -> 1
            MusicRegion.HK_TW -> 6
            MusicRegion.WESTERN -> 2
            MusicRegion.JAPAN -> 3
            MusicRegion.KOREA -> 4
        }

        fun MusicRegion.toQqNewAlbumArea(): Int = when (this) {
            MusicRegion.MAINLAND -> 1
            MusicRegion.HK_TW -> 2
            MusicRegion.WESTERN -> 3
            MusicRegion.KOREA -> 4
            MusicRegion.JAPAN -> 5
            MusicRegion.LATEST -> 1
        }
    }
}
