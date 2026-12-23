package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double
) {
    companion object {
        val IDENTITY = BiquadCoeffs(1.0, 0.0, 0.0, 0.0, 0.0)
    }
}

// RBJ Audio EQ Cookbook 双二阶滤波器系数设计
object BiquadDesign {

    fun designBand(
        bandIndex: Int,
        sampleRate: Int,
        gainDb: Double,
        freqHz: Double = EqualizerBands.FREQUENCIES_HZ.getOrElse(bandIndex) { 1000 }.toDouble(),
        q: Double = EqualizerBands.defaultQForBand(bandIndex).toDouble()
    ): BiquadCoeffs {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return BiquadCoeffs.IDENTITY
        val safeFreq = if (freqHz.isFinite() && freqHz > 0.0) {
            freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ.toDouble(), EqualizerBands.MAX_FREQ_HZ.toDouble())
        } else {
            EqualizerBands.FREQUENCIES_HZ[bandIndex].toDouble()
        }
        val safeQ = if (q.isFinite() && q > 0.0) {
            q.coerceIn(EqualizerBands.MIN_Q.toDouble(), EqualizerBands.MAX_Q.toDouble())
        } else {
            EqualizerBands.defaultQForBand(bandIndex).toDouble()
        }
        val clampedFreq = EqualizerBands.clampedFrequencyHz(safeFreq, sampleRate)
        return when (EqualizerBands.bandType(bandIndex)) {
            EqualizerBandType.LOW_SHELF -> lowShelf(clampedFreq, sampleRate, safeQ, gainDb)
            EqualizerBandType.PEAKING -> peaking(clampedFreq, sampleRate, safeQ, gainDb)
            EqualizerBandType.HIGH_SHELF -> highShelf(clampedFreq, sampleRate, safeQ, gainDb)
        }
    }

    fun peaking(
        freqHz: Double,
        sampleRate: Int,
        q: Double = EqualizerBands.DEFAULT_PEAKING_Q.toDouble(),
        gainDb: Double
    ): BiquadCoeffs {
        if (!isValidParams(freqHz, sampleRate, q, gainDb)) return BiquadCoeffs.IDENTITY
        if (abs(gainDb) < 1e-6) return BiquadCoeffs.IDENTITY

        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * EqualizerBands.clampedFrequencyHz(freqHz, sampleRate) / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)

        return normalize(
            b0 = 1.0 + alpha * a,
            b1 = -2.0 * cosW0,
            b2 = 1.0 - alpha * a,
            a0 = 1.0 + alpha / a,
            a1 = -2.0 * cosW0,
            a2 = 1.0 - alpha / a
        )
    }

    fun lowShelf(
        freqHz: Double,
        sampleRate: Int,
        q: Double = EqualizerBands.DEFAULT_SHELF_Q.toDouble(),
        gainDb: Double
    ): BiquadCoeffs {
        if (!isValidParams(freqHz, sampleRate, q, gainDb)) return BiquadCoeffs.IDENTITY
        if (abs(gainDb) < 1e-6) return BiquadCoeffs.IDENTITY

        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * EqualizerBands.clampedFrequencyHz(freqHz, sampleRate) / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        return normalize(
            b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
            b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
            b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
            a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
            a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
            a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
        )
    }

    fun highShelf(
        freqHz: Double,
        sampleRate: Int,
        q: Double = EqualizerBands.DEFAULT_SHELF_Q.toDouble(),
        gainDb: Double
    ): BiquadCoeffs {
        if (!isValidParams(freqHz, sampleRate, q, gainDb)) return BiquadCoeffs.IDENTITY
        if (abs(gainDb) < 1e-6) return BiquadCoeffs.IDENTITY

        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * EqualizerBands.clampedFrequencyHz(freqHz, sampleRate) / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        return normalize(
            b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
            b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
            b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
            a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
            a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
            a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
        )
    }

    // 计算单组双二阶滤波器在指定频率的幅频响应（dB）
    fun magnitudeDb(coeffs: BiquadCoeffs, freqHz: Double, sampleRate: Int): Double {
        if (sampleRate <= 0 || freqHz <= 0.0) return 0.0
        val w = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        val numRe = coeffs.b0 + coeffs.b1 * cosW + coeffs.b2 * cos2W
        val numIm = -coeffs.b1 * sinW - coeffs.b2 * sin2W
        val denRe = 1.0 + coeffs.a1 * cosW + coeffs.a2 * cos2W
        val denIm = -coeffs.a1 * sinW - coeffs.a2 * sin2W

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = denRe * denRe + denIm * denIm
        if (denMagSq <= 1e-18 || numMagSq <= 1e-18) return -120.0
        return 10.0 * log10(numMagSq / denMagSq)
    }

    private fun isValidParams(freqHz: Double, sampleRate: Int, q: Double, gainDb: Double): Boolean =
        sampleRate > 0 && freqHz > 0.0 && freqHz.isFinite() && q > 0.0 && q.isFinite() && gainDb.isFinite()

    private fun normalize(
        b0: Double,
        b1: Double,
        b2: Double,
        a0: Double,
        a1: Double,
        a2: Double
    ): BiquadCoeffs {
        if (!a0.isFinite() || abs(a0) < 1e-12) return BiquadCoeffs.IDENTITY
        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }
}
