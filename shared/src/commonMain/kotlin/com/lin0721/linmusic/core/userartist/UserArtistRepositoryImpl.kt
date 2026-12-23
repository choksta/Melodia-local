package com.lin0721.linmusic.core.userartist

import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.model.ArtistInfo
import com.lin0721.linmusic.core.network.fetchAllPages
import com.lin0721.linmusic.core.network.toNeteaseFetchedPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private const val TAG = "UserArtistRepositoryImpl"

// 翻页上限，防止服务端异常时无限请求
private const val MAX_SUBLIST_PAGES = 50

class UserArtistRepositoryImpl(
    private val apiService: UserArtistApi,
    private val offline: OfflineFallback
) : UserArtistRepository {

    override fun getFavoriteArtists(): Flow<Result<List<ArtistInfo>>> =
        offline.cached("favorite_artists") { remoteFavoriteArtists() }

    private fun remoteFavoriteArtists(): Flow<Result<List<ArtistInfo>>> = flow {
        // emit 放在 fetchAllPages 之外，避免 .first() 等短路算子的取消信号被 catch 误捕获
        val result = fetchAllPages(
            pageSize = ARTIST_SUBLIST_PAGE_SIZE,
            maxPages = MAX_SUBLIST_PAGES,
            logTag = TAG,
            allowPartial = false,
            keyOf = { it.id }
        ) { _, offset ->
            val response = apiService.getArtistSublist(
                ArtistSublistRequest(limit = ARTIST_SUBLIST_PAGE_SIZE, offset = offset)
            )
            toNeteaseFetchedPage(
                response = response,
                code = { it.code },
                items = { it.data },
                hasMore = { it.hasMore },
                logTag = TAG
            )
        }.map { list ->
            list.map { dto ->
                ArtistInfo(
                    id = dto.id,
                    name = dto.name,
                    avatarUrl = dto.img1v1Url.takeIf { it.isNotBlank() } ?: dto.picUrl
                )
            }
        }
        emit(result)
    }
}
