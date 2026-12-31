package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.source.MusicPlatform
import kotlin.math.abs

// 酷狗私人 FM「只听高潮」播放片段（毫秒，半开区间）
data class ClimaxSegment(
    val startMs: Long,
    val endMs: Long
) {
    val lengthMs: Long get() = endMs - startMs

    fun contains(positionMs: Long): Boolean = positionMs in startMs until endMs

    fun remainingFrom(positionMs: Long): Long = (endMs - positionMs).coerceAtLeast(0L)

    fun playedFrom(positionMs: Long): Long = (positionMs - startMs).coerceAtLeast(0L)
}

object ClimaxSegmentPolicy {
    const val MIN_LENGTH_MS = 5_000L
    const val DURATION_MISMATCH_TOLERANCE_MS = 2_000L

    fun resolve(
        item: QueueItem?,
        playContext: String?,
        fmMode: PersonalFmMode
    ): ClimaxSegment? {
        if (item == null) return null
        if (playContext != PlaybackController.CONTEXT_PERSONAL_FM) return null
        if (fmMode != PersonalFmMode.KUGOU_CLIMAX) return null
        if (item.effectivePlatform != MusicPlatform.KUGOU) return null
        val meta = item.kugouMeta ?: return null
        val start = meta.climaxStartMs ?: return null
        val end = meta.climaxEndMs ?: return null
        if (start < 0L || end <= start) return null
        if (end - start < MIN_LENGTH_MS) return null
        if (item.durationMs > 0L && end > item.durationMs) return null
        return ClimaxSegment(startMs = start, endMs = end)
    }

    fun startPositionFor(item: QueueItem?, playContext: String?, fmMode: PersonalFmMode): Long =
        resolve(item, playContext, fmMode)?.startMs ?: 0L

    // 实际时长与声明时长相差超过 2 秒时片段作废
    fun isDurationMatched(expectedDurationMs: Long, actualDurationMs: Long): Boolean {
        if (expectedDurationMs <= 0L || actualDurationMs <= 0L) return true
        return abs(actualDurationMs - expectedDurationMs) <= DURATION_MISMATCH_TOLERANCE_MS
    }

    fun fmProgressFor(
        segment: ClimaxSegment?,
        positionMs: Long,
        durationMs: Long
    ): Pair<Long, Long> {
        if (segment == null) return (durationMs - positionMs) to positionMs
        return segment.remainingFrom(positionMs) to segment.playedFrom(positionMs)
    }
}

// 片段跟着播放器里已装载的歌走，下一首取地址期间不影响上一首
class ClimaxSegmentTracker {
    data class State(
        val trackKey: String? = null,
        val segment: ClimaxSegment? = null,
        val expectedDurationMs: Long = 0L,
        val canceledTrackKey: String? = null
    )

    private var state = State()

    // 开始切歌时清掉当前片段，保留取消记录供同一首重新装载时判断
    fun onLoading() {
        state = State(canceledTrackKey = state.canceledTrackKey)
    }

    fun onLoaded(
        item: QueueItem,
        playContext: String?,
        mode: PersonalFmMode,
        startMs: Long,
        allowed: Boolean = true
    ): ClimaxSegment? {
        val trackKey = item.effectiveTrackId.canonical
        val resolved = ClimaxSegmentPolicy.resolve(item, playContext, mode)
        // 取消过的同一首换音质、断线重连时仍放整首，换歌或从片段开头重播才恢复
        val canceled = trackKey == state.canceledTrackKey && startMs != resolved?.startMs
        state = State(canceledTrackKey = trackKey.takeIf { canceled })
        if (!allowed || canceled || resolved == null || !resolved.contains(startMs)) return null
        state = State(trackKey, resolved, item.durationMs)
        return resolved
    }

    // 改放整首，返回之前是否有片段
    fun cancel(): Boolean {
        if (state.segment == null) return false
        state = State(canceledTrackKey = state.trackKey)
        return true
    }

    fun segmentFor(trackKey: String?): ClimaxSegment? =
        state.segment.takeIf { trackKey != null && trackKey == state.trackKey }

    // 实际时长对不上时取消片段并返回 false
    fun checkDuration(trackKey: String?, actualDurationMs: Long): Boolean {
        if (segmentFor(trackKey) == null) return true
        if (ClimaxSegmentPolicy.isDurationMatched(state.expectedDurationMs, actualDurationMs)) return true
        cancel()
        return false
    }

    fun snapshot(): State = state

    fun restore(snapshot: State) {
        state = snapshot
    }
}
