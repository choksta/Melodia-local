package com.lin0721.linmusic.feature.playlist.data

import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.apiFlow
import com.lin0721.linmusic.core.network.crypto.NeteaseCrypto
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.parseAlbumShowreels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer

private const val TAG = "AlbumWorkRepository"
private const val MAX_MEMORY_CACHE_SIZE = 32
private val ALBUM_WORK_LIST_SERIALIZER = ListSerializer(AlbumWork.serializer())

// 古典专辑作品集分组仓储：内存 LRU 32 张（含空分组）、并发请求合并、OfflineFallback 落盘原始结果
class AlbumWorkRepository(
    private val playlistApi: PlaylistApi,
    private val offline: OfflineFallback,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val lock = Any()
    private val memoryCache = object : LinkedHashMap<Long, List<AlbumWork>>(MAX_MEMORY_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<AlbumWork>>): Boolean =
            size > MAX_MEMORY_CACHE_SIZE
    }
    private val inFlight = HashMap<Long, Deferred<Result<List<AlbumWork>>>>()

    fun peekWorksOfSong(songId: Long): List<AlbumWork>? = synchronized(lock) {
        memoryCache.values.firstOrNull { works -> works.any { work -> work.movements.any { it.songId == songId } } }
    }

    suspend fun getAlbumWorks(albumId: Long): List<AlbumWork> {
        if (albumId <= 0L) return emptyList()
        val deferred = synchronized(lock) {
            memoryCache[albumId]?.let { return it }
            inFlight[albumId] ?: scope.async {
                fetchAndCache(albumId)
            }.also { created ->
                inFlight[albumId] = created
                created.invokeOnCompletion {
                    synchronized(lock) {
                        if (inFlight[albumId] === created) {
                            inFlight.remove(albumId)
                        }
                    }
                }
            }
        }
        return deferred.await().getOrElse { emptyList() }
    }

    private suspend fun fetchAndCache(albumId: Long): Result<List<AlbumWork>> {
        return try {
            val result = offline.cached(
                key = "album_works_$albumId",
                serializer = ALBUM_WORK_LIST_SERIALIZER
            ) {
                apiFlow(
                    request = {
                        playlistApi.getAlbumDetailV3(
                            AlbumDetailV3Request(
                                id = albumId,
                                cacheKey = NeteaseCrypto.albumCacheKey(albumId)
                            )
                        )
                    },
                    isSuccess = { it.isSuccess },
                    code = { it.code },
                    transform = { response -> parseAlbumShowreels(response.showreels) }
                )
            }.first()

            result.onSuccess { works ->
                synchronized(lock) {
                    memoryCache[albumId] = works
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                AppLogger.w(TAG, "获取专辑作品分组失败 albumId=$albumId", error)
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "获取专辑作品分组异常 albumId=$albumId", e)
            Result.failure(e)
        }
    }
}
