package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class EqualizerBandType {
    LOW_SHELF,
    PEAKING,
    HIGH_SHELF
}

// 五段均衡器频段、频率、Q 与增益约束常量
object EqualizerBands {
    const val BAND_COUNT = 5
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f
    const val GAIN_STEP_DB = 0.5f

    const val MIN_FREQ_HZ = 20
    const val MAX_FREQ_HZ = 20_000
    const val FREQ_NEIGHBOR_RATIO = 1.05

    const val MIN_Q = 0.3f
    const val MAX_Q = 5.0f
    const val DEFAULT_PEAKING_Q = 0.9f
    const val DEFAULT_SHELF_Q = 0.707f
    const val NYQUIST_RATIO = 0.45

    val FREQUENCIES_HZ: List<Int> = listOf(60, 230, 910, 4000, 14000)
    val DEFAULT_QS: List<Float> = listOf(
        DEFAULT_SHELF_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_SHELF_Q
    )
    val FLAT_GAINS: List<Float> = List(BAND_COUNT) { 0f }

    // 预留给上下邻居最小比例间隔后的各频段绝对边界
    private val MIN_BAND_FREQS: IntArray = IntArray(BAND_COUNT).apply {
        this[0] = MIN_FREQ_HZ
        for (i in 1 until BAND_COUNT) {
            this[i] = minNextFreq(this[i - 1])
        }
    }

    private val MAX_BAND_FREQS: IntArray = IntArray(BAND_COUNT).apply {
        this[BAND_COUNT - 1] = MAX_FREQ_HZ
        for (i in BAND_COUNT - 2 downTo 0) {
            this[i] = maxPrevFreq(this[i + 1])
        }
    }

    fun bandType(index: Int): EqualizerBandType = when (index) {
        0 -> EqualizerBandType.LOW_SHELF
        BAND_COUNT - 1 -> EqualizerBandType.HIGH_SHELF
        else -> EqualizerBandType.PEAKING
    }

    fun defaultQForBand(index: Int): Float = when (bandType(index)) {
        EqualizerBandType.LOW_SHELF, EqualizerBandType.HIGH_SHELF -> DEFAULT_SHELF_Q
        EqualizerBandType.PEAKING -> DEFAULT_PEAKING_Q
    }

    fun sanitizeGain(gainDb: Float): Float {
        if (!gainDb.isFinite()) return 0f
        val clamped = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        val stepped = (clamped / GAIN_STEP_DB).roundToInt() * GAIN_STEP_DB
        return if (abs(stepped) < 1e-4f) 0f else stepped
    }

    fun normalizeGains(gains: List<Float>): List<Float> =
        List(BAND_COUNT) { index -> sanitizeGain(gains.getOrElse(index) { 0f }) }

    fun sanitizeQ(q: Float, bandIndex: Int = 1): Float {
        if (!q.isFinite() || q <= 0f) return defaultQForBand(bandIndex)
        val clamped = q.coerceIn(MIN_Q, MAX_Q)
        // 保留三位小数以精确维持 0.707 默认架形 Q
        return (clamped * 1000f).roundToInt() / 1000f
    }

    fun normalizeQs(qs: List<Float>): List<Float> =
        List(BAND_COUNT) { index -> sanitizeQ(qs.getOrElse(index) { defaultQForBand(index) }, index) }

    fun normalizeFrequencies(frequencies: List<Int>): List<Int> {
        val result = IntArray(BAND_COUNT) { index ->
            val raw = frequencies.getOrElse(index) { FREQUENCIES_HZ[index] }
            val safe = if (raw > 0) raw else FREQUENCIES_HZ[index]
            safe.coerceIn(MIN_BAND_FREQS[index], MAX_BAND_FREQS[index])
        }
        for (i in 1 until BAND_COUNT) {
            result[i] = max(result[i], minNextFreq(result[i - 1])).coerceAtMost(MAX_BAND_FREQS[i])
        }
        return result.toList()
    }

    fun clampBandFrequency(
        bandIndex: Int,
        rawFreqHz: Int,
        currentFrequencies: List<Int> = FREQUENCIES_HZ
    ): Int {
        if (bandIndex !in 0 until BAND_COUNT) return rawFreqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        val normalized = normalizeFrequencies(currentFrequencies)
        val lower = if (bandIndex == 0) MIN_FREQ_HZ else minNextFreq(normalized[bandIndex - 1])
        val upper = if (bandIndex == BAND_COUNT - 1) {
            MAX_FREQ_HZ
        } else {
            maxPrevFreq(normalized[bandIndex + 1]).coerceAtLeast(lower)
        }
        return rawFreqHz.coerceIn(lower, upper)
    }

    fun isFlat(gains: List<Float>): Boolean =
        normalizeGains(gains).all { abs(it) < 1e-4f }

    // 采样率过低时将中心频率钳制在奈奎斯特频率以下，避免滤波器失稳
    fun clampedFrequencyHz(nominalHz: Double, sampleRate: Int): Double {
        if (sampleRate <= 0) return nominalHz
        return min(nominalHz, sampleRate * NYQUIST_RATIO)
    }

    private fun minNextFreq(prevHz: Int): Int =
        max(prevHz + 1, ceil(prevHz * FREQ_NEIGHBOR_RATIO - 1e-9).toInt())

    private fun maxPrevFreq(nextHz: Int): Int =
        min(nextHz - 1, floor(nextHz / FREQ_NEIGHBOR_RATIO + 1e-9).toInt())
}
