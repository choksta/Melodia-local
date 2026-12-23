package com.lin0721.linmusic.core.player.equalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerCurveMathTest {

    @Test
    fun `frequencyToX 按对数刻度正确映射边界与中心频点`() {
        val left = 40f
        val right = 340f
        assertEquals(left, EqualizerCurveMath.frequencyToX(20.0, left, right), 1e-4f)
        assertEquals(right, EqualizerCurveMath.frequencyToX(20_000.0, left, right), 1e-4f)
        // 2000 Hz 处于 20..20000 之间对数 2/3 处
        val expected2k = left + (2f / 3f) * (right - left)
        assertEquals(expected2k, EqualizerCurveMath.frequencyToX(2_000.0, left, right), 1e-3f)
        // 越界频率钳制
        assertEquals(left, EqualizerCurveMath.frequencyToX(5.0, left, right), 1e-4f)
        assertEquals(right, EqualizerCurveMath.frequencyToX(40_000.0, left, right), 1e-4f)
    }

    @Test
    fun `gainToY 与 yToGain 互逆且越界钳制`() {
        val top = 10f
        val bottom = 210f
        val center = (top + bottom) / 2f
        assertEquals(center, EqualizerCurveMath.gainToY(0f, top, bottom), 1e-4f)
        assertEquals(0f, EqualizerCurveMath.yToGain(center, top, bottom), 1e-4f)

        for (gain in listOf(-12f, -6.5f, 0f, 3.5f, 12f)) {
            val y = EqualizerCurveMath.gainToY(gain, top, bottom)
            assertEquals(gain, EqualizerCurveMath.yToGain(y, top, bottom), 1e-4f)
        }
        assertEquals(EqualizerCurveMath.Y_RANGE_DB, EqualizerCurveMath.yToGain(top - 50f, top, bottom), 1e-4f)
        assertEquals(-EqualizerCurveMath.Y_RANGE_DB, EqualizerCurveMath.yToGain(bottom + 50f, top, bottom), 1e-4f)
    }

    @Test
    fun `snapGain 吸附至 0_5 dB 并钳制至正负 12 dB`() {
        assertEquals(0f, EqualizerCurveMath.snapGain(0.2f), 1e-6f)
        assertEquals(0f, EqualizerCurveMath.snapGain(-0.2f), 1e-6f)
        assertEquals(2.5f, EqualizerCurveMath.snapGain(2.3f), 1e-6f)
        assertEquals(-4.5f, EqualizerCurveMath.snapGain(-4.6f), 1e-6f)
        assertEquals(12f, EqualizerCurveMath.snapGain(14.8f), 1e-6f)
        assertEquals(-12f, EqualizerCurveMath.snapGain(-18f), 1e-6f)
        assertEquals(0f, EqualizerCurveMath.snapGain(Float.NaN), 1e-6f)
    }

    @Test
    fun `findNearestBandIndex 命中水平距离最近的频点（含自定义频率）`() {
        val left = 20f
        val right = 320f
        EqualizerBands.FREQUENCIES_HZ.forEachIndexed { index, freq ->
            val x = EqualizerCurveMath.frequencyToX(freq.toDouble(), left, right)
            assertEquals(index, EqualizerCurveMath.findNearestBandIndex(x, left, right))
            assertEquals(index, EqualizerCurveMath.findNearestBandIndex(x + 2f, left, right))
        }
        assertEquals(0, EqualizerCurveMath.findNearestBandIndex(0f, left, right))
        assertEquals(4, EqualizerCurveMath.findNearestBandIndex(500f, left, right))

        val customFreqs = listOf(80, 500, 2000, 6000, 16000)
        val x2k = EqualizerCurveMath.frequencyToX(2000.0, left, right)
        assertEquals(2, EqualizerCurveMath.findNearestBandIndex(x2k, left, right, customFreqs))
    }

    @Test
    fun `crossedZero 准确识别经过或到达 0 dB`() {
        assertTrue(EqualizerCurveMath.crossedZero(1f, 0f))
        assertTrue(EqualizerCurveMath.crossedZero(-0.5f, 0f))
        assertTrue(EqualizerCurveMath.crossedZero(-1f, 1f))
        assertTrue(EqualizerCurveMath.crossedZero(1f, -0.5f))
        assertFalse(EqualizerCurveMath.crossedZero(0f, 0f))
        assertFalse(EqualizerCurveMath.crossedZero(0f, 0.5f))
        assertFalse(EqualizerCurveMath.crossedZero(1f, 2f))
    }

    @Test
    fun `sampleSplineCurve 穿过各频点且不越过相邻节点`() {
        val flat = EqualizerCurveMath.sampleSplineCurve(List(5) { 0f })
        assertTrue(flat.all { kotlin.math.abs(it.second) < 1e-5f })

        val gains = listOf(12f, 12f, -12f, 8.5f, 12f)
        val samples = EqualizerCurveMath.sampleSplineCurve(gains)
        EqualizerBands.FREQUENCIES_HZ.forEachIndexed { index, freq ->
            val hit = samples.minBy { kotlin.math.abs(it.first - freq) }
            assertEquals(freq.toDouble(), hit.first, freq * 1e-6)
            assertEquals(gains[index], hit.second, 1e-3f)
        }
        assertTrue(samples.all { it.second in -12f..12f })
        assertEquals(12f, samples.first().second, 1e-3f)
        assertEquals(12f, samples.last().second, 1e-3f)

        val customFreqs = listOf(80f, 350f, 1500f, 5000f, 16000f)
        val customGains = listOf(4f, -3f, 7f, -2f, 5f)
        val customSamples = EqualizerCurveMath.sampleSplineCurve(customGains, customFreqs)
        customFreqs.forEachIndexed { index, freq ->
            val hit = customSamples.minBy { kotlin.math.abs(it.first - freq) }
            assertEquals(freq.toDouble(), hit.first, freq * 1e-5)
            assertEquals(customGains[index], hit.second, 1e-3f)
        }
    }

    @Test
    fun `parseGainInput 兼容常见写法并钳制取整`() {
        assertEquals(3.5f, EqualizerCurveMath.parseGainInput(" +3.4 "))
        assertEquals(-6f, EqualizerCurveMath.parseGainInput("－6dB"))
        assertEquals(2.5f, EqualizerCurveMath.parseGainInput("2,5"))
        assertEquals(12f, EqualizerCurveMath.parseGainInput("99"))
        assertEquals(-12f, EqualizerCurveMath.parseGainInput("-40"))
        assertEquals(null, EqualizerCurveMath.parseGainInput(""))
        assertEquals(null, EqualizerCurveMath.parseGainInput("abc"))
        assertEquals(null, EqualizerCurveMath.parseGainInput("NaN"))
    }

    @Test
    fun `formatGainDb 格式化符号与小数位`() {
        assertEquals("0.0", EqualizerCurveMath.formatGainDb(0f))
        assertEquals("0.0", EqualizerCurveMath.formatGainDb(-0f))
        assertEquals("+4.5", EqualizerCurveMath.formatGainDb(4.5f))
        assertEquals("-3.0", EqualizerCurveMath.formatGainDb(-3f))
    }

    @Test
    fun `parseFrequencyInput 与 formatFrequencyHz 正确解析和格式化频率`() {
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1.2k"))
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1200"))
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1200Hz"))
        assertEquals(1500, EqualizerCurveMath.parseFrequencyInput(" 1.5 kHz "))
        assertEquals(20, EqualizerCurveMath.parseFrequencyInput("5"))
        assertEquals(20000, EqualizerCurveMath.parseFrequencyInput("30k"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("-50"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("0"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput(""))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("abc"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("NaN"))

        assertEquals("60", EqualizerCurveMath.formatFrequencyHz(60))
        assertEquals("230", EqualizerCurveMath.formatFrequencyHz(230))
        assertEquals("1.2k", EqualizerCurveMath.formatFrequencyHz(1200))
        assertEquals("1.25k", EqualizerCurveMath.formatFrequencyHz(1250))
        assertEquals("14k", EqualizerCurveMath.formatFrequencyHz(14000))
    }

    @Test
    fun `parseQInput 与 formatQ 正确解析和格式化 Q 值`() {
        assertEquals(0.707f, EqualizerCurveMath.parseQInput("0.707")!!, 1e-6f)
        assertEquals(1.5f, EqualizerCurveMath.parseQInput("1,5")!!, 1e-6f)
        assertEquals(0.3f, EqualizerCurveMath.parseQInput("0.1")!!, 1e-6f)
        assertEquals(5.0f, EqualizerCurveMath.parseQInput("9.5")!!, 1e-6f)
        assertEquals(null, EqualizerCurveMath.parseQInput("0"))
        assertEquals(null, EqualizerCurveMath.parseQInput("-1"))
        assertEquals(null, EqualizerCurveMath.parseQInput("abc"))

        assertEquals("0.71", EqualizerCurveMath.formatQ(0.707f))
        assertEquals("0.90", EqualizerCurveMath.formatQ(0.9f))
        assertEquals("5.00", EqualizerCurveMath.formatQ(5.0f))
    }
}
