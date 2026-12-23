package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// 均衡器频响曲线绘制与交互的纯数学换算
object EqualizerCurveMath {
    const val MIN_FREQ_HZ = 20.0
    const val MAX_FREQ_HZ = 20_000.0
    const val Y_RANGE_DB = 15f
    const val CURVE_STEPS = 160

    val GRID_LINES_DB: List<Float> = listOf(12f, 6f, -6f, -12f)

    private val LOG_MIN = log10(MIN_FREQ_HZ)
    private val LOG_SPAN = log10(MAX_FREQ_HZ) - LOG_MIN

    fun frequencyToX(freqHz: Double, left: Float, right: Float): Float {
        if (right <= left) return left
        val safeFreq = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        val ratio = ((log10(safeFreq) - LOG_MIN) / LOG_SPAN).toFloat().coerceIn(0f, 1f)
        return left + ratio * (right - left)
    }

    fun gainToY(gainDb: Float, top: Float, bottom: Float, yRangeDb: Float = Y_RANGE_DB): Float {
        if (bottom <= top || yRangeDb <= 0f) return top
        val clamped = gainDb.coerceIn(-yRangeDb, yRangeDb)
        return top + ((yRangeDb - clamped) / (2f * yRangeDb)) * (bottom - top)
    }

    fun yToGain(y: Float, top: Float, bottom: Float, yRangeDb: Float = Y_RANGE_DB): Float {
        if (bottom <= top || yRangeDb <= 0f) return 0f
        val ratio = ((y - top) / (bottom - top)).coerceIn(0f, 1f)
        return yRangeDb - ratio * 2f * yRangeDb
    }

    fun snapGain(gainDb: Float): Float = EqualizerBands.sanitizeGain(gainDb)

    fun findNearestBandIndex(
        x: Float,
        left: Float,
        right: Float,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ
    ): Int {
        val safeFreqs = EqualizerBands.normalizeFrequencies(frequencies)
        var bestIndex = 0
        var bestDistance = Float.MAX_VALUE
        safeFreqs.forEachIndexed { index, freq ->
            val bandX = frequencyToX(freq.toDouble(), left, right)
            val dist = abs(bandX - x)
            if (dist < bestDistance) {
                bestDistance = dist
                bestIndex = index
            }
        }
        return bestIndex
    }

    fun crossedZero(previousGain: Float, newGain: Float): Boolean {
        val prev = snapGain(previousGain)
        val next = snapGain(newGain)
        if (prev == next) return false
        return (prev != 0f && next == 0f) || (prev < 0f && next > 0f) || (prev > 0f && next < 0f)
    }

    // 单调三次样条穿过各频点，两端水平延伸；单调性保证曲线不越过相邻节点
    fun sampleSplineCurve(
        gains: List<Float>,
        frequencies: List<Float> = EqualizerBands.FREQUENCIES_HZ.map { it.toFloat() },
        steps: Int = CURVE_STEPS
    ): List<Pair<Double, Float>> {
        val safeGains = EqualizerBands.normalizeGains(gains)
        val safeFreqs = sanitizeSplineFrequencies(frequencies)
        val nodeX = buildList {
            add(LOG_MIN)
            safeFreqs.forEach { add(log10(it)) }
            add(LOG_MIN + LOG_SPAN)
        }
        val nodeY = buildList {
            add(safeGains.first().toDouble())
            safeGains.forEach { add(it.toDouble()) }
            add(safeGains.last().toDouble())
        }
        val tangents = monotoneTangents(nodeX, nodeY)
        val safeSteps = steps.coerceAtLeast(2)
        val sampleX = (List(safeSteps + 1) { LOG_MIN + LOG_SPAN * it / safeSteps } + nodeX).distinct().sorted()

        var segment = 0
        return sampleX.map { lx ->
            while (segment < nodeX.size - 2 && lx > nodeX[segment + 1]) segment++
            val x0 = nodeX[segment]
            val h = nodeX[segment + 1] - x0
            val t = if (h > 0.0) ((lx - x0) / h).coerceIn(0.0, 1.0) else 0.0
            val t2 = t * t
            val t3 = t2 * t
            val y = (2 * t3 - 3 * t2 + 1) * nodeY[segment] +
                (t3 - 2 * t2 + t) * h * tangents[segment] +
                (-2 * t3 + 3 * t2) * nodeY[segment + 1] +
                (t3 - t2) * h * tangents[segment + 1]
            10.0.pow(lx) to y.toFloat()
        }
    }

    // Fritsch–Carlson 单调切线
    private fun monotoneTangents(xs: List<Double>, ys: List<Double>): DoubleArray {
        val n = xs.size
        val slopes = DoubleArray(n - 1) { i ->
            val h = xs[i + 1] - xs[i]
            if (h > 0.0) (ys[i + 1] - ys[i]) / h else 0.0
        }
        val tangents = DoubleArray(n) { i ->
            when (i) {
                0 -> slopes.first()
                n - 1 -> slopes.last()
                else -> if (slopes[i - 1] * slopes[i] <= 0.0) 0.0 else (slopes[i - 1] + slopes[i]) / 2.0
            }
        }
        for (i in slopes.indices) {
            val d = slopes[i]
            if (d == 0.0) {
                tangents[i] = 0.0
                tangents[i + 1] = 0.0
                continue
            }
            val a = tangents[i] / d
            val b = tangents[i + 1] / d
            val sum = a * a + b * b
            if (sum > 9.0) {
                val tau = 3.0 / sqrt(sum)
                tangents[i] = tau * a * d
                tangents[i + 1] = tau * b * d
            }
        }
        return tangents
    }

    // 键盘输入的增益文本，兼容全角符号、逗号小数点与 dB 后缀；无法解析返回 null
    fun parseGainInput(text: String): Float? {
        val normalized = text.trim()
            .replace("db", "", ignoreCase = true)
            .replace('＋', '+')
            .replace('－', '-')
            .replace('−', '-')
            .replace('，', '.')
            .replace(',', '.')
            .replace('。', '.')
            .trim()
        val value = normalized.toFloatOrNull() ?: return null
        if (!value.isFinite()) return null
        return snapGain(value)
    }

    fun formatGainDb(gainDb: Float): String {
        val tenths = (gainDb * 10f).roundToInt()
        if (tenths == 0) return "0.0"
        val sign = if (tenths > 0) "+" else "-"
        val absTenths = abs(tenths)
        return "$sign${absTenths / 10}.${absTenths % 10}"
    }

    // 解析频率输入，支持 "1.2k"、"1200"、"1200Hz"、"1.2 kHz"；无法解析返回 null
    fun parseFrequencyInput(text: String): Int? {
        val normalized = normalizeNumericText(text)
            .replace(" ", "")
            .replace('ｋ', 'k')
            .replace('Ｋ', 'k')
            .replace('ｈ', 'h')
            .replace('Ｈ', 'h')
            .replace('ｚ', 'z')
            .replace('Ｚ', 'z')
        if (normalized.isEmpty()) return null
        val lower = normalized.lowercase()
        val (numPart, multiplier) = when {
            lower.endsWith("khz") -> lower.dropLast(3) to 1000.0
            lower.endsWith("k") -> lower.dropLast(1) to 1000.0
            lower.endsWith("hz") -> lower.dropLast(2) to 1.0
            else -> lower to 1.0
        }
        if (numPart.isEmpty()) return null
        val value = numPart.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        return (value * multiplier)
            .coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
            .roundToInt()
    }

    fun formatFrequencyHz(freqHz: Int): String {
        val safe = freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
        if (safe < 1000) return safe.toString()
        val hundredthsK = (safe / 10.0).roundToInt()
        val whole = hundredthsK / 100
        val frac = hundredthsK % 100
        return when {
            frac == 0 -> "${whole}k"
            frac % 10 == 0 -> "$whole.${frac / 10}k"
            else -> "$whole.${if (frac < 10) "0$frac" else "$frac"}k"
        }
    }

    fun parseQInput(text: String): Float? {
        val normalized = normalizeNumericText(text)
            .replace("q", "", ignoreCase = true)
            .replace("=", "")
            .trim()
        val value = normalized.toFloatOrNull() ?: return null
        if (!value.isFinite() || value <= 0f) return null
        return EqualizerBands.sanitizeQ(value)
    }

    fun formatQ(q: Float): String {
        val safe = if (q.isFinite()) {
            q.coerceIn(EqualizerBands.MIN_Q, EqualizerBands.MAX_Q)
        } else {
            EqualizerBands.DEFAULT_PEAKING_Q
        }
        val hundredths = (safe * 100f).roundToInt()
        val whole = hundredths / 100
        val frac = hundredths % 100
        val fracText = if (frac < 10) "0$frac" else "$frac"
        return "$whole.$fracText"
    }

    private fun normalizeNumericText(text: String): String = text.trim()
        .replace('＋', '+')
        .replace('－', '-')
        .replace('−', '-')
        .replace('，', '.')
        .replace(',', '.')
        .replace('。', '.')

    private fun sanitizeSplineFrequencies(frequencies: List<Float>): DoubleArray {
        val result = DoubleArray(EqualizerBands.BAND_COUNT) { index ->
            val raw = frequencies.getOrElse(index) { EqualizerBands.FREQUENCIES_HZ[index].toFloat() }.toDouble()
            val safe = if (raw.isFinite() && raw > 0.0) raw else EqualizerBands.FREQUENCIES_HZ[index].toDouble()
            safe.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        }
        for (i in 1 until EqualizerBands.BAND_COUNT) {
            if (result[i] <= result[i - 1]) {
                result[i] = (result[i - 1] * 1.001).coerceAtMost(MAX_FREQ_HZ)
            }
        }
        return result
    }
}
