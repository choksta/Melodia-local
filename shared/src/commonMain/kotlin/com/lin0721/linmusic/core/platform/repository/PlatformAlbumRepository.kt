package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.kugou.KugouAlbumService
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class UnifiedAlbumDetail(
    val id: AlbumId,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val publishTimeMs: Long = 0L,
    val artists: List<UnifiedArtist> = emptyList(),
    val tracks: List<UnifiedTrack> = emptyList(),
    val trackCount: Int = tracks.size,
    val isSubscribed: Boolean = false,
    val language: String = ""
)

interface PlatformAlbumRepository {
    fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>>
    fun getAlbumSongs(albumId: AlbumId, offset: Int = 0, limit: Int = 30): Flow<Result<List<UnifiedTrack>>>
    fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>>
}

class NeteasePlatformAlbumRepository(
    private val playlistRepository: PlaylistRepository
) : PlatformAlbumRepository {

    override fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>> {
        val id = albumId.neteaseIdOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云专辑 ID: ${albumId.canonical}")))
        return playlistRepository.getAlbumDetail(id).map { result ->
            result.map { detail ->
                val tracks = detail.tracks.map { it.toUnified() }
                UnifiedAlbumDetail(
                    id = AlbumId.netease(detail.id.takeIf { it > 0L } ?: id),
                    name = detail.name,
                    coverUrl = detail.coverImgUrl,
                    description = detail.description.orEmpty(),
                    publishTimeMs = detail.albumPublishTime,
                    artists = detail.artists.map { it.toUnified(MusicPlatform.NETEASE) },
                    tracks = tracks,
                    trackCount = detail.trackCount.takeIf { it > 0 } ?: tracks.size,
                    isSubscribed = detail.subscribed
                )
            }
        }
    }

    override fun getAlbumSongs(albumId: AlbumId, offset: Int, limit: Int): Flow<Result<List<UnifiedTrack>>> =
        getAlbumDetail(albumId).map { result ->
            result.map { detail ->
                val start = offset.coerceAtLeast(0)
                if (start >= detail.tracks.size) emptyList()
                else detail.tracks.subList(start, minOf(start + limit.coerceAtLeast(1), detail.tracks.size))
            }
        }

    override fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>> {
        val id = albumId.neteaseIdOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云专辑 ID: ${albumId.canonical}")))
        return playlistRepository.subscribeAlbum(id, subscribe)
    }
}

class KugouPlatformAlbumRepository(
    private val albumService: KugouAlbumService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformAlbumRepository {

    override fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val detail = albumService.getAlbumDetail(albumId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val songs = fetchAllAlbumTracks("KugouPlatformAlbumRepository", KUGOU_ALBUM_PAGE_SIZE) { pageIndex ->
            albumService.getAlbumSongs(albumId.rawId, page = pageIndex + 1, pageSize = KUGOU_ALBUM_PAGE_SIZE)
                .map { page -> AlbumTrackPage(page.songs.map { it.toUnifiedTrack() }, page.totalCount) }
        }.getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val unifiedArtists = if (detail.authors.isNotEmpty()) {
            detail.authors.map { it.toUnifiedArtist() }
        } else {
            detail.authorName.split("、", "/", ",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { UnifiedArtist(id = null, name = it) }
        }
        emit(
            Result.success(
                UnifiedAlbumDetail(
                    id = AlbumId.kugou(detail.albumId),
                    name = detail.name,
                    coverUrl = detail.coverUrl,
                    description = detail.intro,
                    publishTimeMs = detail.publishTimeMs,
                    artists = unifiedArtists,
                    tracks = songs.tracks,
                    trackCount = detail.songCount.takeIf { it > 0 } ?: songs.totalCount,
                    language = detail.language
                )
            )
        )
    }

    override fun getAlbumSongs(albumId: AlbumId, offset: Int, limit: Int): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val pageSize = limit.coerceIn(1, KUGOU_ALBUM_PAGE_SIZE)
        val page = (offset.coerceAtLeast(0) / pageSize) + 1
        emit(albumService.getAlbumSongs(albumId.rawId, page = page, pageSize = pageSize).map { p ->
            p.songs.map { it.toUnifiedTrack() }
        })
    }

    override fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>> =
        flowOf(Result.failure(UnsupportedOperationException("酷狗暂不支持专辑收藏操作")))
}

class PlatformAlbumRouter(
    private val repositories: Map<MusicPlatform, PlatformAlbumRepository>,
    private val enablement: PlatformEnablement = PlatformEnablement.AlwaysEnabled
) : PlatformAlbumRepository {

    override fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>> =
        route(albumId) { it.getAlbumDetail(albumId) }

    override fun getAlbumSongs(albumId: AlbumId, offset: Int, limit: Int): Flow<Result<List<UnifiedTrack>>> =
        route(albumId) { it.getAlbumSongs(albumId, offset, limit) }

    override fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>> =
        route(albumId) { it.subscribeAlbum(albumId, subscribe) }

    private fun <T> route(
        albumId: AlbumId,
        call: (PlatformAlbumRepository) -> Flow<Result<T>>
    ): Flow<Result<T>> {
        val platform = albumId.platform
        val repo = repositories[platform]
            ?: return flowOf(Result.failure(UnsupportedOperationException("暂不支持该平台专辑详情: ${platform.key}")))
        return if (platform == MusicPlatform.NETEASE) {
            call(repo)
        } else {
            flow {
                if (!enablement.isEnabled(platform)) {
                    emit(Result.failure(IllegalStateException("${platform.displayName}平台已关闭")))
                } else {
                    emitAll(call(repo))
                }
            }
        }
    }
}

// album_audio/lite 的 pagesize 超过 50 会返回 20010 invalid param（实测）
private const val KUGOU_ALBUM_PAGE_SIZE = 50

// 长音频专辑可达数千首，仅用于防止总数异常时无限翻页
private const val ALBUM_MAX_PAGES = 200
private const val ALBUM_PAGE_CONCURRENCY = 4

internal data class AlbumTrackPage(val tracks: List<UnifiedTrack>, val totalCount: Int)

// 首页取得总数后并发拉取其余页，任一页失败即取消剩余请求并整体失败
internal suspend fun fetchAllAlbumTracks(
    logTag: String,
    pageSize: Int,
    fetchPage: suspend (pageIndex: Int) -> Result<AlbumTrackPage>
): Result<AlbumTrackPage> {
    val first = fetchPage(0).getOrElse { return Result.failure(it) }
    val neededPages = (first.totalCount + pageSize - 1) / pageSize
    if (neededPages > ALBUM_MAX_PAGES) {
        AppLogger.w(logTag, "专辑共 ${first.totalCount} 首，超出翻页上限($ALBUM_MAX_PAGES)")
    }
    val semaphore = Semaphore(ALBUM_PAGE_CONCURRENCY)
    return runCatchingCancellable {
        val rest = coroutineScope {
            (1 until minOf(neededPages, ALBUM_MAX_PAGES)).map { pageIndex ->
                async { semaphore.withPermit { fetchPage(pageIndex).getOrThrow().tracks } }
            }.awaitAll()
        }
        val tracks = (first.tracks + rest.flatten()).distinctBy { it.id }
        AlbumTrackPage(tracks, first.totalCount.takeIf { it > 0 } ?: tracks.size)
    }
}
