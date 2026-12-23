package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.qq.QqAlbumService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class QqPlatformAlbumRepository(
    private val albumService: QqAlbumService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformAlbumRepository {

    override fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val detail = albumService.getAlbumDetail(albumId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val firstPage = albumService.getAlbumSongs(albumId.rawId, offset = 0, limit = QQ_ALBUM_PAGE_SIZE).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val songs = firstPage.songs.toMutableList()
        var fetched = firstPage.songs.size
        var page = 1
        while (fetched < firstPage.totalCount && page < QQ_ALBUM_MAX_PAGES) {
            val next = albumService.getAlbumSongs(
                albumId.rawId,
                offset = page * QQ_ALBUM_PAGE_SIZE,
                limit = QQ_ALBUM_PAGE_SIZE
            ).getOrNull()?.songs.orEmpty()
            if (next.isEmpty()) break
            songs += next
            fetched += next.size
            page++
        }
        val canonicalId = detail.mid.ifBlank { albumId.rawId }
        emit(
            Result.success(
                UnifiedAlbumDetail(
                    id = AlbumId.of(MusicPlatform.QQ, canonicalId),
                    name = detail.name,
                    coverUrl = detail.coverUrl,
                    description = detail.description,
                    publishTimeMs = detail.publishTimeMs,
                    artists = detail.artists,
                    tracks = songs,
                    trackCount = firstPage.totalCount.takeIf { it > 0 } ?: songs.size,
                    language = detail.language
                )
            )
        )
    }

    override fun getAlbumSongs(albumId: AlbumId, offset: Int, limit: Int): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val safeLimit = limit.coerceIn(1, QQ_ALBUM_PAGE_SIZE)
        emit(albumService.getAlbumSongs(albumId.rawId, offset = offset.coerceAtLeast(0), limit = safeLimit).map { it.songs })
    }

    override fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(albumService.setAlbumFavorite(albumId.rawId, subscribe))
    }
}

private const val QQ_ALBUM_PAGE_SIZE = 50
private const val QQ_ALBUM_MAX_PAGES = 20
