package com.lin0721.linmusic.desktop.player.mpv

import com.lin0721.linmusic.core.player.R128Meter
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.desktop.player.WavLoudness
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class MpvGainFilterTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-gain-filter-test").toFile()
    }

    @After
    fun tearDown() {
        if (::dir.isInitialized) dir.deleteRecursively()
    }

    @Test
    fun buildsExpectedAfSpecAndFormatsGain() {
        assertEquals(
            "@mlgain:lavfi=[volume=-6.000dB,alimiter=limit=0.891:attack=5:release=100:level=disabled]",
            MpvGainFilter.buildAfSpec(-6.0)
        )
        assertEquals(
            "@mlgain:lavfi=[volume=3.250dB,alimiter=limit=0.891:attack=5:release=100:level=disabled]",
            MpvGainFilter.buildAfSpec(3.25)
        )
        assertEquals("0.000dB", MpvGainFilter.formatVolumeArg(Double.NaN))
        assertEquals("0.000dB", MpvGainFilter.formatVolumeArg(Double.POSITIVE_INFINITY))
    }

    @Test
    fun interpolatesGainDbWithClampedProgress() {
        assertEquals(-6.0, MpvGainFilter.interpolateGainDb(-6.0, 2.0, -0.5), 1e-6)
        assertEquals(-6.0, MpvGainFilter.interpolateGainDb(-6.0, 2.0, 0.0), 1e-6)
        assertEquals(-2.0, MpvGainFilter.interpolateGainDb(-6.0, 2.0, 0.5), 1e-6)
        assertEquals(2.0, MpvGainFilter.interpolateGainDb(-6.0, 2.0, 1.0), 1e-6)
        assertEquals(2.0, MpvGainFilter.interpolateGainDb(-6.0, 2.0, 1.5), 1e-6)
    }

    @Test
    fun computesRampProgress() {
        assertEquals(0.0, MpvGainFilter.rampProgress(0.0, 2_000L), 1e-9)
        assertEquals(0.25, MpvGainFilter.rampProgress(500.0, 2_000L), 1e-9)
        assertEquals(1.0, MpvGainFilter.rampProgress(5_000.0, 2_000L), 1e-9)
        assertEquals(1.0, MpvGainFilter.rampProgress(10.0, 0L), 1e-9)
    }

    private fun requireLibMpv() {
        val dll = File("native/libmpv-2.dll")
        assumeTrue("缺少 libmpv-2.dll", dll.isFile)
        System.setProperty("compose.application.resources.dir", dll.parentFile.absolutePath)
    }

    private fun writeSineWav(name: String, seconds: Int, amplitude: Double, rate: Int = 44100): File {
        val totalSamples = rate * seconds
        val samples = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(totalSamples) { i ->
            val v = (sin(2.0 * PI * 440.0 * i / rate) * amplitude).toInt().coerceIn(-32767, 32767)
            samples.putShort(v.toShort())
        }
        val data = samples.array()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data.size)
        }.array()
        return File(dir, name).apply { writeBytes(header + data) }
    }

    private fun measureWavPeakAndLufs(file: File): Pair<Double, Double> {
        val meter = R128Meter()
        var seg: R128Meter.Segment? = null
        assertTrue("应成功读取输出 WAV", WavLoudness.streamPcm(file) { samples, count, rate, ch ->
            val s = seg ?: R128Meter.Segment(rate, ch).also { seg = it }
            s.process(samples, 0, count)
        })
        meter.addSegment(seg!!)
        val analysis = meter.analyze()!!
        return analysis.integratedLufs to analysis.samplePeak
    }

    @Test
    fun realMpvAppliesFilterAndAdjustsGainAtRuntime() = runBlocking {
        requireLibMpv()
        val input = writeSineWav("in.wav", seconds = 2, amplitude = 16_000.0)

        // 1. 静态验证 -6dB 滤镜确实压低了输出约 6dB
        val baselineOut = File(dir, "out_0db.wav")
        val attenOut = File(dir, "out_minus6db.wav")
        runPcmRender(input, baselineOut, gainDb = null)
        runPcmRender(input, attenOut, gainDb = -6.0)
        val (baseLufs, _) = measureWavPeakAndLufs(baselineOut)
        val (attenLufs, _) = measureWavPeakAndLufs(attenOut)
        assertEquals(-6.0, attenLufs - baseLufs, 0.5)

        // 2. 验证正增益 +12dB 时 alimiter 将峰值限制在 -1 dBFS (0.891) 左右
        val limitedOut = File(dir, "out_plus12db.wav")
        runPcmRender(input, limitedOut, gainDb = 12.0)
        val (_, limitedPeak) = measureWavPeakAndLufs(limitedOut)
        assertTrue("alimiter 应限制峰值接近 0.891，实际 $limitedPeak", limitedPeak <= 0.92)

        // 3. 播放中调整增益：-12dB 起步，暂停时升到 0dB，已缓冲的头段保持旧增益，尾段为新增益
        val runtimeOut = File(dir, "out_runtime.wav")
        val loaded = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Boolean>()
        val engine = MpvEngine(
            object : MpvEngine.Listener {
                override fun onPositionChanged(positionMs: Long) = Unit
                override fun onDurationChanged(durationMs: Long) = Unit
                override fun onPauseChanged(paused: Boolean) = Unit
                override fun onFileLoaded() { loaded.complete(Unit) }
                override fun onEnded(isError: Boolean) { ended.complete(isError) }
            },
            mapOf("ao" to "pcm", "ao-pcm-file" to runtimeOut.absolutePath, "ao-pcm-waveheader" to "yes")
        )
        try {
            val longInput = writeSineWav("long.wav", seconds = 3, amplitude = 16_000.0)
            engine.setTrackGainFilter(-12.0)
            engine.load(longInput.absolutePath, 0L, paused = true)
            assertTrue("应正常加载", withTimeoutOrNull(5_000) { loaded.await() } != null)
            Thread.sleep(400)
            if (!engine.tryLiveTrackGain(0.0)) engine.replaceTrackGain(0.0)
            Thread.sleep(100)
            engine.setPaused(false)
            assertEquals(false, withTimeoutOrNull(6_000) { ended.await() })
        } finally {
            engine.release()
        }
        val samples = readWavSamples(runtimeOut)
        val headPeak = samples.take(44100 / 20).maxOf { abs(it.toInt()) }
        val tailPeak = samples.takeLast(44100 / 2).maxOf { abs(it.toInt()) }
        val deltaDb = 20.0 * log10(tailPeak.toDouble() / headPeak.coerceAtLeast(1).toDouble())
        assertEquals(12.0, deltaDb, 1.5)
    }

    @Test
    fun realMpvAppliesEqualizerFilterChain() = runBlocking {
        requireLibMpv()
        val input = writeSineWav("eq_in.wav", seconds = 2, amplitude = 16_000.0)
        val output = File(dir, "eq_out.wav")
        // 覆盖低架、峰值、高架、前级、曲目增益与限幅器，防止精简版 libmpv 漏编滤镜
        val eqProfile = EqualizerProfile(
            presetId = EqualizerPresets.CUSTOM_ID,
            gains = listOf(6f, 0f, 6f, 0f, -6f)
        )
        runPcmRender(input, output, gainDb = -2.0, eqProfile = eqProfile, eqEnabled = true)
        val (_, peak) = measureWavPeakAndLufs(output)
        assertTrue("开启 EQ 后输出应有有效峰值，实际 $peak", peak > 0.01)
    }

    private suspend fun runPcmRender(
        input: File,
        output: File,
        gainDb: Double?,
        eqProfile: EqualizerProfile? = null,
        eqEnabled: Boolean = false
    ) {
        val ended = CompletableDeferred<Boolean>()
        val engine = MpvEngine(
            object : MpvEngine.Listener {
                override fun onPositionChanged(positionMs: Long) = Unit
                override fun onDurationChanged(durationMs: Long) = Unit
                override fun onPauseChanged(paused: Boolean) = Unit
                override fun onFileLoaded() = Unit
                override fun onEnded(isError: Boolean) { ended.complete(isError) }
            },
            mapOf(
                "ao" to "pcm",
                "ao-pcm-file" to output.absolutePath,
                "ao-pcm-waveheader" to "yes",
                "untimed" to "yes"
            )
        )
        try {
            engine.setEqualizer(eqEnabled, eqProfile)
            engine.setTrackGainFilter(gainDb)
            engine.load(input.absolutePath, 0L)
            assertEquals(false, withTimeoutOrNull(10_000) { ended.await() })
        } finally {
            engine.release()
        }
    }

    private fun readWavSamples(file: File): ShortArray {
        val list = ArrayList<Short>()
        WavLoudness.streamPcm(file) { samples, count, _, _ ->
            for (i in 0 until count) {
                list += (samples[i] * 32767f).toInt().toShort()
            }
        }
        return list.toShortArray()
    }

    @Test
    fun `无增益且 EQ 关闭或全平直时返回空串以移除滤镜`() {
        assertEquals("", MpvGainFilter.buildAfSpec(gainDb = null, eqProfile = null, eqEnabled = false))
        assertEquals(
            "",
            MpvGainFilter.buildAfSpec(
                gainDb = null,
                eqProfile = EqualizerProfile(EqualizerPresets.POP_ID, listOf(2f, 2f, 2f, 2f, 2f)),
                eqEnabled = false
            )
        )
        assertEquals(
            "",
            MpvGainFilter.buildAfSpec(
                gainDb = null,
                eqProfile = EqualizerProfile(EqualizerPresets.FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f)),
                eqEnabled = true
            )
        )
    }

    @Test
    fun `仅曲目增益或 EQ 关闭时保持原有增益链`() {
        val expected = "@mlgain:lavfi=[volume=-6.000dB,alimiter=limit=0.891:attack=5:release=100:level=disabled]"
        assertEquals(expected, MpvGainFilter.buildAfSpec(-6.0))
        assertEquals(
            expected,
            MpvGainFilter.buildAfSpec(
                gainDb = -6.0,
                eqProfile = EqualizerProfile(EqualizerPresets.ROCK_ID, listOf(4f, 2f, -1f, 2f, 4f)),
                eqEnabled = false
            )
        )
        assertEquals(
            expected,
            MpvGainFilter.buildAfSpec(
                gainDb = -6.0,
                eqProfile = EqualizerProfile(EqualizerPresets.FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f)),
                eqEnabled = true
            )
        )
    }

    @Test
    fun `仅 EQ 时包含前级、非零频段与限幅器且省略零增益段`() {
        val gains = listOf(6f, 0f, -3f, 0f, 4f)
        val preampDb = EqualizerPreamp.preampDb(gains).toDouble()
        val expectedPreamp = String.format(Locale.ROOT, "volume=%.3fdB", preampDb)

        val spec = MpvGainFilter.buildAfSpec(
            gainDb = null,
            eqProfile = EqualizerProfile(EqualizerPresets.CUSTOM_ID, gains),
            eqEnabled = true
        )

        assertEquals(
            "@mlgain:lavfi=[$expectedPreamp,lowshelf=f=60:t=q:w=0.707:g=6.000,equalizer=f=910:t=q:w=0.9:g=-3.000,highshelf=f=14000:t=q:w=0.707:g=4.000,alimiter=limit=0.891:attack=5:release=100:level=disabled]",
            spec
        )
        assertFalse(spec.contains("f=230"))
        assertFalse(spec.contains("f=4000"))
    }

    @Test
    fun `EQ 与曲目增益同时存在时按前级、EQ、曲目增益、限幅器顺序拼接`() {
        val gains = listOf(3f, 1.5f, 0f, -2f, 1f)
        val preampDb = EqualizerPreamp.preampDb(gains).toDouble()
        val expectedPreamp = String.format(Locale.ROOT, "volume=%.3fdB", preampDb)

        val spec = MpvGainFilter.buildAfSpec(
            gainDb = -2.5,
            eqProfile = EqualizerProfile(EqualizerPresets.CUSTOM_ID, gains),
            eqEnabled = true
        )

        assertEquals(
            "@mlgain:lavfi=[$expectedPreamp,lowshelf=f=60:t=q:w=0.707:g=3.000,equalizer=f=230:t=q:w=0.9:g=1.500,equalizer=f=4000:t=q:w=0.9:g=-2.000,highshelf=f=14000:t=q:w=0.707:g=1.000,volume=-2.500dB,alimiter=limit=0.891:attack=5:release=100:level=disabled]",
            spec
        )
    }

    @Test
    fun `自定义频率与 Q 正确输出到 lavfi 并参与前级计算`() {
        val gains = listOf(5f, 0f, 3f, 0f, -4f)
        val frequencies = listOf(85, 300, 1200, 4500, 12500)
        val qs = listOf(0.5f, 1.0f, 2.5f, 1.2f, 1.8f)
        val preampDb = EqualizerPreamp.preampDb(gains, frequencies, qs).toDouble()
        val expectedPreamp = String.format(Locale.ROOT, "volume=%.3fdB", preampDb)

        val spec = MpvGainFilter.buildAfSpec(
            gainDb = null,
            eqProfile = EqualizerProfile(
                presetId = EqualizerPresets.CUSTOM_ID,
                gains = gains,
                frequencies = frequencies,
                qs = qs
            ),
            eqEnabled = true
        )

        assertEquals(
            "@mlgain:lavfi=[$expectedPreamp,lowshelf=f=85:t=q:w=0.5:g=5.000,equalizer=f=1200:t=q:w=2.5:g=3.000,highshelf=f=12500:t=q:w=1.8:g=-4.000,alimiter=limit=0.891:attack=5:release=100:level=disabled]",
            spec
        )
    }

    @Test
    fun `NaN、无穷大、越界与缺省长度参数均安全钳制`() {
        val spec = MpvGainFilter.buildAfSpec(
            gainDb = Double.NaN,
            eqProfile = EqualizerProfile(
                EqualizerPresets.CUSTOM_ID,
                gains = listOf(Float.NaN, 25f, -30f, Float.POSITIVE_INFINITY),
                frequencies = listOf(5, 50000),
                qs = listOf(Float.NaN, 0.1f, 9f)
            ),
            eqEnabled = true
        )

        assertTrue(spec.startsWith("@mlgain:lavfi=["))
        assertTrue(spec.contains("equalizer=f=17276:t=q:w=0.3:g=12.000"))
        assertTrue(spec.contains("equalizer=f=18140:t=q:w=5:g=-12.000"))
        assertTrue(spec.contains("volume=0.000dB,alimiter=limit=0.891:attack=5:release=100:level=disabled]"))
        assertFalse(spec.contains("NaN"))
        assertFalse(spec.contains("Infinity"))
    }
}
