package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "PlatformRadioController"

// 酷狗/QQ 电台连续播放控制：基于 playContext 自动续歌，不修改播放模式也不备份原队列
// 电台名随 playContext 一起带上，设备互联对端没有 PlaySource 时仍能显示来源
class PlatformRadioController(
    private val scope: CoroutineScope,
    private val discoverRepository: PlatformDiscoverRepository?,
    private val settingsPreferences: SettingsPreferences,
    private val queue: PlaybackQueue,
    private val stateStore: PlaybackStateStore,
    private val platformEnablement: PlatformEnablement = PlatformEnablement(settingsPreferences)
) {

    companion object {
        const val CONTEXT_PREFIX = "platform_radio:"
        private const val PREFETCH_THRESHOLD_MS = 15_000L
        private const val MIN_UNPLAYED_ITEMS = 3
        private const val MAX_DUP_RETRIES = 2

        fun contextOf(station: UnifiedRadioStation): String =
            "$CONTEXT_PREFIX${station.platform.key}:${station.id}:${station.type}:${station.name}"

        fun parse(context: String?): UnifiedRadioStation? {
            if (context == null || !context.startsWith(CONTEXT_PREFIX)) return null
            val parts = context.removePrefix(CONTEXT_PREFIX).split(':', limit = 4)
            if (parts.size < 3) return null
            val platform = MusicPlatform.entries.firstOrNull { it.key == parts[0] } ?: return null
            if (platform != MusicPlatform.KUGOU && platform != MusicPlatform.QQ) return null
            val id = parts[1].trim()
            if (id.isEmpty()) return null
            val type = parts[2].toIntOrNull() ?: return null
            return UnifiedRadioStation(
                platform = platform,
                id = id,
                type = type,
                name = parts.getOrElse(3) { "" }
            )
        }

        fun isPlaying(context: String?, station: UnifiedRadioStation): Boolean {
            val current = parse(context) ?: return false
            return current.platform == station.platform && current.id == station.id && current.type == station.type
        }
    }

    private var fetchJob: Job? = null
    private var lastContext: String? = null
    private var kugouNextOffset: Int = -1
    private var lastTriggeredSongId: Long = -1L

    fun cancel() {
        fetchJob?.cancel()
        fetchJob = null
    }

    fun prefetchOnPlay() {
        val ctx = queue.playContext.value
        val station = parse(ctx) ?: return
        syncStationContext(ctx)
        if (queue.upcomingCount >= MIN_UNPLAYED_ITEMS) return
        if (fetchJob?.isActive == true) return
        fetchJob = scope.launch {
            fetchAndExtend(ctx!!, station)
        }
    }

    suspend fun onProgressTick(songId: Long, remainingMs: Long) {
        val ctx = queue.playContext.value
        val station = parse(ctx) ?: return
        syncStationContext(ctx)
        if (queue.upcomingCount > 0) return
        if (remainingMs > PREFETCH_THRESHOLD_MS) return
        if (lastTriggeredSongId == songId) return
        if (fetchJob?.isActive == true) return

        lastTriggeredSongId = songId
        fetchAndExtend(ctx!!, station)
    }

    private fun syncStationContext(ctx: String?) {
        if (lastContext != ctx) {
            lastContext = ctx
            kugouNextOffset = -1
            lastTriggeredSongId = -1L
        }
    }

    private suspend fun fetchAndExtend(expectedContext: String, station: UnifiedRadioStation) {
        val repo = discoverRepository ?: return
        if (!platformEnablement.isEnabled(station.platform)) return

        var attempts = 0
        while (attempts <= MAX_DUP_RETRIES) {
            attempts++
            if (queue.playContext.value != expectedContext) return
            val offset = if (station.platform == MusicPlatform.KUGOU) kugouNextOffset else -1
            val result = repo.getRadioTracks(station, offset = offset).first()
            if (queue.playContext.value != expectedContext) return

            val page = result.getOrElse { error ->
                AppLogger.w(TAG, "电台续歌失败 context=$expectedContext", error)
                return
            }
            if (station.platform == MusicPlatform.KUGOU && page.nextOffset >= 0) {
                kugouNextOffset = page.nextOffset
            }
            if (page.tracks.isEmpty()) return

            val candidates = page.tracks.map(QueueItem::fromUnified)
                .filter { it.effectiveTrackId.rawId.isNotBlank() }
                .distinctBy { it.effectiveTrackId.canonical }
            val picked = selectPersonalFmQueueItems(candidates = candidates, queued = queue.items.value)
            if (picked.isNotEmpty()) {
                if (queue.playContext.value != expectedContext) return
                if (queue.extend(picked)) {
                    stateStore.saveQueue(queue)
                }
                return
            }
        }
    }
}
