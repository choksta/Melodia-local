package com.lin0721.linmusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class EqualizerDspTest {

    private val sampleRate = 48_000
    private val channels = 2

    private fun sine(frames: Int, freqHz: Double, amplitude: Float = 0.5f, sr: Int = sampleRate): FloatArray {
        val out = FloatArray(frames * channels)
        for (i in 0 until frames) {
            val v = (amplitude * sin(2.0 * PI * freqHz * i / sr)).toFloat()
            for (c in 0 until channels) out[i * channels + c] = v
        }
        return out
    }

    private fun runAll(dsp: EqualizerDsp, input: FloatArray, chunkFrames: Int = 480): FloatArray {
        val out = FloatArray(input.size)
        val total = input.size / channels
        var pos = 0
        while (pos < total) {
            val n = minOf(chunkFrames, total - pos)
            val chunk = input.copyOfRange(pos * channels, (pos + n) * channels)
            val buf = FloatArray(n * channels)
            dsp.process(chunk, n, buf)
            buf.copyInto(out, pos * channels)
            pos += n
        }
        return out
    }

    @Test
    fun `关闭或全平直时直通且采样数据不变`() {
        val dsp = EqualizerDsp().apply { configure(sampleRate, channels) }
        assertTrue(dsp.isPassThrough())

        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 0f), snap = true)
        assertTrue(dsp.isPassThrough())

        val input = sine(2400, 1000.0)
        val out = runAll(dsp, input)
        for (i in input.indices) assertEquals(input[i], out[i], 0f)
    }

    @Test
    fun `参数平滑过渡无突变`() {
        val dsp = EqualizerDsp(rampMs = 50L).apply { configure(sampleRate, channels) }
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 0f), snap = true)
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 12f, 0f, 0f), snap = false)
        assertFalse(dsp.isPassThrough())

        val frames = 4800
        val input = FloatArray(frames * channels) { 0.5f }
        val out = runAll(dsp, input, chunkFrames = 256)

        var maxStep = 0f
        for (i in 1 until frames) {
            val diff = abs(out[i * channels] - out[(i - 1) * channels])
            if (diff > maxStep) maxStep = diff
        }
        assertTrue("平滑过渡不应出现跳变，maxStep=$maxStep", maxStep < 0.05f)
    }

    @Test
    fun `采样率切换时清空状态并重算系数`() {
        val dsp = EqualizerDsp().apply { configure(48_000, channels) }
        dsp.setParameters(enabled = true, gains = listOf(6f, 0f, 0f, 0f, 0f), snap = true)
        runAll(dsp, sine(2400, 60.0))

        dsp.configure(44_100, channels)
        val silentOut = runAll(dsp, FloatArray(256 * channels))
        for (v in silentOut) {
            assertEquals(0f, v, 1e-6f)
        }
    }

    @Test
    fun `低采样率下 14kHz 频段钳制后输出有限无 NaN`() {
        val dsp = EqualizerDsp().apply { configure(22_050, channels) }
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 12f), snap = true)
        val out = runAll(dsp, sine(2048, 4000.0, sr = 22_050))
        assertTrue(out.all { it.isFinite() })
    }

    @Test
    fun `自定义频率与 Q 生效且仅修改频率时也平滑更新系数`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        val gains = listOf(0f, 0f, -12f, 0f, 0f)
        // 默认 910 Hz 衰减，对 2500 Hz 影响很小
        dsp.setParameters(
            enabled = true,
            gains = gains,
            frequencies = listOf(60, 230, 910, 4000, 14000),
            qs = listOf(0.707f, 0.9f, 4.0f, 0.9f, 0.707f),
            snap = true
        )
        val input = sine(4800, 2500.0)
        val beforeOut = runAll(dsp, input)
        val beforePeak = beforeOut.drop(2400 * channels).maxOf { abs(it) }

        // 仅将中频改到 2500 Hz（gains 与 preampDb 均不变），对 2500 Hz 产生显著衰减
        dsp.setParameters(
            enabled = true,
            gains = gains,
            frequencies = listOf(60, 230, 2500, 4000, 14000),
            qs = listOf(0.707f, 0.9f, 4.0f, 0.9f, 0.707f),
            snap = false
        )
        val afterOut = runAll(dsp, input)
        val afterPeak = afterOut.drop(2400 * channels).maxOf { abs(it) }

        assertTrue("2500Hz 处应明显衰减: before=$beforePeak, after=$afterPeak", afterPeak < beforePeak * 0.4f)
    }
}
