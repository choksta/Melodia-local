package com.lin0721.linmusic.core.widget

import android.content.Context
import androidx.glance.GlanceId
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.feature.recognition.data.RecognitionHistoryPreferences
import com.lin0721.linmusic.feature.recognition.domain.RecognitionHistoryEntry
import com.lin0721.linmusic.feature.recognition.service.PlaybackRecognitionState
import com.lin0721.linmusic.feature.recognition.ui.RecognitionUiState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private const val TAG = "RecognitionWidgetUpdater"
private const val RECOGNITION_COVER_PX = 320
internal const val RECENT_FOUND_WINDOW_MS = 30 * 60 * 1000L

// 冷启或超时后校准快照，避免残留过期识别态或失效封面路径
internal fun normalizeRecognitionSnapshot(
    snapshot: RecognitionWidgetSnapshot,
    nowMs: Long,
    isRunning: Boolean,
    fileExists: (String) -> Boolean
): RecognitionWidgetSnapshot {
    val validCover = snapshot.coverPath?.takeIf(fileExists)
    return when (snapshot.phase) {
        RecognitionWidgetPhase.LISTENING -> if (isRunning) {
            snapshot.copy(coverPath = validCover)
        } else {
            snapshot.copy(phase = RecognitionWidgetPhase.IDLE, coverPath = null, tone = FallbackWidgetTone)
        }
        RecognitionWidgetPhase.FOUND -> {
            val fresh = snapshot.hasSong &&
                snapshot.recognizedAtMs > 0L &&
                nowMs - snapshot.recognizedAtMs in 0L..RECENT_FOUND_WINDOW_MS
            if (fresh) {
                snapshot.copy(coverPath = validCover)
            } else {
                snapshot.copy(phase = RecognitionWidgetPhase.IDLE, coverPath = null, tone = FallbackWidgetTone)
            }
        }
        RecognitionWidgetPhase.IDLE -> snapshot.copy(coverPath = null, tone = FallbackWidgetTone)
    }
}

// 统一合并实时内录状态与识曲历史：优先采用 30 分钟窗口内最新历史，避免旧内录 Found 遮蔽新麦克风结果或删历史后复活
internal fun resolveRecognitionSnapshot(
    uiState: RecognitionUiState,
    latestHistory: RecognitionHistoryEntry?,
    unrecordedFoundAtMs: Long?,
    nowMs: Long,
    cachedCoverPath: (String) -> String?,
    cachedToneOf: (String) -> WidgetTone?
): RecognitionWidgetSnapshot {
    if (uiState is RecognitionUiState.Listening) {
        return RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.LISTENING,
            songId = latestHistory?.songId ?: 0L,
            title = latestHistory?.title.orEmpty(),
            artist = latestHistory?.artists.orEmpty(),
            recognizedAtMs = latestHistory?.recognizedAt ?: 0L
        )
    }
    val recentHistory = latestHistory?.takeIf { nowMs - it.recognizedAt in 0L..RECENT_FOUND_WINDOW_MS }
    val unrecordedFound = (uiState as? RecognitionUiState.Found)
        ?.takeIf {
            it.candidates.isNotEmpty() &&
                unrecordedFoundAtMs != null &&
                nowMs - unrecordedFoundAtMs in 0L..RECENT_FOUND_WINDOW_MS
        }

    // 历史记录更新或晚于未落盘的 Found 时，以历史记录为准
    if (recentHistory != null && (unrecordedFoundAtMs == null || recentHistory.recognizedAt >= unrecordedFoundAtMs)) {
        return RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = recentHistory.songId,
            title = recentHistory.title,
            artist = recentHistory.artists,
            coverUrl = recentHistory.coverUrl,
            coverPath = cachedCoverPath(recentHistory.coverUrl),
            recognizedAtMs = recentHistory.recognizedAt,
            tone = cachedToneOf(recentHistory.songId.toString()) ?: FallbackWidgetTone
        )
    }
    if (unrecordedFound != null && unrecordedFoundAtMs != null) {
        val top = unrecordedFound.candidates.first()
        return RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = top.songId,
            title = top.title,
            artist = top.artists,
            coverUrl = top.coverUrl,
            coverPath = cachedCoverPath(top.coverUrl),
            recognizedAtMs = unrecordedFoundAtMs,
            tone = cachedToneOf(top.songId.toString()) ?: FallbackWidgetTone
        )
    }
    return RecognitionWidgetSnapshot(
        phase = RecognitionWidgetPhase.IDLE,
        songId = latestHistory?.songId ?: 0L,
        title = latestHistory?.title.orEmpty(),
        artist = latestHistory?.artists.orEmpty(),
        recognizedAtMs = latestHistory?.recognizedAt ?: 0L
    )
}

// 监听听歌识曲状态与历史并同步到桌面小组件
class RecognitionWidgetUpdater(
    private val context: Context,
    private val playbackRecognitionState: PlaybackRecognitionState,
    private val historyPreferences: RecognitionHistoryPreferences,
    private val covers: WidgetCoverStore
) {
    private val file = File(context.filesDir, "widget_recognition.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val widgetChanges = MutableStateFlow(0)
    @Volatile private var runningJob: Job? = null
    @Volatile private var latestSnapshot: RecognitionWidgetSnapshot? = null

    fun start() {
        runningJob?.cancel()
        runningJob = scope.launch {
            // 仅在首次观察到某条 Found 实例时记录时间，并在其进入历史后不再作为兜底源，防止时间戳漂移或删历史后复活
            var trackedFound: RecognitionUiState.Found? = null
            var trackedFoundAtMs = 0L
            var trackedFoundSeenInHistory = false
            combine(
                playbackRecognitionState.state,
                historyPreferences.history,
                widgetChanges
            ) { uiState, history, _ ->
                uiState to history.firstOrNull()
            }
                .catch { AppLogger.e(TAG, "监听识曲小组件状态失败", it) }
                .collectLatest { (uiState, latestHistory) ->
                    val now = System.currentTimeMillis()
                    if (uiState is RecognitionUiState.Found) {
                        if (uiState !== trackedFound) {
                            trackedFound = uiState
                            trackedFoundAtMs = now
                            trackedFoundSeenInHistory = false
                        }
                        val topId = uiState.candidates.firstOrNull()?.songId
                        if (topId != null && latestHistory?.songId == topId) {
                            trackedFoundSeenInHistory = true
                        }
                    } else {
                        trackedFound = null
                        trackedFoundAtMs = 0L
                        trackedFoundSeenInHistory = false
                    }
                    if (!isWidgetPlaced(context, RecognitionWidgetReceiver::class.java)) {
                        latestSnapshot = null
                        return@collectLatest
                    }
                    val unrecordedFoundAtMs = if (uiState is RecognitionUiState.Found && !trackedFoundSeenInHistory) {
                        trackedFoundAtMs
                    } else {
                        null
                    }
                    val base = resolveRecognitionSnapshot(
                        uiState = uiState,
                        latestHistory = latestHistory,
                        unrecordedFoundAtMs = unrecordedFoundAtMs,
                        nowMs = now,
                        cachedCoverPath = { url -> covers.cachedPath(url, RECOGNITION_COVER_PX) },
                        cachedToneOf = ::cachedTone
                    )
                    publish(base)
                    val resolved = if (base.phase == RecognitionWidgetPhase.FOUND && base.coverUrl.isNotBlank()) {
                        enrichArtwork(base).also { enriched ->
                            if (enriched != base) publish(enriched)
                        }
                    } else {
                        base
                    }
                    // 识别成功态仅在窗口期内展示，到期自动切回待机卡片
                    if (resolved.phase == RecognitionWidgetPhase.FOUND && resolved.recognizedAtMs > 0L) {
                        val remainingMs = (resolved.recognizedAtMs + RECENT_FOUND_WINDOW_MS - System.currentTimeMillis())
                            .coerceAtLeast(0L)
                        delay(remainingMs)
                        publish(
                            resolved.copy(
                                phase = RecognitionWidgetPhase.IDLE,
                                coverPath = null,
                                tone = FallbackWidgetTone
                            )
                        )
                    }
                }
        }
    }

    fun onWidgetsChanged() {
        widgetChanges.update { it + 1 }
    }

    suspend fun seed(id: GlanceId): RecognitionWidgetSnapshot = try {
        mutex.withLock {
            val raw = latestSnapshot ?: load() ?: RecognitionWidgetSnapshot()
            val snapshot = normalizeRecognitionSnapshot(
                snapshot = raw,
                nowMs = System.currentTimeMillis(),
                isRunning = playbackRecognitionState.isRunning,
                fileExists = ::coverFileExists
            )
            writeSnapshot(context, id, snapshot)
            snapshot
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "补齐识曲小组件状态失败", e)
        RecognitionWidgetSnapshot()
    }

    suspend fun preview(): RecognitionWidgetSnapshot = RecognitionWidgetSnapshot(phase = RecognitionWidgetPhase.IDLE)

    suspend fun latestRecognizedSong(songId: Long): RecognitionWidgetSnapshot? {
        val current = latestSnapshot ?: load()
        if (current != null && current.songId == songId && current.hasSong) return current
        val entry = historyPreferences.history.firstOrNull()?.firstOrNull { it.songId == songId } ?: return null
        return RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = entry.songId,
            title = entry.title,
            artist = entry.artists,
            coverUrl = entry.coverUrl,
            recognizedAtMs = entry.recognizedAt
        )
    }

    private suspend fun enrichArtwork(snapshot: RecognitionWidgetSnapshot): RecognitionWidgetSnapshot {
        val coverPath = snapshot.coverPath ?: covers.load(snapshot.coverUrl, RECOGNITION_COVER_PX)
        val tone = loadTone(context, snapshot.songId.toString(), snapshot.coverUrl)
        return snapshot.copy(coverPath = coverPath, tone = tone)
    }

    private suspend fun publish(snapshot: RecognitionWidgetSnapshot) {
        mutex.withLock {
            latestSnapshot = snapshot
            save(snapshot)
            RecognitionWidget().publishSnapshot(context, RecognitionWidgetReceiver::class.java, snapshot)
        }
    }

    private fun coverFileExists(path: String): Boolean {
        val f = File(path)
        return f.isFile && f.length() > 0L
    }

    private suspend fun load(): RecognitionWidgetSnapshot? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        runCatching { widgetJson.decodeFromString<RecognitionWidgetSnapshot>(file.readText()) }
            .onFailure { AppLogger.w(TAG, "读取识曲小组件缓存失败", it) }
            .getOrNull()
    }

    private suspend fun save(snapshot: RecognitionWidgetSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(widgetJson.encodeToString(snapshot))
            if (!temp.renameTo(file)) {
                file.writeText(widgetJson.encodeToString(snapshot))
                temp.delete()
            }
        }.onFailure { AppLogger.w(TAG, "写入识曲小组件缓存失败", it) }
    }
}
