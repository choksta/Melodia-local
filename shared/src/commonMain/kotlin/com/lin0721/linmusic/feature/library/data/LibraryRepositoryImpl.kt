package com.lin0721.linmusic.feature.library.data

import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.contentfilter.ContentFilter
import com.lin0721.linmusic.core.network.apiFlow
import com.lin0721.linmusic.core.network.fetchAllPages
import com.lin0721.linmusic.core.network.toNeteaseFetchedPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

private const val TAG = "LibraryRepositoryImpl"
private const val MAX_ALBUM_SUBLIST_PAGES = 40

class LibraryRepositoryImpl(
    private val apiService: LibraryApi,
    private val contentFilter: ContentFilter,
    private val offline: OfflineFallback
) : LibraryRepository {

    override fun getUserRecord(uid: Long, type: Int): Flow<Result<List<UserRecordTrack>>> = apiFlow(
        request = { apiService.getUserRecord(UserRecordRequest(uid = uid, type = type)) },
        isSuccess = { it.isSuccess },
        code = { it.code },
        transform = { response ->
            val list = if (type == 1) {
                response.weekData ?: emptyList()
            } else {
                response.allData ?: emptyList()
            }
            val records = list.map { UserRecordTrack(track = it.song, playCount = it.playCount) }
            contentFilter.filterBlockedArtists(records) { it.track.ar.map { a -> a.id } }
        }
    )

    override fun getCollectedAlbums(limit: Int): Flow<Result<List<AlbumSubItem>>> =
        offline.cached("collected_albums") {
            flow {
                val safeLimit = limit.coerceAtLeast(1)
                val pageSize = minOf(safeLimit, ALBUM_SUBLIST_PAGE_SIZE)
                // emit 放在 fetchAllPages 之外，避免下游短路算子的取消信号被误捕获
                val result = fetchAllPages(
                    pageSize = pageSize,
                    maxPages = MAX_ALBUM_SUBLIST_PAGES,
                    logTag = TAG,
                    maxItems = safeLimit,
                    allowPartial = false,
                    keyOf = { it.id }
                ) { _, offset ->
                    val response = apiService.getAlbumSublist(
                        AlbumSublistRequest(limit = pageSize, offset = offset)
                    )
                    toNeteaseFetchedPage(
                        response = response,
                        code = { it.code },
                        items = { it.data },
                        hasMore = { it.hasMore },
                        logTag = TAG
                    )
                }
                emit(result)
            }
        }

    override fun getUserSubcount(): Flow<Result<UserSubcountResponse>> =
        offline.cached("user_subcount") {
            apiFlow(
                request = { apiService.getUserSubcount() },
                isSuccess = { it.isSuccess },
                code = { it.code },
                transform = { it }
            )
        }
}
