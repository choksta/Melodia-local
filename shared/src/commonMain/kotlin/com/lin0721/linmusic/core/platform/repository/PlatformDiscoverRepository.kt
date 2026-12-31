package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.kugou.runCatchingCancellable

import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouNewAlbumDto
import com.lin0721.linmusic.core.kugou.KugouRankDto
import com.lin0721.linmusic.core.kugou.KugouStyleRecommendResult
import com.lin0721.linmusic.core.kugou.KugouTrackItemDto
import com.lin0721.linmusic.core.kugou.parseKugouDateTimeMs
import com.lin0721.linmusic.core.network.apiFlow
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.home.data.DailySong
import com.lin0721.linmusic.feature.home.data.HomeRepository
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.feature.search.data.SearchApi
import com.lin0721.linmusic.feature.search.data.dto.HighQualityPlaylistRequest
import com.lin0721.linmusic.feature.search.data.dto.HighQualityPlaylistResponse
import com.lin0721.linmusic.feature.search.data.dto.HotPlaylistCategoryRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

data class UnifiedDailySong(
    val track: UnifiedTrack,
    val reason: String? = null,
    val subReason: String? = null
) {
    // 列表副标题：歌手后接推荐理由，窄屏省去第二条理由
    fun subtitle(withSubReason: Boolean): String =
        listOfNotNull(track.artistNames, reason, subReason.takeIf { withSubReason })
            .filter { it.isNotBlank() }
            .joinToString(" · ")
}

enum class RankTrend { UP, DOWN, SAME, NEW, SURGE }

data class UnifiedRankTrend(
    val trend: RankTrend,
    val value: String = ""
)

// 榜单卡片上展示的前几首
data class UnifiedRankSong(val name: String, val artist: String = "")

data class UnifiedRank(
    val platform: MusicPlatform,
    val id: String,
    val rawRankId: Long,
    val rankCid: Long = 0L,
    val name: String,
    val coverUrl: String,
    val updateFrequency: String = "",
    val topSongs: List<String> = emptyList(),
    val intro: String = "",
    val groupId: Int = 0,
    val groupName: String = "",
    val playCount: Long = 0L,
    val topTracks: List<UnifiedRankSong> = emptyList()
)

enum class RankFilter { ALL, RECENT_YEAR, NEW_ENTRY }

data class UnifiedRankPeriod(
    val id: String,
    val date: String = "",
    val issue: Int = 0,
    val week: Int = 0
)

data class UnifiedRankQuery(
    val periodId: String = "",
    val filter: RankFilter = RankFilter.ALL
)

private val BrTagRegex = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

// 将 <br> 和换行统一为单换行并去除空行
internal fun cleanRankIntro(raw: String): String =
    raw.replace(BrTagRegex, "\n")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

data class UnifiedRankTracksPage(
    val rank: UnifiedRank,
    val tracks: List<UnifiedTrack>,
    val totalCount: Int = tracks.size,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val trends: Map<TrackId, UnifiedRankTrend> = emptyMap(),
    val positions: Map<TrackId, Int> = emptyMap(),
    val daysOnRank: Map<TrackId, Int> = emptyMap(),
    val updateNote: String = "",
    val period: UnifiedRankPeriod? = null,
    val filterCounts: Map<RankFilter, Int> = emptyMap()
) {
    val availableFilters: List<RankFilter>
        get() = RankFilter.entries.filter { (filterCounts[it] ?: 0) > 0 }
}

data class UnifiedDiscoverPlaylistPage(
    val playlists: List<UnifiedPlaylist>,
    val page: Int = 1,
    val hasMore: Boolean = false
)

data class UnifiedPlaylistTag(
    val id: Int,
    val name: String,
    val children: List<UnifiedPlaylistTag> = emptyList()
)

data class UnifiedFollowNewAlbum(
    val id: AlbumId,
    val name: String,
    val artistName: String,
    val coverUrl: String,
    val publishDate: String = "",
    val songCount: Int = 0,
    val albumType: String = ""
)

data class UnifiedFollowNewAlbumsPage(
    val label: String = "",
    val albums: List<UnifiedFollowNewAlbum> = emptyList(),
    val lastAlbumId: Long = 0L,
    val hasMore: Boolean = false
)

data class UnifiedStyleTag(
    val id: String,
    val name: String
)

data class UnifiedStyleTagGroup(
    val name: String,
    val tags: List<UnifiedStyleTag>
)

data class UnifiedStyleRecommend(
    val title: String = "",
    val tracks: List<UnifiedTrack> = emptyList(),
    val tagId: String = "",
    val tagGroups: List<UnifiedStyleTagGroup> = emptyList()
)

// 新歌与新碟地区，平台编码在各自仓库内映射
enum class MusicRegion { LATEST, MAINLAND, HK_TW, WESTERN, JAPAN, KOREA }

data class UnifiedNewSong(
    val track: UnifiedTrack,
    val publishDate: String = "",
    val tag: String = ""
)

data class UnifiedNewSongsPage(
    val songs: List<UnifiedNewSong> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false
)

data class UnifiedNewAlbumsPage(
    val albums: List<UnifiedAlbum> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false
)

@Serializable
data class UnifiedSceneTag(
    val id: Long,
    val name: String,
    val coverUrl: String = ""
)

@Serializable
data class UnifiedScene(
    val platform: MusicPlatform,
    val id: Long,
    val moduleId: Long,
    val name: String,
    val subtitle: String = "",
    val coverUrl: String = "",
    val color: Long? = null,
    val songCount: Int = 0,
    val tags: List<UnifiedSceneTag> = emptyList()
) {
    // 接口下发的名字都带「专区」，展示时去掉
    val displayName: String get() = name.removeSuffix("专区").ifBlank { name }
}

data class UnifiedRadioStation(
    val platform: MusicPlatform,
    val id: String,
    val type: Int = 0,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val listenCount: Long = 0L
)

// 酷狗推荐电台放第一组，name 为空，标题由界面文案给
data class UnifiedRadioGroup(
    val name: String,
    val stations: List<UnifiedRadioStation> = emptyList()
)

data class UnifiedRadioTracks(
    val tracks: List<UnifiedTrack> = emptyList(),
    val nextOffset: Int = -1
)

data class UnifiedArtistFilterOption(
    val id: Int,
    val name: String
)

data class UnifiedArtistFilters(
    val areas: List<UnifiedArtistFilterOption> = emptyList(),
    val genders: List<UnifiedArtistFilterOption> = emptyList(),
    val genres: List<UnifiedArtistFilterOption> = emptyList(),
    val initials: List<UnifiedArtistFilterOption> = emptyList()
)

data class UnifiedArtistQuery(
    val area: Int = -100,
    val gender: Int = -100,
    val genre: Int = -100,
    val initial: Int = -100
)

data class UnifiedArtistsPage(
    val artists: List<UnifiedArtist> = emptyList(),
    val filters: UnifiedArtistFilters = UnifiedArtistFilters(),
    val total: Int = 0,
    val page: Int = 1,
    val hasMore: Boolean = false
)

data class UnifiedDiscoverFeed(
    val platform: MusicPlatform,
    val dailySongs: List<UnifiedDailySong> = emptyList(),
    val recommendPlaylists: List<UnifiedPlaylist> = emptyList(),
    val toplists: List<UnifiedRank> = emptyList(),
    val recommendPlaylistsHasMore: Boolean = false
)

data class PersonalFmFeedback(
    val track: UnifiedTrack,
    val playedSeconds: Long,
    val finished: Boolean
)

enum class PlaylistCategorySort { RECOMMENDED, HOT, NEWEST, FEATURED }

data class UnifiedCategoryPlaylistsPage(
    val playlists: List<UnifiedPlaylist>,
    val nextCursor: String? = null
)

// 分类歌单每页数量，三个平台一致
internal const val CATEGORY_PAGE_SIZE = 30

// 酷狗「精选」是一份固定歌单，传什么排序都一样
private const val KUGOU_SELECTED_CATEGORY_ID = 1084

// 将推荐语中的 <br>、换行和连续空白压成单个空格
internal fun cleanPlaylistBlurb(raw: String): String =
    raw.replace(BrTagRegex, " ").replace(Regex("""\s+"""), " ").trim()

// 为每个分类挑第一张没被本批其他分类用过的封面，都用过则取第一张
internal fun pickDistinctCovers(candidatesById: Map<Int, List<String>>): Map<Int, String> {
    val used = HashSet<String>()
    val result = LinkedHashMap<Int, String>(candidatesById.size)
    for ((id, candidates) in candidatesById) {
        val valid = candidates.filter { it.isNotBlank() }
        if (valid.isEmpty()) continue
        val picked = valid.firstOrNull { it !in used } ?: valid.first()
        used.add(picked)
        result[id] = picked
    }
    return result
}

// 跨平台发现、每日推荐、私人 FM、歌单广场与排行榜契约
interface PlatformDiscoverRepository {
    fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>>

    fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode = PersonalFmMode.DEFAULT
    ): Flow<Result<List<UnifiedTrack>>>

    fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long = 0L
    ): Flow<Result<Unit>>

    // 上报上一首的播放情况，返回可接到队尾的新歌；不支持的平台返回空列表
    fun reportPersonalFmPlay(
        platform: MusicPlatform,
        mode: PersonalFmMode,
        feedback: PersonalFmFeedback,
        remainCount: Int
    ): Flow<Result<List<UnifiedTrack>>> = flowOf(Result.success(emptyList()))

    fun markFmSongLiked(
        platform: MusicPlatform,
        track: UnifiedTrack,
        liked: Boolean,
        playedSeconds: Long = 0L
    ): Flow<Result<Unit>> = flowOf(Result.success(Unit))

    fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int = 1,
        pageSize: Int = 30
    ): Flow<Result<UnifiedDiscoverPlaylistPage>>

    fun getPlaylistTags(platform: MusicPlatform): Flow<Result<List<UnifiedPlaylistTag>>> =
        flowOf(Result.success(emptyList()))

    // 返回取到的部分，取不到的分类不放进结果
    fun getCategoryCovers(platform: MusicPlatform, categoryIds: List<Int>): Flow<Result<Map<Int, String>>> =
        flowOf(Result.success(emptyMap()))

    fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag): List<PlaylistCategorySort> = emptyList()

    fun getCategoryPlaylists(
        platform: MusicPlatform,
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String? = null
    ): Flow<Result<UnifiedCategoryPlaylistsPage>> =
        flowOf(Result.success(UnifiedCategoryPlaylistsPage(emptyList())))

    fun getFollowNewAlbums(
        platform: MusicPlatform,
        lastAlbumId: Long = 0L,
        pageSize: Int = 30
    ): Flow<Result<UnifiedFollowNewAlbumsPage>> = flowOf(Result.success(UnifiedFollowNewAlbumsPage()))

    fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>>

    fun getRankPeriods(rank: UnifiedRank): Flow<Result<List<UnifiedRankPeriod>>> =
        flowOf(Result.success(emptyList()))

    fun getRankTracks(
        rank: UnifiedRank,
        page: Int = 1,
        pageSize: Int = 30,
        query: UnifiedRankQuery = UnifiedRankQuery()
    ): Flow<Result<UnifiedRankTracksPage>>

    fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean = false
    ): Flow<Result<UnifiedDiscoverFeed>>

    fun getStyleRecommend(
        platform: MusicPlatform,
        tagId: String = ""
    ): Flow<Result<UnifiedStyleRecommend>> = flowOf(Result.success(UnifiedStyleRecommend()))

    fun getNewSongs(
        platform: MusicPlatform,
        region: MusicRegion = MusicRegion.LATEST,
        page: Int = 1
    ): Flow<Result<UnifiedNewSongsPage>> = flowOf(Result.success(UnifiedNewSongsPage(page = page)))

    fun getNewAlbums(
        platform: MusicPlatform,
        region: MusicRegion? = null,
        page: Int = 1
    ): Flow<Result<UnifiedNewAlbumsPage>> = flowOf(Result.success(UnifiedNewAlbumsPage(page = page)))

    fun getScenes(platform: MusicPlatform): Flow<Result<List<UnifiedScene>>> =
        flowOf(Result.success(emptyList()))

    fun getSceneTracks(
        scene: UnifiedScene,
        tagId: Long,
        page: Int = 1
    ): Flow<Result<List<UnifiedTrack>>> = flowOf(Result.success(emptyList()))

    fun getRadioGroups(platform: MusicPlatform): Flow<Result<List<UnifiedRadioGroup>>> =
        flowOf(Result.success(emptyList()))

    fun getRadioTracks(
        station: UnifiedRadioStation,
        offset: Int = -1
    ): Flow<Result<UnifiedRadioTracks>> = flowOf(Result.success(UnifiedRadioTracks()))

    fun getArtistLibrary(
        platform: MusicPlatform,
        query: UnifiedArtistQuery = UnifiedArtistQuery(),
        page: Int = 1
    ): Flow<Result<UnifiedArtistsPage>> = flowOf(Result.success(UnifiedArtistsPage(page = page)))
}

class NeteasePlatformDiscoverRepository(
    private val homeRepository: HomeRepository,
    private val playbackRepository: PlaybackRepository,
    private val playlistRepository: PlaylistRepository,
    private val searchApi: SearchApi
) : PlatformDiscoverRepository {

    override fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag): List<PlaylistCategorySort> =
        listOf(PlaylistCategorySort.HOT, PlaylistCategorySort.FEATURED)

    override fun getCategoryPlaylists(
        platform: MusicPlatform,
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String?
    ): Flow<Result<UnifiedCategoryPlaylistsPage>> =
        if (sort == PlaylistCategorySort.FEATURED) {
            apiFlow(
                request = {
                    searchApi.getHighQualityPlaylists(
                        HighQualityPlaylistRequest(
                            cat = category.name,
                            limit = CATEGORY_PAGE_SIZE,
                            lasttime = cursor?.toLongOrNull() ?: 0L
                        )
                    )
                },
                isSuccess = { it.isSuccess },
                code = { it.code },
                transform = { it.toCategoryPage(nextCursor = it.lasttime) }
            )
        } else {
            val offset = cursor?.toIntOrNull() ?: 0
            apiFlow(
                request = {
                    searchApi.getHotPlaylistsByCategory(
                        HotPlaylistCategoryRequest(cat = category.name, limit = CATEGORY_PAGE_SIZE, offset = offset)
                    )
                },
                isSuccess = { it.isSuccess },
                code = { it.code },
                transform = { it.toCategoryPage(nextCursor = offset.toLong() + it.playlists.size) }
            )
        }

    private fun HighQualityPlaylistResponse.toCategoryPage(nextCursor: Long) = UnifiedCategoryPlaylistsPage(
        playlists = playlists.map { item ->
            UnifiedPlaylist(
                id = PlaylistId.netease(item.id),
                name = item.name,
                coverUrl = item.coverImgUrl,
                description = cleanPlaylistBlurb(item.copywriter.ifBlank { item.description }).ifEmpty { null },
                playCount = item.playCount
            )
        },
        nextCursor = nextCursor.takeIf { more && playlists.isNotEmpty() }?.toString()
    )

    override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> =
        homeRepository.getDailyRecommendSongs().map { res ->
            res.map { list -> list.map { UnifiedDailySong(track = it.toUnifiedTrack(), reason = it.reason) } }
        }

    override fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode
    ): Flow<Result<List<UnifiedTrack>>> =
        playbackRepository.getPersonalFmSongs(mode).map { res ->
            res.map { list -> list.map { it.toUnified() } }
        }

    override fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long
    ): Flow<Result<Unit>> {
        val songId = track.id.neteaseIdOrNull() ?: return flowOf(Result.success(Unit))
        return playbackRepository.trashFmSong(songId, playedSeconds)
    }

    override fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int,
        pageSize: Int
    ): Flow<Result<UnifiedDiscoverPlaylistPage>> =
        homeRepository.getPersonalizedPlaylists().map { res ->
            res.map { data ->
                UnifiedDiscoverPlaylistPage(
                    playlists = data.playlists.map { p ->
                        UnifiedPlaylist(
                            id = PlaylistId.netease(p.id),
                            name = p.name,
                            coverUrl = p.picUrl
                        )
                    },
                    page = page,
                    hasMore = false
                )
            }
        }

    override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> =
        homeRepository.getToplistDetail().map { res ->
            res.map { list ->
                list.map { top ->
                    UnifiedRank(
                        platform = MusicPlatform.NETEASE,
                        id = top.id.toString(),
                        rawRankId = top.id,
                        name = top.name,
                        coverUrl = top.coverUrl,
                        updateFrequency = top.updateDesc,
                        topSongs = top.topSongs
                    )
                }
            }
        }

    override fun getRankTracks(
        rank: UnifiedRank,
        page: Int,
        pageSize: Int,
        query: UnifiedRankQuery
    ): Flow<Result<UnifiedRankTracksPage>> {
        val rankId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云榜单 ID: ${rank.id}")))
        return playlistRepository.getPlaylistDetail(rankId).map { res ->
            res.map { detail ->
                val tracks = detail.tracks.map { it.toUnified() }
                UnifiedRankTracksPage(
                    rank = rank,
                    tracks = tracks,
                    totalCount = detail.trackCount.takeIf { it > 0 } ?: tracks.size,
                    page = 1,
                    hasMore = false
                )
            }
        }
    }

    override fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean
    ): Flow<Result<UnifiedDiscoverFeed>> = flow {
        val result = runCatchingCancellable {
            coroutineScope {
                val dailyDeferred = async { runCatchingCancellable { getDailyRecommendSongs(platform).first() }.getOrNull() }
                val playlistDeferred = async { runCatchingCancellable { getRecommendedPlaylists(platform).first() }.getOrNull() }
                val rankDeferred = async { runCatchingCancellable { getRankList(platform).first() }.getOrNull() }

                val dailyRes = dailyDeferred.await()
                val playlistRes = playlistDeferred.await()
                val rankRes = rankDeferred.await()
                val daily = dailyRes?.getOrNull().orEmpty()
                val playlists = playlistRes?.getOrNull()?.playlists.orEmpty()
                val ranks = rankRes?.getOrNull().orEmpty()

                if (dailyRes?.isSuccess != true && playlistRes?.isSuccess != true && rankRes?.isSuccess != true) {
                    val cause = playlistRes?.exceptionOrNull()
                        ?: rankRes?.exceptionOrNull()
                        ?: dailyRes?.exceptionOrNull()
                        ?: IllegalStateException("获取网易云发现页数据失败")
                    throw cause
                }
                UnifiedDiscoverFeed(
                    platform = MusicPlatform.NETEASE,
                    dailySongs = daily,
                    recommendPlaylists = playlists,
                    toplists = ranks
                )
            }
        }
        emit(result)
    }

    private fun DailySong.toUnifiedTrack(): UnifiedTrack {
        val unifiedArtists = ar.map { it.toUnified(MusicPlatform.NETEASE) }
        val unifiedAlbum = UnifiedAlbum(
            id = if (al.id > 0L) com.lin0721.linmusic.core.platform.AlbumId.netease(al.id) else null,
            name = al.name,
            coverUrl = al.picUrl,
            artists = al.artists.map { it.toUnified(MusicPlatform.NETEASE) },
            publishTimeMs = al.publishTime
        )
        return UnifiedTrack(
            id = TrackId.netease(id),
            name = name,
            artists = unifiedArtists,
            artistNames = unifiedArtists.joinToString(" / ") { it.name },
            album = unifiedAlbum,
            coverUrl = al.picUrl,
            maxQuality = UnifiedAudioQuality.fromNeteaseCode(privilege?.maxBrLevel),
            fee = fee,
            durationMs = dt,
            playable = privilege?.st?.let { it >= 0 } ?: true
        )
    }
}

class KugouPlatformDiscoverRepository(
    private val discoverService: KugouDiscoverService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformDiscoverRepository {

    override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getDailyRecommendSongs().map { res ->
                res.tracks.map { it.toUnifiedDailySong() }
            }
        )
    }

    override fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode
    ): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getPersonalFm(mode = mode.toKugouFmMode()).map { res ->
                res.tracks.map { it.toUnifiedTrack() }
            }
        )
    }

    override fun reportPersonalFmPlay(
        platform: MusicPlatform,
        mode: PersonalFmMode,
        feedback: PersonalFmFeedback,
        remainCount: Int
    ): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        val hash = (feedback.track.kugouMeta?.hash ?: feedback.track.id.rawId).trim().lowercase()
        if (hash.isBlank()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        emit(
            discoverService.getPersonalFm(
                action = "play",
                mode = mode.toKugouFmMode(),
                remainSongCnt = remainCount.coerceAtLeast(0),
                isOverplay = feedback.finished,
                hash = hash,
                songId = feedback.track.kugouMeta?.mixSongId,
                playTime = feedback.playedSeconds.coerceAtLeast(0L)
            ).map { res ->
                res.tracks.map { it.toUnifiedTrack() }
            }
        )
    }

    override fun markFmSongLiked(
        platform: MusicPlatform,
        track: UnifiedTrack,
        liked: Boolean,
        playedSeconds: Long
    ): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.success(Unit))
            return@flow
        }
        val hash = (track.kugouMeta?.hash ?: track.id.rawId).trim().lowercase()
        if (hash.isBlank()) {
            emit(Result.success(Unit))
            return@flow
        }
        emit(
            discoverService.getPersonalFm(
                action = if (liked) "click_red" else "cancel_red",
                hash = hash,
                songId = track.kugouMeta?.mixSongId,
                playTime = playedSeconds.coerceAtLeast(0L)
            ).map { }
        )
    }

    private fun PersonalFmMode.toKugouFmMode(): String = when (this) {
        PersonalFmMode.KUGOU_SMALL -> "small"
        PersonalFmMode.KUGOU_CLIMAX -> "peak"
        else -> "normal"
    }

    override fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long
    ): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.success(Unit))
            return@flow
        }
        val hash = (track.kugouMeta?.hash ?: track.id.rawId).trim().lowercase()
        if (hash.isBlank()) {
            emit(Result.success(Unit))
            return@flow
        }
        emit(
            discoverService.getPersonalFm(
                action = "garbage",
                hash = hash,
                songId = track.kugouMeta?.mixSongId,
                playTime = playedSeconds.coerceAtLeast(0L)
            ).map { }
        )
    }

    override fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int,
        pageSize: Int
    ): Flow<Result<UnifiedDiscoverPlaylistPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getRecommendedPlaylists(page = page, pageSize = pageSize).map { res ->
                UnifiedDiscoverPlaylistPage(
                    playlists = res.playlists.map { dto ->
                        UnifiedPlaylist(
                            id = dto.preferredPlaylistId(),
                            name = dto.name,
                            coverUrl = dto.coverUrl,
                            description = dto.intro.takeIf { it.isNotBlank() },
                            playCount = dto.playCount,
                            creator = dto.toCreatorOrNull(),
                            tags = dto.tags
                        )
                    },
                    page = res.page,
                    hasMore = res.hasMore
                )
            }
        )
    }

    override fun getCategoryCovers(platform: MusicPlatform, categoryIds: List<Int>): Flow<Result<Map<Int, String>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getCategoryCovers(categoryIds))
    }

    override fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag): List<PlaylistCategorySort> =
        if (category.id == KUGOU_SELECTED_CATEGORY_ID) {
            listOf(PlaylistCategorySort.RECOMMENDED)
        } else {
            listOf(PlaylistCategorySort.RECOMMENDED, PlaylistCategorySort.HOT, PlaylistCategorySort.NEWEST)
        }

    override fun getCategoryPlaylists(
        platform: MusicPlatform,
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String?
    ): Flow<Result<UnifiedCategoryPlaylistsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val kugouSort = when (sort) {
            PlaylistCategorySort.HOT -> 1
            PlaylistCategorySort.NEWEST -> 2
            else -> 3
        }
        suspend fun request() = discoverService.getRecommendedPlaylists(
            categoryId = category.id,
            page = page,
            pageSize = CATEGORY_PAGE_SIZE,
            sort = kugouSort
        )
        var res = request()
        // 酷狗偶尔返回空列表
        if (page == 1 && res.getOrNull()?.playlists?.isEmpty() == true) res = request()
        emit(
            res.map { data ->
                val list = data.playlists.map { dto ->
                    UnifiedPlaylist(
                        id = dto.preferredPlaylistId(),
                        name = dto.name,
                        coverUrl = dto.coverUrl,
                        description = cleanPlaylistBlurb(dto.intro).ifEmpty { null },
                        playCount = dto.playCount,
                        creator = dto.toCreatorOrNull(),
                        tags = dto.tags
                    )
                }
                val next = if (data.hasMore && list.isNotEmpty()) (data.page + 1).toString() else null
                UnifiedCategoryPlaylistsPage(playlists = list, nextCursor = next)
            }
        )
    }

    override fun getPlaylistTags(platform: MusicPlatform): Flow<Result<List<UnifiedPlaylistTag>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getPlaylistTags().map { list ->
                list.map { it.toUnified() }
            }
        )
    }

    override fun getFollowNewAlbums(
        platform: MusicPlatform,
        lastAlbumId: Long,
        pageSize: Int
    ): Flow<Result<UnifiedFollowNewAlbumsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getFollowNewAlbums(
                lastAlbumId = lastAlbumId,
                pageSize = pageSize
            ).map { page ->
                UnifiedFollowNewAlbumsPage(
                    label = page.label,
                    albums = page.albums.map { dto ->
                        UnifiedFollowNewAlbum(
                            id = AlbumId.kugou(dto.albumId.toString()),
                            name = dto.albumName,
                            artistName = dto.authorName,
                            coverUrl = dto.coverUrl,
                            publishDate = dto.publishDate,
                            songCount = dto.songCount,
                            albumType = dto.albumType
                        )
                    },
                    lastAlbumId = page.lastAlbumId,
                    hasMore = page.hasMore
                )
            }
        )
    }

    private fun com.lin0721.linmusic.core.kugou.KugouPlaylistTagDto.toUnified(): UnifiedPlaylistTag =
        UnifiedPlaylistTag(
            id = tagId,
            name = tagName,
            children = children.map { it.toUnified() }
        )

    override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRankList().map { list -> list.map { it.toUnifiedRank() } })
    }

    override fun getStyleRecommend(
        platform: MusicPlatform,
        tagId: String
    ): Flow<Result<UnifiedStyleRecommend>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getStyleRecommend(tagIds = tagId).map { it.toUnifiedStyleRecommend() })
    }

    override fun getNewSongs(
        platform: MusicPlatform,
        region: MusicRegion,
        page: Int
    ): Flow<Result<UnifiedNewSongsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val safePage = page.coerceAtLeast(1)
        emit(
            discoverService.getNewSongs(page = safePage, pageSize = NEW_RELEASE_PAGE_SIZE).map { list ->
                UnifiedNewSongsPage(
                    songs = list.map { dto ->
                        UnifiedNewSong(
                            track = dto.toUnifiedTrack(),
                            publishDate = dto.publishDate
                        )
                    },
                    page = safePage,
                    hasMore = list.size >= NEW_RELEASE_PAGE_SIZE
                )
            }
        )
    }

    override fun getNewAlbums(
        platform: MusicPlatform,
        region: MusicRegion?,
        page: Int
    ): Flow<Result<UnifiedNewAlbumsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val safePage = page.coerceAtLeast(1)
        emit(
            discoverService.getNewAlbums(page = safePage, pageSize = NEW_RELEASE_PAGE_SIZE).map { list ->
                UnifiedNewAlbumsPage(
                    albums = list.map { it.toUnifiedAlbum() },
                    page = safePage,
                    hasMore = list.size >= NEW_RELEASE_PAGE_SIZE
                )
            }
        )
    }

    override fun getScenes(platform: MusicPlatform): Flow<Result<List<UnifiedScene>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getScenes())
    }

    override fun getSceneTracks(
        scene: UnifiedScene,
        tagId: Long,
        page: Int
    ): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getSceneTracks(
                sceneId = scene.id,
                moduleId = scene.moduleId,
                tagId = tagId,
                page = page
            ).map { list -> list.map { it.toUnifiedTrack() } }
        )
    }

    override fun getRadioGroups(platform: MusicPlatform): Flow<Result<List<UnifiedRadioGroup>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val result = runCatchingCancellable {
            coroutineScope {
                val rcmdDeferred = async { discoverService.getRecommendedRadios() }
                val classDeferred = async { discoverService.getRadioCategories() }
                val rcmdRes = rcmdDeferred.await()
                val classRes = classDeferred.await()
                if (rcmdRes.isFailure && classRes.isFailure) {
                    throw (rcmdRes.exceptionOrNull()
                        ?: classRes.exceptionOrNull()
                        ?: IllegalStateException("获取酷狗电台列表失败"))
                }
                buildList {
                    val rcmd = rcmdRes.getOrNull().orEmpty()
                    if (rcmd.isNotEmpty()) {
                        add(UnifiedRadioGroup(name = "", stations = rcmd))
                    }
                    classRes.getOrNull().orEmpty()
                        .filter { it.stations.isNotEmpty() }
                        .let(::addAll)
                }
            }
        }
        emit(result)
    }

    override fun getRadioTracks(
        station: UnifiedRadioStation,
        offset: Int
    ): Flow<Result<UnifiedRadioTracks>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val fmId = station.id.toLongOrNull()
        if (fmId == null || fmId <= 0L) {
            emit(Result.failure(IllegalArgumentException("无效酷狗电台 ID: ${station.id}")))
            return@flow
        }
        emit(
            discoverService.getRadioTracks(
                fmId = fmId,
                fmType = station.type,
                offset = offset
            ).map { (tracks, nextOffset) ->
                UnifiedRadioTracks(
                    tracks = tracks.map { it.toUnifiedTrack() },
                    nextOffset = nextOffset
                )
            }
        )
    }

    override fun getRankPeriods(rank: UnifiedRank): Flow<Result<List<UnifiedRankPeriod>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val rankId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
        if (rankId == null || rankId <= 0L) {
            emit(Result.failure(IllegalArgumentException("无效酷狗排行榜 ID: ${rank.id}")))
            return@flow
        }
        emit(discoverService.getRankPeriods(rankId))
    }

    override fun getRankTracks(
        rank: UnifiedRank,
        page: Int,
        pageSize: Int,
        query: UnifiedRankQuery
    ): Flow<Result<UnifiedRankTracksPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val rankId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
        if (rankId == null || rankId <= 0L) {
            emit(Result.failure(IllegalArgumentException("无效酷狗排行榜 ID: ${rank.id}")))
            return@flow
        }
        val effectiveCid = query.periodId.toLongOrNull()?.takeIf { it > 0L } ?: rank.rankCid
        val kugouType = when (query.filter) {
            RankFilter.ALL -> 1
            RankFilter.RECENT_YEAR -> 2
            RankFilter.NEW_ENTRY -> 3
        }
        val (tracksResult, infoDto) = if (page == 1) {
            coroutineScope {
                val infoCall = async { discoverService.getRankInfo(rankId, effectiveCid).getOrNull() }
                val tracksCall = async {
                    discoverService.getRankTracks(
                        rankId = rankId,
                        rankCid = effectiveCid,
                        page = page,
                        pageSize = pageSize,
                        type = kugouType
                    )
                }
                tracksCall.await() to infoCall.await()
            }
        } else {
            discoverService.getRankTracks(
                rankId = rankId,
                rankCid = effectiveCid,
                page = page,
                pageSize = pageSize,
                type = kugouType
            ) to null
        }
        emit(
            tracksResult.map { res ->
                val unifiedTracks = res.tracks.map { it.toUnifiedTrack() }
                val metas = res.entryMeta.values
                val isAllLastZero = metas.isNotEmpty() && metas.all { it.lastOriginalIndex == 0 }
                val positions = LinkedHashMap<TrackId, Int>()
                val trends = LinkedHashMap<TrackId, UnifiedRankTrend>()
                val daysOnRank = LinkedHashMap<TrackId, Int>()
                for ((dto, track) in res.tracks.zip(unifiedTracks)) {
                    val meta = res.entryMeta[dto.hash] ?: continue
                    if (meta.originalIndex > 0) positions[track.id] = meta.originalIndex
                    if (meta.rankCount > 0) daysOnRank[track.id] = meta.rankCount
                    if (!isAllLastZero) {
                        val last = meta.lastOriginalIndex
                        val curr = meta.originalIndex
                        trends[track.id] = when {
                            last == 0 -> UnifiedRankTrend(RankTrend.NEW)
                            curr > 0 && curr < last -> UnifiedRankTrend(RankTrend.UP, (last - curr).toString())
                            curr > 0 && curr > last -> UnifiedRankTrend(RankTrend.DOWN, (curr - last).toString())
                            else -> UnifiedRankTrend(RankTrend.SAME)
                        }
                    }
                }
                val filterCounts = buildMap {
                    if (infoDto != null) {
                        if (infoDto.allTotal >= 0) put(RankFilter.ALL, infoDto.allTotal)
                        if (infoDto.recentYearTotal >= 0) put(RankFilter.RECENT_YEAR, infoDto.recentYearTotal)
                        if (infoDto.newTotal >= 0) put(RankFilter.NEW_ENTRY, infoDto.newTotal)
                    }
                }
                val resolvedRank = if (infoDto != null) {
                    rank.copy(
                        name = infoDto.name.ifBlank { rank.name },
                        intro = infoDto.intro.ifBlank { rank.intro },
                        coverUrl = infoDto.coverUrl.ifBlank { rank.coverUrl }
                    )
                } else {
                    rank
                }
                UnifiedRankTracksPage(
                    rank = resolvedRank,
                    tracks = unifiedTracks,
                    totalCount = res.totalCount,
                    page = res.page,
                    hasMore = res.hasMore,
                    trends = trends,
                    positions = positions,
                    daysOnRank = daysOnRank,
                    updateNote = infoDto?.updateNote.orEmpty(),
                    period = effectiveCid.takeIf { it > 0L }?.let { UnifiedRankPeriod(id = it.toString()) },
                    filterCounts = filterCounts
                )
            }
        )
    }

    override fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean
    ): Flow<Result<UnifiedDiscoverFeed>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val result = runCatchingCancellable {
            coroutineScope {
                val dailyDeferred = async { discoverService.getDailyRecommendSongs() }
                val playlistDeferred = async { discoverService.getRecommendedPlaylists(page = 1, pageSize = 30) }

                val dailyRes = dailyDeferred.await()
                val playlistRes = playlistDeferred.await()

                if (dailyRes.isFailure && playlistRes.isFailure) {
                    throw (playlistRes.exceptionOrNull()
                        ?: dailyRes.exceptionOrNull()
                        ?: IllegalStateException("获取酷狗发现页数据失败"))
                }

                UnifiedDiscoverFeed(
                    platform = MusicPlatform.KUGOU,
                    dailySongs = dailyRes.getOrNull()?.tracks.orEmpty().map { it.toUnifiedDailySong() },
                    recommendPlaylists = playlistRes.getOrNull()?.playlists.orEmpty().map { dto ->
                        UnifiedPlaylist(
                            id = dto.preferredPlaylistId(),
                            name = dto.name,
                            coverUrl = dto.coverUrl,
                            description = dto.intro.takeIf { it.isNotBlank() },
                            playCount = dto.playCount,
                            creator = dto.toCreatorOrNull(),
                            tags = dto.tags
                        )
                    },
                    recommendPlaylistsHasMore = playlistRes.getOrNull()?.hasMore ?: false
                )
            }
        }
        emit(result)
    }

    private fun KugouTrackItemDto.toUnifiedDailySong(): UnifiedDailySong =
        UnifiedDailySong(
            track = toUnifiedTrack(),
            reason = reason,
            subReason = subReason
        )

    private fun KugouRankDto.toUnifiedRank(): UnifiedRank =
        UnifiedRank(
            platform = MusicPlatform.KUGOU,
            id = rankId.toString(),
            rawRankId = rankId,
            rankCid = rankCid,
            name = name,
            coverUrl = coverUrl,
            updateFrequency = updateFrequency,
            topSongs = topSongs,
            intro = intro,
            groupId = classify,
            playCount = playTimes,
            topTracks = topTracks.map { UnifiedRankSong(name = it.name, artist = it.artist) }
        )

    private fun KugouNewAlbumDto.toUnifiedAlbum(): UnifiedAlbum =
        UnifiedAlbum(
            id = AlbumId.kugou(albumId.toString()),
            name = albumName,
            coverUrl = coverUrl,
            artists = singerName.split("、", "/", ",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { UnifiedArtist(name = it) },
            publishTimeMs = parseKugouDateTimeMs(publishTime)
        )

    private fun KugouStyleRecommendResult.toUnifiedStyleRecommend(): UnifiedStyleRecommend =
        UnifiedStyleRecommend(
            title = title,
            tracks = tracks.map { it.toUnifiedTrack() },
            tagId = tagId,
            tagGroups = tagGroups.map { group ->
                UnifiedStyleTagGroup(
                    name = group.name,
                    tags = group.tags.map { UnifiedStyleTag(id = it.id, name = it.name) }
                )
            }
        )

    private companion object {
        const val NEW_RELEASE_PAGE_SIZE = 30
    }
}

// 跨平台发现路由器：目标平台关闭或未注册时自动回退网易并跳过请求
class PlatformDiscoverRouter(
    private val repositories: Map<MusicPlatform, PlatformDiscoverRepository>,
    private val enablement: PlatformEnablement = PlatformEnablement.AlwaysEnabled
) : PlatformDiscoverRepository {

    suspend fun resolveBrowsePlatform(requested: MusicPlatform): MusicPlatform =
        if (requested != MusicPlatform.NETEASE && repositories.containsKey(requested) && enablement.isEnabled(requested)) {
            requested
        } else {
            MusicPlatform.NETEASE
        }

    override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> =
        routeWithFallback(platform) { repo, target -> repo.getDailyRecommendSongs(target) }

    override fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode
    ): Flow<Result<List<UnifiedTrack>>> =
        routeWithFallback(platform) { repo, target -> repo.getPersonalFmSongs(target, mode) }

    override fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long
    ): Flow<Result<Unit>> {
        val repo = repositories[platform] ?: return flowOf(Result.success(Unit))
        return if (platform == MusicPlatform.NETEASE) {
            repo.trashFmSong(platform, track, playedSeconds)
        } else {
            flow {
                if (!enablement.isEnabled(platform)) {
                    emit(Result.success(Unit))
                } else {
                    emitAll(repo.trashFmSong(platform, track, playedSeconds))
                }
            }
        }
    }

    override fun reportPersonalFmPlay(
        platform: MusicPlatform,
        mode: PersonalFmMode,
        feedback: PersonalFmFeedback,
        remainCount: Int
    ): Flow<Result<List<UnifiedTrack>>> {
        val repo = repositories[platform] ?: return flowOf(Result.success(emptyList()))
        if (platform == MusicPlatform.NETEASE) {
            return repo.reportPersonalFmPlay(platform, mode, feedback, remainCount)
        }
        return flow {
            if (!enablement.isEnabled(platform)) {
                emit(Result.success(emptyList()))
            } else {
                emitAll(repo.reportPersonalFmPlay(platform, mode, feedback, remainCount))
            }
        }
    }

    override fun markFmSongLiked(
        platform: MusicPlatform,
        track: UnifiedTrack,
        liked: Boolean,
        playedSeconds: Long
    ): Flow<Result<Unit>> {
        val repo = repositories[platform] ?: return flowOf(Result.success(Unit))
        if (platform == MusicPlatform.NETEASE) {
            return repo.markFmSongLiked(platform, track, liked, playedSeconds)
        }
        return flow {
            if (!enablement.isEnabled(platform)) {
                emit(Result.success(Unit))
            } else {
                emitAll(repo.markFmSongLiked(platform, track, liked, playedSeconds))
            }
        }
    }

    override fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int,
        pageSize: Int
    ): Flow<Result<UnifiedDiscoverPlaylistPage>> =
        routeWithFallback(platform) { repo, target ->
            repo.getRecommendedPlaylists(target, page, pageSize)
        }

    override fun getPlaylistTags(platform: MusicPlatform): Flow<Result<List<UnifiedPlaylistTag>>> =
        routeWithFallback(platform) { repo, target -> repo.getPlaylistTags(target) }

    override fun getFollowNewAlbums(
        platform: MusicPlatform,
        lastAlbumId: Long,
        pageSize: Int
    ): Flow<Result<UnifiedFollowNewAlbumsPage>> =
        routeWithFallback(platform) { repo, target ->
            repo.getFollowNewAlbums(target, lastAlbumId, pageSize)
        }

    override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> =
        routeWithFallback(platform) { repo, target -> repo.getRankList(target) }

    override fun getRankPeriods(rank: UnifiedRank): Flow<Result<List<UnifiedRankPeriod>>> {
        val platform = rank.platform
        val repo = repositories[platform]
            ?: return flowOf(Result.failure(UnsupportedOperationException("暂不支持该平台榜单: ${platform.key}")))
        return if (platform == MusicPlatform.NETEASE) {
            repo.getRankPeriods(rank)
        } else {
            flow {
                if (!enablement.isEnabled(platform)) {
                    emit(Result.failure(IllegalStateException("${platform.displayName}平台已关闭")))
                } else {
                    emitAll(repo.getRankPeriods(rank))
                }
            }
        }
    }

    override fun getRankTracks(
        rank: UnifiedRank,
        page: Int,
        pageSize: Int,
        query: UnifiedRankQuery
    ): Flow<Result<UnifiedRankTracksPage>> {
        val platform = rank.platform
        val repo = repositories[platform]
            ?: return flowOf(Result.failure(UnsupportedOperationException("暂不支持该平台榜单: ${platform.key}")))
        return if (platform == MusicPlatform.NETEASE) {
            repo.getRankTracks(rank, page, pageSize, query)
        } else {
            flow {
                if (!enablement.isEnabled(platform)) {
                    emit(Result.failure(IllegalStateException("${platform.displayName}平台已关闭")))
                } else {
                    emitAll(repo.getRankTracks(rank, page, pageSize, query))
                }
            }
        }
    }

    override fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean
    ): Flow<Result<UnifiedDiscoverFeed>> =
        routeWithFallback(platform) { repo, target -> repo.getDiscoverFeed(target, refresh) }

    override fun getStyleRecommend(
        platform: MusicPlatform,
        tagId: String
    ): Flow<Result<UnifiedStyleRecommend>> =
        routeWithFallback(platform) { repo, target -> repo.getStyleRecommend(target, tagId) }

    override fun getNewSongs(
        platform: MusicPlatform,
        region: MusicRegion,
        page: Int
    ): Flow<Result<UnifiedNewSongsPage>> =
        routeWithFallback(platform) { repo, target -> repo.getNewSongs(target, region, page) }

    override fun getNewAlbums(
        platform: MusicPlatform,
        region: MusicRegion?,
        page: Int
    ): Flow<Result<UnifiedNewAlbumsPage>> =
        routeWithFallback(platform) { repo, target -> repo.getNewAlbums(target, region, page) }

    override fun getScenes(platform: MusicPlatform): Flow<Result<List<UnifiedScene>>> =
        routePlatformOnly(platform, emptyList()) { repo, target -> repo.getScenes(target) }

    override fun getSceneTracks(
        scene: UnifiedScene,
        tagId: Long,
        page: Int
    ): Flow<Result<List<UnifiedTrack>>> =
        routePlatformOnly(scene.platform, emptyList()) { repo, _ -> repo.getSceneTracks(scene, tagId, page) }

    override fun getRadioGroups(platform: MusicPlatform): Flow<Result<List<UnifiedRadioGroup>>> =
        routePlatformOnly(platform, emptyList()) { repo, target -> repo.getRadioGroups(target) }

    override fun getRadioTracks(
        station: UnifiedRadioStation,
        offset: Int
    ): Flow<Result<UnifiedRadioTracks>> =
        routePlatformOnly(station.platform, UnifiedRadioTracks()) { repo, _ -> repo.getRadioTracks(station, offset) }

    override fun getCategoryCovers(platform: MusicPlatform, categoryIds: List<Int>): Flow<Result<Map<Int, String>>> =
        routePlatformOnly(platform, emptyMap()) { repo, target -> repo.getCategoryCovers(target, categoryIds) }

    override fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag): List<PlaylistCategorySort> =
        repositories[platform]?.categorySorts(platform, category).orEmpty()

    override fun getCategoryPlaylists(
        platform: MusicPlatform,
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String?
    ): Flow<Result<UnifiedCategoryPlaylistsPage>> =
        routePlatformOnly(platform, UnifiedCategoryPlaylistsPage(emptyList())) { repo, target ->
            repo.getCategoryPlaylists(target, category, sort, cursor)
        }

    override fun getArtistLibrary(
        platform: MusicPlatform,
        query: UnifiedArtistQuery,
        page: Int
    ): Flow<Result<UnifiedArtistsPage>> =
        routePlatformOnly(platform, UnifiedArtistsPage(page = page)) { repo, target ->
            repo.getArtistLibrary(target, query, page)
        }

    private fun <T> routePlatformOnly(
        platform: MusicPlatform,
        fallbackEmpty: T,
        call: (PlatformDiscoverRepository, MusicPlatform) -> Flow<Result<T>>
    ): Flow<Result<T>> = flow {
        val repo = repositories[platform]
        if (repo == null) {
            emit(Result.success(fallbackEmpty))
            return@flow
        }
        if (platform != MusicPlatform.NETEASE && !enablement.isEnabled(platform)) {
            emit(Result.failure(IllegalStateException("${platform.displayName}平台已关闭")))
            return@flow
        }
        emitAll(call(repo, platform))
    }

    private fun <T> routeWithFallback(
        requested: MusicPlatform,
        call: (PlatformDiscoverRepository, MusicPlatform) -> Flow<Result<T>>
    ): Flow<Result<T>> = flow {
        val target = resolveBrowsePlatform(requested)
        val repo = repositories[target]
            ?: repositories[MusicPlatform.NETEASE]
            ?: run {
                emit(Result.failure(UnsupportedOperationException("暂不支持该平台发现: ${target.key}")))
                return@flow
            }
        emitAll(call(repo, target))
    }
}
