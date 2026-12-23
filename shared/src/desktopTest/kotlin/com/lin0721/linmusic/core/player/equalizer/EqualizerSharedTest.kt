package com.lin0721.linmusic.core.player.equalizer

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EqualizerSharedTest {

    @Test
    fun `BiquadDesign 在 0 dB 时返回恒等系数`() {
        for (band in 0 until EqualizerBands.BAND_COUNT) {
            val c = BiquadDesign.designBand(band, 48_000, 0.0)
            assertEquals(BiquadCoeffs.IDENTITY, c)
            assertEquals(0.0, BiquadDesign.magnitudeDb(c, EqualizerBands.FREQUENCIES_HZ[band].toDouble(), 48_000), 1e-6)
        }
    }

    @Test
    fun `BiquadDesign 峰值与高低架响应符合设定增益`() {
        val sr = 48_000
        for (band in 1..3) {
            val freq = EqualizerBands.FREQUENCIES_HZ[band].toDouble()
            val boost = BiquadDesign.designBand(band, sr, 6.0)
            assertEquals(6.0, BiquadDesign.magnitudeDb(boost, freq, sr), 0.15)
            val cut = BiquadDesign.designBand(band, sr, -9.0)
            assertEquals(-9.0, BiquadDesign.magnitudeDb(cut, freq, sr), 0.15)
        }
        val lowShelf = BiquadDesign.designBand(0, sr, 6.0)
        assertTrue(BiquadDesign.magnitudeDb(lowShelf, 20.0, sr) > 5.0)
        assertTrue(abs(BiquadDesign.magnitudeDb(lowShelf, 10_000.0, sr)) < 0.2)

        val highShelf = BiquadDesign.designBand(4, sr, -6.0)
        assertTrue(BiquadDesign.magnitudeDb(highShelf, 20_000.0, sr) < -5.0)
        assertTrue(abs(BiquadDesign.magnitudeDb(highShelf, 100.0, sr)) < 0.2)
    }

    @Test
    fun `BiquadDesign 在低采样率下钳制 14kHz 频段且不产生 NaN`() {
        val coeffs = BiquadDesign.designBand(4, 22_050, 8.0)
        assertTrue(coeffs.b0.isFinite() && coeffs.b1.isFinite() && coeffs.b2.isFinite())
        assertTrue(coeffs.a1.isFinite() && coeffs.a2.isFinite())
    }

    @Test
    fun `BiquadDesign 支持自定义频率与 Q（含高低架 Q）`() {
        val sr = 48_000
        val wide = BiquadDesign.designBand(2, sr, 6.0, freqHz = 2000.0, q = 0.4)
        val narrow = BiquadDesign.designBand(2, sr, 6.0, freqHz = 2000.0, q = 4.0)
        assertEquals(6.0, BiquadDesign.magnitudeDb(wide, 2000.0, sr), 0.15)
        assertEquals(6.0, BiquadDesign.magnitudeDb(narrow, 2000.0, sr), 0.15)
        assertTrue(BiquadDesign.magnitudeDb(wide, 1000.0, sr) > BiquadDesign.magnitudeDb(narrow, 1000.0, sr) + 2.0)

        val lowShelfMild = BiquadDesign.designBand(0, sr, 6.0, freqHz = 100.0, q = 0.707)
        val lowShelfResonant = BiquadDesign.designBand(0, sr, 6.0, freqHz = 100.0, q = 3.0)
        // 高 Q 架形滤波在转折频率内侧产生谐振峰，转折点自身维持半增益
        assertEquals(3.0, BiquadDesign.magnitudeDb(lowShelfMild, 100.0, sr), 0.15)
        assertTrue(BiquadDesign.magnitudeDb(lowShelfResonant, 70.0, sr) > BiquadDesign.magnitudeDb(lowShelfMild, 70.0, sr) + 1.5)

        val highShelf = BiquadDesign.designBand(4, sr, 6.0, freqHz = 8000.0, q = 2.5)
        assertTrue(BiquadDesign.magnitudeDb(highShelf, 16_000.0, sr) > 5.0)
    }

    @Test
    fun `EqualizerBands 频率顺序间隔与 Q 范围约束安全处理越界输入`() {
        assertEquals(
            listOf(60, 63, 910, 4000, 14000),
            EqualizerBands.normalizeFrequencies(listOf(60, 30, 910, 4000, 14000))
        )
        assertEquals(63, EqualizerBands.clampBandFrequency(1, 20, listOf(60, 230, 910, 4000, 14000)))
        assertEquals(866, EqualizerBands.clampBandFrequency(1, 2000, listOf(60, 230, 910, 4000, 14000)))
        assertEquals(20, EqualizerBands.clampBandFrequency(0, 5, listOf(60, 230, 910, 4000, 14000)))
        assertEquals(20000, EqualizerBands.clampBandFrequency(4, 30000, listOf(60, 230, 910, 4000, 14000)))
        assertEquals(EqualizerBands.FREQUENCIES_HZ, EqualizerBands.normalizeFrequencies(emptyList()))

        val normalizedQs = EqualizerBands.normalizeQs(listOf(Float.NaN, 0.1f, 8f, -2f))
        assertEquals(listOf(0.707f, 0.3f, 5.0f, 0.9f, 0.707f), normalizedQs)
    }

    @Test
    fun `EqualizerPreamp 按整体频响峰值补偿并响应频率与 Q`() {
        assertEquals(0f, EqualizerPreamp.preampDb(listOf(-4f, -2f, 0f, -1f, -3f)), 1e-6f)
        // 高 Q 负增益低架在转折外侧过冲，仍需衰减
        val overshoot = EqualizerPreamp.preampDb(
            gains = listOf(-12f, 0f, 0f, 0f, 0f),
            frequencies = listOf(100, 230, 910, 4000, 14000),
            qs = listOf(5f, 0.9f, 0.9f, 0.9f, 0.707f)
        )
        assertTrue(overshoot < -5f)
        assertEquals(0f, EqualizerPreamp.preampDb(List(5) { 0f }), 0f)
        assertEquals(-12f, EqualizerPreamp.preampDb(listOf(20f, 0f, 0f, 0f, 0f)), 0.2f)
        val mixed = EqualizerPreamp.preampDb(listOf(6f, 2f, -3f, 4f, 0f))
        assertTrue(mixed <= -5.9f && mixed >= -8f)
        // 相邻两段同时拉满，叠加峰值必须超过单段 12 dB
        assertTrue(EqualizerPreamp.preampDb(listOf(0f, 12f, 12f, 0f, 0f)) < -13f)

        // 两个频段靠得很近且低 Q 时叠加峰值高于远离时
        val apartPreamp = EqualizerPreamp.preampDb(
            gains = listOf(0f, 6f, 6f, 0f, 0f),
            frequencies = listOf(60, 200, 4000, 8000, 14000),
            qs = listOf(0.707f, 3.0f, 3.0f, 0.9f, 0.707f)
        )
        val closePreamp = EqualizerPreamp.preampDb(
            gains = listOf(0f, 6f, 6f, 0f, 0f),
            frequencies = listOf(60, 1000, 1050, 8000, 14000),
            qs = listOf(0.707f, 0.5f, 0.5f, 0.9f, 0.707f)
        )
        assertTrue(closePreamp < apartPreamp - 2f)
    }

    @Test
    fun `配置 JSON 往返一致、兼容旧格式且损坏数据返回 null`() {
        val presets = listOf(
            EqualizerPreset(
                id = "u1",
                name = "夜间",
                gains = listOf(-2.3f, 1.4f, 0f, 20f, Float.NaN),
                frequencies = listOf(50, 200, 1200, 5000, 15000),
                qs = listOf(0.6f, 1.2f, 2.5f, 0.8f, 1.1f)
            )
        )
        val encodedPresets = EqualizerJson.encodeCustomPresets(presets)
        val decodedPresets = EqualizerJson.decodeCustomPresetsOrNull(encodedPresets)
        assertNotNull(decodedPresets)
        assertEquals(1, decodedPresets!!.size)
        assertEquals(listOf(-2.5f, 1.5f, 0f, 12f, 0f), decodedPresets[0].gains)
        assertEquals(listOf(50, 200, 1200, 5000, 15000), decodedPresets[0].frequencies)
        assertEquals(listOf(0.6f, 1.2f, 2.5f, 0.8f, 1.1f), decodedPresets[0].qs)

        val profiles = mapOf(
            "speaker" to EqualizerProfile(
                presetId = "rock",
                gains = listOf(4f, 2f, -1f, 2f, 4f),
                frequencies = listOf(70, 260, 1000, 4200, 13000),
                qs = listOf(0.8f, 1.0f, 1.5f, 1.2f, 0.707f)
            )
        )
        val defaultProfile = EqualizerProfile("pop", listOf(-1f, 2f, 4f, 2f, -1f))
        val encodedProfiles = EqualizerJson.encodeProfilesPayload(defaultProfile, profiles)
        val decodedProfiles = EqualizerJson.decodeProfilesPayloadOrNull(encodedProfiles)
        assertNotNull(decodedProfiles)
        assertEquals(defaultProfile, decodedProfiles!!.defaultProfile)
        assertEquals(profiles, decodedProfiles.profiles)

        // 不含 frequencies 与 qs 的旧 JSON 回落到默认值
        val legacyPresets = EqualizerJson.decodeCustomPresetsOrNull(
            """[{"id":"old","name":"旧预设","gains":[1.0,2.0,0.0,-1.0,0.0]}]"""
        )
        assertNotNull(legacyPresets)
        assertEquals(EqualizerBands.FREQUENCIES_HZ, legacyPresets!![0].frequencies)
        assertEquals(EqualizerBands.DEFAULT_QS, legacyPresets[0].qs)

        val legacyProfiles = EqualizerJson.decodeProfilesPayloadOrNull(
            """{"defaultProfile":{"presetId":"pop","gains":[-1.0,2.0,4.0,2.0,-1.0]},"profiles":{"bt":{"presetId":"custom","gains":[3.0,0.0,0.0,0.0,0.0]}}}"""
        )
        assertNotNull(legacyProfiles)
        assertEquals(EqualizerBands.FREQUENCIES_HZ, legacyProfiles!!.defaultProfile.frequencies)
        assertEquals(EqualizerBands.DEFAULT_QS, legacyProfiles.profiles["bt"]?.qs)

        assertNull(EqualizerJson.decodeCustomPresetsOrNull("{corrupt"))
        assertNull(EqualizerJson.decodeProfilesPayloadOrNull("[corrupt"))
    }

    @Test
    fun `EqualizerRepository 支持按设备配置、频率Q修改、预设增删改与清理`() = runBlocking {
        val prefs = SettingsPreferences(InMemoryPreferencesStore())
        val repo = EqualizerRepository(prefs)

        repo.setEnabled(true)
        repo.setActiveDevice("speaker", "扬声器")
        repo.applyPreset(EqualizerPresets.ROCK_ID)
        assertEquals(listOf(4f, 2f, -1f, 2f, 4f), repo.activeProfile.first().gains)

        repo.setBandGain(2, 3.5f)
        repo.setBandFrequency(2, 1200)
        repo.setBandQ(2, 2.4f)
        val modified = repo.activeProfile.first()
        assertEquals(EqualizerPresets.CUSTOM_ID, modified.presetId)
        assertEquals(3.5f, modified.gains[2], 1e-6f)
        assertEquals(1200, modified.frequencies[2])
        assertEquals(2.4f, modified.qs[2], 1e-6f)

        // 修改增益时保留自定义频率与 Q
        repo.setProfileGains(listOf(1f, 2f, 3f, 4f, 5f))
        val afterGains = repo.activeProfile.first()
        assertEquals(1200, afterGains.frequencies[2])
        assertEquals(2.4f, afterGains.qs[2], 1e-6f)

        val created = repo.saveCustomPreset("我的调音", afterGains.gains, afterGains.frequencies, afterGains.qs)
        assertNotNull(created)
        assertEquals(1200, created!!.frequencies[2])
        assertEquals(2.4f, created.qs[2], 1e-6f)
        // 保存即成为当前预设
        assertEquals(created.id, repo.activeProfile.first().presetId)

        // 切回内置预设或平直时频率和 Q 回到默认值
        repo.applyPreset(EqualizerPresets.FLAT_ID)
        val flat = repo.activeProfile.first()
        assertEquals(EqualizerBands.FREQUENCIES_HZ, flat.frequencies)
        assertEquals(EqualizerBands.DEFAULT_QS, flat.qs)

        // 应用自定义预设恢复保存的频率与 Q
        repo.applyPreset(created.id)
        val restored = repo.activeProfile.first()
        assertEquals(created.id, restored.presetId)
        assertEquals(1200, restored.frequencies[2])
        assertEquals(2.4f, restored.qs[2], 1e-6f)

        repo.renameCustomPreset(created.id, "夜间模式")
        assertEquals("夜间模式", repo.config.first().customPresets.first().name)

        repo.deleteCustomPreset(created.id)
        assertTrue(repo.config.first().customPresets.isEmpty())
        assertEquals(EqualizerPresets.CUSTOM_ID, repo.activeProfile.first().presetId)

        repo.setActiveDevice("bt:AA:BB", "耳机")
        assertEquals(EqualizerProfile(), repo.activeProfile.first())

        repo.clearDeviceProfile("speaker")
        repo.setActiveDevice("speaker", "扬声器")
        assertEquals(EqualizerProfile(), repo.activeProfile.first())
    }
}
