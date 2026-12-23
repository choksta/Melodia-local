package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.qq.QqArtistService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class QqPlatformArtistRepository(
    private val artistService: QqArtistService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformArtistRepository {

    override fun getArtistDetail(artistId: ArtistId): Flow<Result<UnifiedArtistDetail>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val res = artistService.getArtistDetail(artistId.rawId).map { dto ->
            UnifiedArtistDetail(
                id = ArtistId.of(MusicPlatform.QQ, dto.mid),
                name = dto.name,
                coverUrl = dto.coverUrl,
                avatarUrl = dto.avatarUrl,
                briefDesc = dto.briefDesc,
                alias = dto.alias
            )
        }
        emit(res)
    }

    override fun getArtistTopSongs(artistId: ArtistId): Flow<Result<List<UnifiedTrack>>> =
        getArtistAllSongs(artistId, offset = 0, limit = 50, order = "hot")
            .map { result -> result.map { it.songs } }

    override fun getArtistAllSongs(
        artistId: ArtistId,
        offset: Int,
        limit: Int,
        order: String
    ): Flow<Result<UnifiedArtistSongsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val res = artistService.getArtistSongs(
            singerMid = artistId.rawId,
            offset = offset,
            limit = limit,
            order = order
        ).map { page ->
            UnifiedArtistSongsPage(
                songs = page.songs,
                hasMore = page.hasMore
            )
        }
        emit(res)
    }

    override fun getArtistAlbums(
        artistId: ArtistId,
        offset: Int,
        limit: Int,
        order: String
    ): Flow<Result<UnifiedArtistAlbumsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val res = artistService.getArtistAlbums(
            singerMid = artistId.rawId,
            offset = offset,
            limit = limit,
            order = order
        ).map { page ->
            UnifiedArtistAlbumsPage(
                albums = page.albums,
                hasMore = page.hasMore
            )
        }
        emit(res)
    }

    override fun subscribeArtist(artistId: ArtistId, subscribe: Boolean): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(artistService.setArtistFollowed(artistId.rawId, subscribe))
    }

    override fun checkArtistFollowed(artistId: ArtistId): Flow<Result<Boolean>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(artistService.isArtistFollowed(artistId.rawId))
    }

    override fun getArtistFansCount(artistId: ArtistId): Flow<Result<Long>> =
        flowOf(Result.success(0L))

    override fun getSimilarArtists(artistId: ArtistId): Flow<Result<List<UnifiedArtist>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(artistService.getSimilarArtists(artistId.rawId))
    }
}
