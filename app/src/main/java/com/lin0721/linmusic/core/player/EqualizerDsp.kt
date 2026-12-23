package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.player.equalizer.BiquadDesign
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.pow

internal class EqualizerSnapshot(
    val version: Long,
    val enabled: Boolean,
    val gains: FloatArray,
    val frequencies: IntArray,
    val qs: FloatArray,
    val preampDb: Float,
    val snap: Boolean
)

// 全局参数快照：应用线程写入不可变快照，音频线程无锁读取
class EqualizerSharedState {
    private val versionGen = AtomicLong(0L)

    @Volatile
    internal var snapshot = EqualizerSnapshot(
        version = 0L,
        enabled = false,
        gains = FloatArray(EqualizerBands.BAND_COUNT),
        frequencies = EqualizerBands.FREQUENCIES_HZ.toIntArray(),
        qs = EqualizerBands.DEFAULT_QS.toFloatArray(),
        preampDb = 0f,
        snap = true
    )
        private set

    // 前级在应用线程按整体频响算好，音频线程只做插值
    fun update(
        enabled: Boolean,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        snap: Boolean = false
    ) {
        val normalizedGains = EqualizerBands.normalizeGains(gains)
        val normalizedFreqs = EqualizerBands.normalizeFrequencies(frequencies)
        val normalizedQs = EqualizerBands.normalizeQs(qs)
        snapshot = EqualizerSnapshot(
            version = versionGen.incrementAndGet(),
            enabled = enabled,
            gains = normalizedGains.toFloatArray(),
            frequencies = normalizedFreqs.toIntArray(),
            qs = normalizedQs.toFloatArray(),
            preampDb = if (enabled) {
                EqualizerPreamp.preampDb(normalizedGains, normalizedFreqs, normalizedQs)
            } else {
                0f
            },
            snap = snap
        )
    }
}

// 五段参量均衡器 DSP：每台 ExoPlayer 各自持有一份滤波状态，参数来自全局快照
internal class EqualizerDsp(
    private val sharedState: EqualizerSharedState = EqualizerSharedState(),
    private val rampMs: Long = RAMP_MS
) {
    companion object {
        const val RAMP_MS = 50L
        const val COEFF_UPDATE_INTERVAL = 64
    }

    private var sampleRate = 0
    private var channels = 0
    private var appliedVersion = -1L

    private var targetEnabled = false
    private val currentGains = FloatArray(EqualizerBands.BAND_COUNT)
    private val rampStartGains = FloatArray(EqualizerBands.BAND_COUNT)
    private val rampTargetGains = FloatArray(EqualizerBands.BAND_COUNT)
    private val currentFreqs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.FREQUENCIES_HZ[it].toFloat() }
    private val rampStartFreqs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.FREQUENCIES_HZ[it].toFloat() }
    private val rampTargetFreqs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.FREQUENCIES_HZ[it].toFloat() }
    private val currentQs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.DEFAULT_QS[it] }
    private val rampStartQs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.DEFAULT_QS[it] }
    private val rampTargetQs = FloatArray(EqualizerBands.BAND_COUNT) { EqualizerBands.DEFAULT_QS[it] }
    private var currentPreampDb = 0f
    private var rampStartPreampDb = 0f
    private var rampTargetPreampDb = 0f
    private var rampIndex = 0
    private var rampFrames = 0
    private var framesUntilCoeffUpdate = 0

    private var preamp = 1.0
    private val bandActive = BooleanArray(EqualizerBands.BAND_COUNT)
    private val b0 = DoubleArray(EqualizerBands.BAND_COUNT) { 1.0 }
    private val b1 = DoubleArray(EqualizerBands.BAND_COUNT)
    private val b2 = DoubleArray(EqualizerBands.BAND_COUNT)
    private val a1 = DoubleArray(EqualizerBands.BAND_COUNT)
    private val a2 = DoubleArray(EqualizerBands.BAND_COUNT)

    private var z1 = DoubleArray(0)
    private var z2 = DoubleArray(0)

    fun setParameters(
        enabled: Boolean,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        snap: Boolean = false
    ) {
        sharedState.update(enabled, gains, frequencies, qs, snap)
    }

    fun configure(sampleRate: Int, channels: Int) {
        if (sampleRate <= 0 || channels <= 0) return
        val formatChanged = this.sampleRate != sampleRate || this.channels != channels
        this.sampleRate = sampleRate
        this.channels = channels
        if (formatChanged) {
            val needed = EqualizerBands.BAND_COUNT * channels
            if (z1.size < needed) {
                z1 = DoubleArray(needed)
                z2 = DoubleArray(needed)
            } else {
                z1.fill(0.0)
                z2.fill(0.0)
            }
        }
        syncCommands()
        if (formatChanged) {
            recalculateCoeffs()
        }
    }

    private fun clearBandState(band: Int) {
        val start = band * channels
        val end = (start + channels).coerceAtMost(z1.size)
        for (idx in start until end) {
            z1[idx] = 0.0
            z2[idx] = 0.0
        }
    }

    fun flush() {
        z1.fill(0.0)
        z2.fill(0.0)
        syncCommands()
    }

    fun isPassThrough(): Boolean {
        syncCommands()
        if (rampFrames > 0) return false
        for (i in 0 until EqualizerBands.BAND_COUNT) {
            if (abs(currentGains[i]) >= 1e-4f) return false
        }
        return !targetEnabled || abs(preamp - 1.0) < 1e-6
    }

    // input 与 output 可为同一数组；音频线程内零分配、无锁
    fun process(input: FloatArray, frames: Int, output: FloatArray) {
        if (frames <= 0 || channels <= 0) return
        syncCommands()
        var pos = 0
        for (frame in 0 until frames) {
            if (rampFrames > 0) {
                stepRamp()
            }
            for (c in 0 until channels) {
                var x = input[pos + c].toDouble() * preamp
                for (b in 0 until EqualizerBands.BAND_COUNT) {
                    if (bandActive[b]) {
                        val idx = b * channels + c
                        val y = b0[b] * x + z1[idx]
                        z1[idx] = b1[b] * x - a1[b] * y + z2[idx]
                        z2[idx] = b2[b] * x - a2[b] * y
                        x = y
                    }
                }
                output[pos + c] = x.toFloat()
            }
            pos += channels
        }
    }

    private fun stepRamp() {
        rampIndex++
        if (rampIndex >= rampFrames) {
            for (i in 0 until EqualizerBands.BAND_COUNT) {
                currentGains[i] = rampTargetGains[i]
                rampStartGains[i] = rampTargetGains[i]
                currentFreqs[i] = rampTargetFreqs[i]
                rampStartFreqs[i] = rampTargetFreqs[i]
                currentQs[i] = rampTargetQs[i]
                rampStartQs[i] = rampTargetQs[i]
            }
            currentPreampDb = rampTargetPreampDb
            rampStartPreampDb = rampTargetPreampDb
            rampIndex = 0
            rampFrames = 0
            framesUntilCoeffUpdate = 0
            recalculateCoeffs()
            return
        }
        if (framesUntilCoeffUpdate <= 0) {
            val t = rampIndex.toFloat() / rampFrames
            for (i in 0 until EqualizerBands.BAND_COUNT) {
                currentGains[i] = rampStartGains[i] + (rampTargetGains[i] - rampStartGains[i]) * t
                currentFreqs[i] = rampStartFreqs[i] + (rampTargetFreqs[i] - rampStartFreqs[i]) * t
                currentQs[i] = rampStartQs[i] + (rampTargetQs[i] - rampStartQs[i]) * t
            }
            currentPreampDb = rampStartPreampDb + (rampTargetPreampDb - rampStartPreampDb) * t
            recalculateCoeffs()
            framesUntilCoeffUpdate = COEFF_UPDATE_INTERVAL
        }
        framesUntilCoeffUpdate--
    }

    private fun syncCommands() {
        val snapShot = sharedState.snapshot
        if (appliedVersion == snapShot.version) return
        appliedVersion = snapShot.version
        targetEnabled = snapShot.enabled

        var changed = false
        for (i in 0 until EqualizerBands.BAND_COUNT) {
            val targetGain = if (snapShot.enabled) snapShot.gains[i] else 0f
            val targetFreq = snapShot.frequencies[i].toFloat()
            val targetQ = snapShot.qs[i]
            if (targetGain != rampTargetGains[i] || targetGain != currentGains[i] ||
                targetFreq != rampTargetFreqs[i] || targetFreq != currentFreqs[i] ||
                targetQ != rampTargetQs[i] || targetQ != currentQs[i]
            ) {
                changed = true
            }
            rampTargetGains[i] = targetGain
            rampTargetFreqs[i] = targetFreq
            rampTargetQs[i] = targetQ
        }
        if (snapShot.preampDb != rampTargetPreampDb || snapShot.preampDb != currentPreampDb) changed = true
        rampTargetPreampDb = snapShot.preampDb

        if (snapShot.snap || sampleRate <= 0) {
            for (i in 0 until EqualizerBands.BAND_COUNT) {
                currentGains[i] = rampTargetGains[i]
                rampStartGains[i] = rampTargetGains[i]
                currentFreqs[i] = rampTargetFreqs[i]
                rampStartFreqs[i] = rampTargetFreqs[i]
                currentQs[i] = rampTargetQs[i]
                rampStartQs[i] = rampTargetQs[i]
            }
            currentPreampDb = rampTargetPreampDb
            rampStartPreampDb = rampTargetPreampDb
            rampIndex = 0
            rampFrames = 0
            framesUntilCoeffUpdate = 0
            recalculateCoeffs()
        } else if (changed) {
            for (i in 0 until EqualizerBands.BAND_COUNT) {
                rampStartGains[i] = currentGains[i]
                rampStartFreqs[i] = currentFreqs[i]
                rampStartQs[i] = currentQs[i]
            }
            rampStartPreampDb = currentPreampDb
            rampFrames = ((sampleRate * rampMs) / 1000L).toInt().coerceAtLeast(1)
            rampIndex = 0
            framesUntilCoeffUpdate = 0
        }
    }

    private fun recalculateCoeffs() {
        preamp = if (currentPreampDb == 0f) 1.0 else 10.0.pow(currentPreampDb / 20.0)

        if (sampleRate <= 0) return
        for (b in 0 until EqualizerBands.BAND_COUNT) {
            val g = currentGains[b]
            if (abs(g) < 1e-4f) {
                // 失活时清掉延迟线，重新启用时不带入旧状态
                if (bandActive[b]) clearBandState(b)
                bandActive[b] = false
                b0[b] = 1.0
                b1[b] = 0.0
                b2[b] = 0.0
                a1[b] = 0.0
                a2[b] = 0.0
            } else {
                bandActive[b] = true
                val coeffs = BiquadDesign.designBand(
                    bandIndex = b,
                    sampleRate = sampleRate,
                    gainDb = g.toDouble(),
                    freqHz = currentFreqs[b].toDouble(),
                    q = currentQs[b].toDouble()
                )
                b0[b] = coeffs.b0
                b1[b] = coeffs.b1
                b2[b] = coeffs.b2
                a1[b] = coeffs.a1
                a2[b] = coeffs.a2
            }
        }
    }
}
