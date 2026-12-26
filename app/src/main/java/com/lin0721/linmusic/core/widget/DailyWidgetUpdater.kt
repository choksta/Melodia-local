package com.lin0721.linmusic.core.widget

import android.content.Context
import androidx.glance.GlanceId
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.feature.home.data.HomeRepository
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private const val TAG = "DailyWidgetUpdater"
private const val DAILY_COVER_PX = 160
private const val COLLAGE_COUNT = 4
private const val REQUEST_THROTTLE_MS = 10 * 60 * 1000L

// 网易云日推每天 6 点换新
internal const val DAILY_RESET_HOUR = 6

internal fun isDailySnapshotFresh(
    cached: DailySnapshot?,
    uid: Long,
    today: String,
    fileExists: (String) -> Boolean
): Boolean {
    if (cached == null || cached.uid != uid || cached.day != today || cached.songs.isEmpty()) return false
    if (!cached.toneExtracted) return false
    return cached.songs.take(COLLAGE_COUNT).all { song ->
        if (!song.hasCoverUrl) {
            true
        } else {
            val path = song.coverPath
            !path.isNullOrBlank() && fileExists(path)
        }
    }
}

// 日推小组件的数据拉取与分发，组件本身只读状态
class DailyWidgetUpdater(
    private val context: Context,
    private val homeRepository: HomeRepository,
    private val userPreferences: UserPreferences,
    private val covers: WidgetCoverStore
) {
    private val file = File(context.filesDir, "widget_daily.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var refreshJob: Job? = null
    @Volatile private var lastRequest: Pair<Long, Long>? = null

    suspend fun seed(id: GlanceId): DailySnapshot {
        return try {
            val uid = userPreferences.activeUid.first()
            mutex.withLock {
                val raw = load()?.takeIf { it.uid == uid } ?: DailySnapshot()
                val snapshot = raw.copy(
                    songs = raw.songs.map { song ->
                        song.copy(coverPath = song.coverPath?.takeIf(::coverFileExists))
                    }
                )
                writeSnapshot(context, id, snapshot)
                snapshot
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "补齐日推小组件状态失败", e)
            DailySnapshot()
        }
    }

    suspend fun preview(): DailySnapshot = load()?.takeIf { it.songs.isNotEmpty() } ?: run {
        val system = AppI18n.current.system
        DailySnapshot(
            day = recommendDay(),
            songs = List(DAILY_WIDGET_SONGS) {
                DailySongItem(id = it.toLong(), title = system.widgetPreviewSongTitle, artist = system.widgetPreviewSongArtist)
            }
        )
    }

    suspend fun refreshIfStale() {
        if (!isWidgetPlaced(context, DailyWidgetReceiver::class.java)) return
        try {
            val uid = userPreferences.activeUid.first() ?: return
            val cached = load()
            if (isDailySnapshotFresh(cached, uid, recommendDay(), ::coverFileExists)) return
            // 切换了账号时取消旧账号在途任务并清空旧展示
            val switchedAccount = cached != null && cached.uid != uid
            if (switchedAccount) {
                refreshJob?.cancel()
                refreshJob = null
                lastRequest = null
                DailyWidget().publishSnapshot(context, DailyWidgetReceiver::class.java, DailySnapshot())
            }
            if (refreshJob?.isActive == true) return
            val now = System.currentTimeMillis()
            // 拉取失败时组件重绘会再次进到这里
            val last = lastRequest
            if (last != null && last.first == uid && now - last.second < REQUEST_THROTTLE_MS) return
            lastRequest = uid to now
            // 桌面添加组件时应用常在后台，WorkManager 易被系统延迟，优先进程内立即拉取，失败再交由 Worker 联网重试
            refreshJob = scope.launch {
                if (!refresh() && userPreferences.activeUid.first() != null) {
                    DailyWidgetRefreshWorker.refreshNow(context)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "检查日推小组件状态失败", e)
        }
    }

    suspend fun refresh(): Boolean = mutex.withLock {
        try {
            val uid = userPreferences.activeUid.first() ?: return@withLock true
            val result = homeRepository.getDailyRecommendSongs().firstOrNull()
            val songs = result?.getOrNull()?.take(DAILY_WIDGET_SONGS)
            if (songs.isNullOrEmpty()) {
                AppLogger.w(TAG, "日推小组件拉取为空或失败: ${result?.exceptionOrNull()?.message}")
                return@withLock false
            }
            // 日推卡片只渲染前四首拼图，避免多下载无用封面拖慢整体并发
            val loadedItems = coroutineScope {
                songs.mapIndexed { index, song ->
                    async {
                        val coverPath = if (index < COLLAGE_COUNT) {
                            covers.loadDaily(song.al.picUrl, DAILY_COVER_PX)
                        } else {
                            null
                        }
                        DailySongItem(
                            id = song.id,
                            title = song.name,
                            artist = song.ar.joinToString("/") { it.name },
                            coverPath = coverPath,
                            hasCoverUrl = song.al.picUrl.isNotBlank()
                        )
                    }
                }.awaitAll()
            }
            // 前四首拼图封面缺失时补重试一次
            val items = loadedItems.mapIndexed { index, item ->
                val url = songs.getOrNull(index)?.al?.picUrl
                if (index < COLLAGE_COUNT && item.coverPath == null && !url.isNullOrBlank()) {
                    item.copy(coverPath = covers.loadDaily(url, DAILY_COVER_PX))
                } else {
                    item
                }
            }
            // 拉取期间切了账号
            if (userPreferences.activeUid.first() != uid) return@withLock false
            val snapshot = DailySnapshot(
                uid = uid,
                day = recommendDay(),
                songs = items,
                tone = FallbackWidgetTone,
                toneExtracted = true
            )
            save(snapshot)
            withContext(Dispatchers.IO) { covers.pruneDaily(items.mapNotNull { it.coverPath }.toSet()) }
            DailyWidget().publishSnapshot(context, DailyWidgetReceiver::class.java, snapshot)
            // 仍有缺失封面时返回 false，交由 WorkManager 联网后补齐
            songs.take(COLLAGE_COUNT).indices.all { index ->
                songs[index].al.picUrl.isBlank() || !items[index].coverPath.isNullOrBlank()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "刷新日推小组件失败", e)
            false
        }
    }

    suspend fun clear() {
        // 先取消在途拉取，避免被持有同一把锁的 refresh() 阻塞
        refreshJob?.cancel()
        refreshJob = null
        mutex.withLock {
            lastRequest = null
            withContext(Dispatchers.IO) {
                file.delete()
                covers.pruneDaily(emptySet())
            }
            DailyWidget().publishSnapshot(context, DailyWidgetReceiver::class.java, DailySnapshot())
        }
    }

    private fun coverFileExists(path: String): Boolean {
        val f = File(path)
        return f.isFile && f.length() > 0L
    }

    private suspend fun load(): DailySnapshot? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        runCatching { widgetJson.decodeFromString<DailySnapshot>(file.readText()) }
            .onFailure { AppLogger.w(TAG, "读取日推小组件缓存失败", it) }
            .getOrNull()
    }

    private suspend fun save(snapshot: DailySnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(widgetJson.encodeToString(snapshot))
            if (!temp.renameTo(file)) {
                file.writeText(widgetJson.encodeToString(snapshot))
                temp.delete()
            }
        }.onFailure { AppLogger.w(TAG, "写入日推小组件缓存失败", it) }
    }

    private fun recommendDay(): String =
        LocalDateTime.now().minusHours(DAILY_RESET_HOUR.toLong()).toLocalDate().toString()
}
