package com.lin0721.linmusic.core.songavailability

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.model.SongPrivilege
import com.lin0721.linmusic.core.player.data.PlaybackApi
import com.lin0721.linmusic.core.player.data.SongDetailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "SongAvailabilityCache"

// 音质补查 300ms 后发出，留出其响应时间以复用顺带写入的版权结果
private const val DEFAULT_BATCH_DELAY_MS = 1_000L

// 对齐服务端 song/detail 单次上限
private const val MAX_BATCH_SIZE = 1000

// 网易云歌曲版权可用性纯内存缓存：songId -> 是否无版权（st < 0）
class SongAvailabilityCache(
    private val fetcher: suspend (List<Long>) -> Map<Long, Int>,
    scope: CoroutineScope,
    private val batchDelayMs: Long = DEFAULT_BATCH_DELAY_MS,
    private val online: StateFlow<Boolean> = MutableStateFlow(true),
    accountChanges: Flow<Any?> = emptyFlow()
) {
    private val _unavailable = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    val unavailable: StateFlow<Map<Long, Boolean>> = _unavailable.asStateFlow()

    // 恢复联网或切换账号后递增，列表行据此重新登记
    private val _generation = MutableStateFlow(0)
    val generation: StateFlow<Int> = _generation.asStateFlow()

    // 仅切换账号时递增，请求前取值、写入时核对
    @Volatile
    var accountEpoch = 0
        private set

    private val stateMutex = Mutex()
    private val queried = HashSet<Long>()
    private val requests = Channel<Long>(Channel.UNLIMITED)

    init {
        scope.launch { consume() }
        scope.launch {
            online.drop(1).filter { it }.collect { _generation.update { it + 1 } }
        }
        scope.launch {
            accountChanges.distinctUntilChanged().drop(1).collect {
                stateMutex.withLock {
                    accountEpoch++
                    queried.clear()
                    _unavailable.value = emptyMap()
                }
                _generation.update { it + 1 }
            }
        }
    }

    fun request(songId: Long) {
        if (songId <= 0L || !online.value || isKnown(songId)) return
        requests.trySend(songId)
    }

    suspend fun seed(statuses: Map<Long, Int>, epoch: Int) {
        val valid = statuses.filterKeys { it > 0L }.mapValues { (_, st) -> st < 0 }
        if (valid.isEmpty()) return
        stateMutex.withLock {
            if (epoch == accountEpoch) _unavailable.update { it + valid }
        }
    }

    private fun isKnown(songId: Long): Boolean = _unavailable.value.containsKey(songId)

    private suspend fun consume() {
        while (true) {
            val first = requests.receive()
            if (!canQuery(first)) continue
            delay(batchDelayMs)
            val batch = LinkedHashSet<Long>()
            if (canQuery(first)) batch += first
            while (true) {
                val next = requests.tryReceive().getOrNull() ?: break
                if (canQuery(next)) batch += next
            }
            if (batch.isEmpty()) continue
            for (chunk in batch.chunked(MAX_BATCH_SIZE)) {
                if (!online.value) break
                val claimed = claimForFetch(chunk)
                if (claimed.isEmpty()) continue
                fetchAndStore(claimed)
            }
        }
    }

    private suspend fun canQuery(songId: Long): Boolean =
        !isKnown(songId) && stateMutex.withLock { songId !in queried }

    private suspend fun claimForFetch(ids: List<Long>): List<Long> =
        stateMutex.withLock { ids.filter { !isKnown(it) && queried.add(it) } }

    private suspend fun fetchAndStore(chunk: List<Long>) {
        val epoch = accountEpoch
        try {
            seed(fetcher(chunk), epoch)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { release(chunk) }
            throw e
        } catch (e: Exception) {
            release(chunk)
            AppLogger.w(TAG, "补查歌曲版权状态失败：${chunk.size} 首", e)
        }
    }

    private suspend fun release(ids: List<Long>) {
        stateMutex.withLock { queried -= ids.toSet() }
    }
}

// song/detail 的歌曲权限：顶层 privileges 排在内嵌 privilege 之后，按 id 归并时优先
suspend fun fetchSongPrivileges(api: PlaybackApi, songIds: List<Long>): List<SongPrivilege> {
    val c = songIds.joinToString(prefix = "[", postfix = "]") { """{"id":$it}""" }
    val response = api.getSongDetail(SongDetailRequest(c = c))
    if (!response.isSuccess) error("song/detail code=${response.code}")
    return response.songs.mapNotNull { it.privilege?.copy(id = it.id) } + response.privileges
}

fun List<SongPrivilege>.statusById(): Map<Long, Int> = associate { it.id to it.st }
