package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.qq.QQ_LIKED_DIRID
import com.lin0721.linmusic.core.qq.QqPlaylistService
import com.lin0721.linmusic.core.qq.QqUserPlaylistSummaryDto
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

// QQ 音乐曲库仓储：聚合自建歌单（含我喜欢）、收藏歌单、收藏专辑与关注歌手
class QqPlatformLibraryRepository(
    private val playlistService: QqPlaylistService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformLibraryRepository {

    override fun getUserPlaylists(accountId: AccountId, limit: Int): Flow<Result<List<UnifiedUserPlaylist>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val safeLimit = limit.coerceAtLeast(1)
        val created = playlistService.getCreatedPlaylists(accountId.rawId.toLongOrNull()).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val collected = fetchAllFavoritePlaylists(maxCount = safeLimit).getOrDefault(emptyList())
        val seenKeys = HashSet<String>()
        val merged = ArrayList<UnifiedUserPlaylist>()
        for (item in created + collected) {
            val mapped = item.toUnifiedUserPlaylist(fallbackAccountId = accountId)
            val dedupeKey = if (item.dirId == QQ_LIKED_DIRID) "dir:$QQ_LIKED_DIRID" else mapped.id.canonical
            if (seenKeys.add(dedupeKey)) {
                merged += mapped
                if (merged.size >= safeLimit) break
            }
        }
        emit(Result.success(merged))
    }

    override fun getFavoriteArtists(platform: MusicPlatform): Flow<Result<List<UnifiedArtist>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val collected = ArrayList<UnifiedArtist>()
        var page = 1
        while (page <= MAX_PAGES) {
            val res = playlistService.getFollowSingers(page = page, pageSize = PAGE_SIZE)
            val pageData = res.getOrElse {
                emit(if (collected.isEmpty()) Result.failure(it) else Result.success(collected))
                return@flow
            }
            collected += pageData.singers
            if (!pageData.hasMore || pageData.singers.isEmpty()) break
            page++
        }
        emit(Result.success(collected))
    }

    override fun getCollectedAlbums(platform: MusicPlatform, limit: Int): Flow<Result<List<UnifiedCollectedAlbum>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val safeLimit = limit.coerceAtLeast(1)
        val collected = ArrayList<UnifiedCollectedAlbum>()
        var page = 1
        while (page <= MAX_PAGES && collected.size < safeLimit) {
            val res = playlistService.getFavoriteAlbums(page = page, pageSize = minOf(PAGE_SIZE, safeLimit))
            val pageData = res.getOrElse {
                emit(if (collected.isEmpty()) Result.failure(it) else Result.success(collected))
                return@flow
            }
            pageData.albums.forEach { album ->
                val rawId = album.mid.ifBlank { album.id.toString() }
                if (rawId.isNotBlank() && rawId != "0") {
                    collected += UnifiedCollectedAlbum(
                        id = AlbumId.of(MusicPlatform.QQ, rawId),
                        name = album.name,
                        coverUrl = album.coverUrl,
                        artists = album.artists,
                        size = album.size,
                        subTimeMs = album.subTimeMs
                    )
                }
            }
            if (!pageData.hasMore || pageData.albums.isEmpty()) break
            page++
        }
        emit(Result.success(collected.take(safeLimit)))
    }

    override fun getUserRecord(accountId: AccountId, type: Int): Flow<Result<List<UnifiedUserRecordTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(Result.success(emptyList()))
    }

    override fun getUserSubcount(platform: MusicPlatform): Flow<Result<UnifiedUserSubcount>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val created = playlistService.getCreatedPlaylists().getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val favPlaylists = playlistService.getFavoritePlaylists(page = 1, pageSize = 1).getOrNull()
        val followSingers = playlistService.getFollowSingers(page = 1, pageSize = 1).getOrNull()
        emit(
            Result.success(
                UnifiedUserSubcount(
                    artistCount = followSingers?.total ?: 0,
                    createdPlaylistCount = created.size,
                    subPlaylistCount = favPlaylists?.total ?: 0
                )
            )
        )
    }

    override fun updatePlaylistOrder(platform: MusicPlatform, playlistIds: List<PlaylistId>): Flow<Result<Unit>> =
        flowOf(Result.failure(UnsupportedOperationException("QQ 音乐暂不支持批量重排歌单列表")))

    override fun setPlaylistTop(playlistId: PlaylistId, top: Boolean): Flow<Result<Unit>> =
        flowOf(Result.failure(UnsupportedOperationException("QQ 音乐暂不支持置顶歌单")))

    private suspend fun fetchAllFavoritePlaylists(maxCount: Int): Result<List<QqUserPlaylistSummaryDto>> {
        val collected = ArrayList<QqUserPlaylistSummaryDto>()
        var page = 1
        while (page <= MAX_PAGES && collected.size < maxCount) {
            val pageData = playlistService.getFavoritePlaylists(
                page = page,
                pageSize = minOf(PAGE_SIZE, maxCount)
            ).getOrElse {
                return if (collected.isEmpty()) Result.failure(it) else Result.success(collected)
            }
            collected += pageData.playlists
            if (!pageData.hasMore || pageData.playlists.isEmpty()) break
            page++
        }
        return Result.success(collected)
    }

    private fun QqUserPlaylistSummaryDto.toUnifiedUserPlaylist(fallbackAccountId: AccountId): UnifiedUserPlaylist {
        val rawId = when {
            tid > 0L -> tid.toString()
            dirId > 0 -> "dir:$dirId"
            else -> ""
        }
        val owner = uin.takeIf { it.isNotBlank() }?.let { AccountId.qq(it) } ?: fallbackAccountId
        return UnifiedUserPlaylist(
            id = PlaylistId.of(MusicPlatform.QQ, rawId),
            name = name,
            coverUrl = coverUrl,
            playCount = playCount,
            trackCount = trackCount,
            ownerId = owner,
            creator = if (nickname.isNotBlank() || uin.isNotBlank()) {
                UnifiedCreator(id = owner, nickname = nickname, avatarUrl = avatarUrl)
            } else {
                null
            },
            updateTimeMs = updateTimeMs,
            isLikedPlaylist = isLikedPlaylist,
            isPrivate = isPrivate,
            isCollected = isCollected,
            listId = dirId.takeIf { it > 0 }?.toLong()
        )
    }

    private companion object {
        private const val PAGE_SIZE = 50
        private const val MAX_PAGES = 20
    }
}
