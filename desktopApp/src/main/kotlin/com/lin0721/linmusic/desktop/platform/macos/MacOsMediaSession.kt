package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.desktop.platform.MediaSessionService
import com.lin0721.linmusic.desktop.ui.components.sizedCoverUrl
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val COVER_SIZE_PX = 300
private const val TIMELINE_SYNC_INTERVAL_MS = 5_000L
private const val SEEK_DETECT_THRESHOLD_MS = 1_500L

internal data class MacOsSyncDecision(
    val shouldSync: Boolean,
    val nextPositionMs: Long,
    val nextSentAtMs: Long
)

internal fun evaluateMacOsTimelineSync(
    metadataChanged: Boolean,
    playing: Boolean,
    positionMs: Long,
    nowMs: Long,
    lastPositionMs: Long,
    lastSentAtMs: Long
): MacOsSyncDecision {
    if (metadataChanged) {
        return MacOsSyncDecision(shouldSync = true, nextPositionMs = positionMs, nextSentAtMs = nowMs)
    }
    val jumped = if (!playing) {
        positionMs != lastPositionMs
    } else {
        val expected = lastPositionMs + (nowMs - lastSentAtMs).coerceAtLeast(0L)
        abs(positionMs - expected) > SEEK_DETECT_THRESHOLD_MS
    }
    val periodicDue = playing && nowMs - lastSentAtMs >= TIMELINE_SYNC_INTERVAL_MS
    return if (jumped || periodicDue) {
        MacOsSyncDecision(shouldSync = true, nextPositionMs = positionMs, nextSentAtMs = nowMs)
    } else {
        MacOsSyncDecision(shouldSync = false, nextPositionMs = lastPositionMs, nextSentAtMs = lastSentAtMs)
    }
}

private data class MacOsPlaybackSnapshot(
    val active: Boolean,
    val track: NowPlaying?,
    val playing: Boolean,
    val duration: Long,
    val position: Long,
    val seekNonce: Long
)

// 只在存在曲目且设置开启时接管系统播放卡片与媒体键
internal class MacOsMediaSession : MediaSessionService {
    private val ready = MutableStateFlow(false)
    override val available = ready.asStateFlow()
    override val requiresStandaloneMediaKeyToggle: Boolean = true
    private val enabled = MutableStateFlow(true)
    @Volatile
    private var library: MacOsBridgeLibrary? = null
    private val commands = MutableSharedFlow<Pair<Int, Long>>(extraBufferCapacity = 16)
    private val seekNonce = MutableStateFlow(0L)
    // 强引用 JNA 回调对象，防止被 GC 后原生侧回调触发崩溃
    private val callback = MacOsBridgeLibrary.CommandHandler { command, value ->
        commands.tryEmit(command to value)
    }

    @Synchronized
    override fun start(): Boolean {
        if (library != null) return true
        val loaded = MacOsBridge.library ?: return false
        library = loaded
        ready.value = true
        return true
    }

    override fun setEnabled(value: Boolean) {
        enabled.value = value
    }

    override suspend fun bind(controller: PlaybackController, playerViewModel: PlayerViewModel): Unit = coroutineScope {
        val media = library ?: return@coroutineScope
        launch {
            commands.collect { (command, value) ->
                if (!enabled.value || !ready.value) return@collect
                when (command) {
                    MacOsMediaCommand.PLAY -> controller.resume()
                    MacOsMediaCommand.PAUSE -> controller.pause()
                    MacOsMediaCommand.TOGGLE -> controller.togglePlayPause()
                    MacOsMediaCommand.NEXT -> controller.playNext()
                    MacOsMediaCommand.PREVIOUS -> controller.skipToPrevious()
                    MacOsMediaCommand.SEEK -> {
                        controller.seekTo(value)
                        seekNonce.value += 1
                    }
                }
            }
        }
        launch {
            var wasActive = false
            var lastTrack: NowPlaying? = null
            var lastPlaying = false
            var lastDuration = -1L
            var lastSeekNonce = 0L
            var lastPosition = -1L
            var lastSentAt = 0L
            combine(
                combine(
                    enabled,
                    controller.nowPlaying,
                    controller.playWhenReady,
                    controller.duration,
                    controller.currentPosition
                ) { active, track, playing, duration, position ->
                    MacOsPlaybackSnapshot(active, track, playing, duration, position, 0L)
                },
                seekNonce
            ) { snapshot, nonce -> snapshot.copy(seekNonce = nonce) }
                .collect { state ->
                    if (!ready.value) return@collect
                    val track = state.track
                    if (!state.active || track == null) {
                        if (wasActive) {
                            wasActive = false
                            lastTrack = null
                            lastPosition = -1L
                            lastSentAt = 0L
                            media.media_clear()
                        }
                        return@collect
                    }
                    val now = System.nanoTime() / 1_000_000L
                    val metadataChanged = !wasActive ||
                        track != lastTrack ||
                        state.playing != lastPlaying ||
                        state.duration != lastDuration ||
                        state.seekNonce != lastSeekNonce
                    val decision = evaluateMacOsTimelineSync(
                        metadataChanged = metadataChanged,
                        playing = state.playing,
                        positionMs = state.position,
                        nowMs = now,
                        lastPositionMs = lastPosition,
                        lastSentAtMs = lastSentAt
                    )
                    if (!decision.shouldSync) return@collect
                    wasActive = true
                    lastTrack = track
                    lastPlaying = state.playing
                    lastDuration = state.duration
                    lastSeekNonce = state.seekNonce
                    lastPosition = decision.nextPositionMs
                    lastSentAt = decision.nextSentAtMs
                    val artwork = sizedCoverUrl(track.artworkUri, COVER_SIZE_PX).orEmpty()
                    media.media_update(
                        callback,
                        track.title,
                        track.artist,
                        artwork,
                        state.position,
                        state.duration,
                        if (state.playing) 1 else 0
                    )
                }
        }
    }

    @Synchronized
    override fun shutdown() {
        ready.value = false
        library?.media_clear()
        library = null
    }
}
