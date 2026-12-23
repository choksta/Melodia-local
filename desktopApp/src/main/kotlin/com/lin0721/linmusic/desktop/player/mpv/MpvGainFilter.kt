package com.lin0721.linmusic.desktop.player.mpv

import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import java.util.Locale
import kotlin.math.abs

// 音量平衡与五段均衡器统一滤镜链：EQ 前级 -> 5 段 EQ -> 曲目增益 -> 防削波 alimiter
internal object MpvGainFilter {

    const val LABEL = "mlgain"
    const val COMMAND_VOLUME = "volume"
    private const val LIMITER_SPEC = "alimiter=limit=0.891:attack=5:release=100:level=disabled"
    private const val GAIN_EPSILON = 1e-4

    fun isEqActive(eqProfile: EqualizerProfile?, eqEnabled: Boolean): Boolean {
        if (!eqEnabled || eqProfile == null) return false
        return !EqualizerBands.isFlat(eqProfile.gains)
    }

    fun buildAfSpec(
        gainDb: Double?,
        eqProfile: EqualizerProfile? = null,
        eqEnabled: Boolean = false
    ): String {
        val nodes = mutableListOf<String>()
        if (isEqActive(eqProfile, eqEnabled) && eqProfile != null) {
            val normalizedProfile = eqProfile.normalized()
            val preampDb = EqualizerPreamp.preampDb(
                gains = normalizedProfile.gains,
                frequencies = normalizedProfile.frequencies,
                qs = normalizedProfile.qs
            ).toDouble()
            if (preampDb.isFinite() && abs(preampDb) >= GAIN_EPSILON) {
                nodes += "volume=${formatVolumeArg(preampDb)}"
            }
            normalizedProfile.gains.forEachIndexed { index, gain ->
                if (abs(gain) >= GAIN_EPSILON) {
                    nodes += buildBandFilter(
                        index = index,
                        freqHz = normalizedProfile.frequencies[index],
                        q = normalizedProfile.qs[index].toDouble(),
                        gainDb = gain.toDouble()
                    )
                }
            }
        }
        if (gainDb != null) {
            nodes += "volume=${formatVolumeArg(gainDb)}"
        }
        if (nodes.isEmpty()) return ""
        nodes += LIMITER_SPEC
        return "@$LABEL:lavfi=[${nodes.joinToString(",")}]"
    }

    fun formatVolumeArg(gainDb: Double): String {
        val safe = if (gainDb.isFinite()) gainDb else 0.0
        return String.format(Locale.ROOT, "%.3fdB", safe)
    }

    private fun buildBandFilter(index: Int, freqHz: Int, q: Double, gainDb: Double): String {
        val freq = freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
        val safeGain = if (gainDb.isFinite()) gainDb else 0.0
        val gainText = String.format(Locale.ROOT, "%.3f", safeGain)
        val qText = formatParam(q.coerceIn(EqualizerBands.MIN_Q.toDouble(), EqualizerBands.MAX_Q.toDouble()))
        return when (EqualizerBands.bandType(index)) {
            EqualizerBandType.LOW_SHELF -> "lowshelf=f=$freq:t=q:w=$qText:g=$gainText"
            EqualizerBandType.PEAKING -> "equalizer=f=$freq:t=q:w=$qText:g=$gainText"
            EqualizerBandType.HIGH_SHELF -> "highshelf=f=$freq:t=q:w=$qText:g=$gainText"
        }
    }

    private fun formatParam(value: Double): String {
        val safe = if (value.isFinite() && value > 0.0) value else 1.0
        val rounded = safe.toLong()
        return if (abs(safe - rounded) < 1e-6) {
            rounded.toString()
        } else {
            String.format(Locale.ROOT, "%.3f", safe).trimEnd('0').trimEnd('.')
        }
    }

    fun rampProgress(elapsedMs: Double, rampMs: Long): Double =
        if (rampMs <= 0L) 1.0 else (elapsedMs / rampMs).coerceIn(0.0, 1.0)

    fun interpolateGainDb(fromDb: Double, toDb: Double, progress: Double): Double {
        val safeFrom = if (fromDb.isFinite()) fromDb else 0.0
        val safeTo = if (toDb.isFinite()) toDb else 0.0
        val t = progress.coerceIn(0.0, 1.0)
        return safeFrom + (safeTo - safeFrom) * t
    }
}
