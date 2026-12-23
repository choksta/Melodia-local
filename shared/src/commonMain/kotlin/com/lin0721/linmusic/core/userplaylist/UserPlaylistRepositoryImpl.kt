package com.lin0721.linmusic.core.userplaylist

import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.network.apiFlow
import com.lin0721.linmusic.core.network.fetchAllPages
import com.lin0721.linmusic.core.network.toNeteaseFetchedPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private const val TAG = "UserPlaylistRepositoryImpl"
private const val MAX_USER_PLAYLIST_PAGES = 40

class UserPlaylistRepositoryImpl(
    private val apiService: UserPlaylistApi,
    private val offline: OfflineFallback
) : UserPlaylistRepository {

    override fun getUserPlaylists(uid: Long, limit: Int): Flow<Result<List<UserPlaylist>>> =
        offline.cached("user_playlists_$uid") {
            flow {
                val safeLimit = limit.coerceAtLeast(1)
                val pageSize = minOf(safeLimit, USER_PLAYLIST_PAGE_SIZE)
                // emit 放在 fetchAllPages 之外，避免下游短路算子的取消信号被误捕获
                val result = fetchAllPages(
                    pageSize = pageSize,
                    maxPages = MAX_USER_PLAYLIST_PAGES,
                    logTag = TAG,
                    maxItems = safeLimit,
                    allowPartial = false,
                    keyOf = { it.id }
                ) { _, offset ->
                    val response = apiService.getUserPlaylists(
                        UserPlaylistRequest(uid = uid, limit = pageSize, offset = offset)
                    )
                    toNeteaseFetchedPage(
                        response = response,
                        code = { it.code },
                        items = { it.playlist },
                        hasMore = { it.more },
                        logTag = TAG
                    )
                }
                emit(result)
            }
        }

    override fun updatePlaylistOrder(playlistIds: List<Long>): Flow<Result<Unit>> = apiFlow(
        request = {
            apiService.updatePlaylistOrder(
                PlaylistOrderUpdateRequest(
                    ids = playlistIds.joinToString(separator = ",", prefix = "[", postfix = "]") { "$it" }
                )
            )
        },
        isSuccess = { it.isSuccess },
        code = { it.code },
        msg = { it.message },
        transform = { Unit }
    )

    override fun setPlaylistTop(playlistId: Long, top: Boolean): Flow<Result<Unit>> = apiFlow(
        request = {
            if (top) {
                apiService.topPlaylist(PlaylistTopRequest(id = playlistId))
            } else {
                apiService.cancelTopPlaylist(PlaylistTopRequest(id = playlistId))
            }
        },
        isSuccess = { it.isSuccess },
        code = { it.code },
        msg = { it.message },
        transform = { Unit }
    )
}
