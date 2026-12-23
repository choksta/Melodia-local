package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MpvEqualizerSupportTest {

    @Test
    fun `连续调整均衡器增益在 150ms 内合并为一次应用`() = runTest {
        val applied = mutableListOf<Pair<Boolean, EqualizerProfile>>()
        val debouncer = EqualizerApplyDebouncer(this, debounceMs = 150L) { enabled, profile ->
            applied += enabled to profile
        }

        val initial = EqualizerProfile(EqualizerPresets.FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f))
        debouncer.submit(true, initial)
        assertEquals(1, applied.size)

        val step1 = EqualizerProfile(EqualizerPresets.CUSTOM_ID, listOf(2f, 0f, 0f, 0f, 0f))
        val step2 = EqualizerProfile(EqualizerPresets.CUSTOM_ID, listOf(4f, 0f, 0f, 0f, 0f))
        val step3 = EqualizerProfile(EqualizerPresets.CUSTOM_ID, listOf(6f, 1f, 0f, 0f, 0f))

        debouncer.submit(true, step1)
        advanceTimeBy(60L)
        debouncer.submit(true, step2)
        advanceTimeBy(60L)
        debouncer.submit(true, step3)
        runCurrent()

        // 防抖窗口未到前不应触发额外重建
        assertEquals(1, applied.size)

        advanceTimeBy(149L)
        runCurrent()
        assertEquals(1, applied.size)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(2, applied.size)
        assertEquals(true to step3, applied.last())
    }

    @Test
    fun `关闭均衡器时取消未执行的防抖任务并立即生效`() = runTest {
        val applied = mutableListOf<Pair<Boolean, EqualizerProfile>>()
        val debouncer = EqualizerApplyDebouncer(this, debounceMs = 150L) { enabled, profile ->
            applied += enabled to profile
        }

        val flat = EqualizerProfile(EqualizerPresets.FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f))
        val boosted = EqualizerProfile(EqualizerPresets.CUSTOM_ID, listOf(5f, 0f, 0f, 0f, 0f))
        debouncer.submit(true, flat)
        debouncer.submit(true, boosted)
        advanceTimeBy(50L)

        debouncer.submit(false, boosted)
        advanceTimeBy(200L)
        runCurrent()

        assertEquals(2, applied.size)
        assertEquals(false to boosted, applied.last())
    }

    @Test
    fun `audio-device 到 deviceKey 与设备名称映射正确`() {
        val devices = listOf(
            AudioDevice(AUTO_AUDIO_DEVICE, "系统默认", AudioDeviceKind.SYSTEM_DEFAULT),
            AudioDevice("wasapi/{abc-123}", "耳机 (WH-1000XM5)", AudioDeviceKind.HEADPHONES),
            AudioDevice("pipewire/alsa_output.pci", "扬声器 (Built-in Audio)", AudioDeviceKind.SPEAKER)
        )

        val (autoKey, autoTitle) = resolveEqualizerDevice(AUTO_AUDIO_DEVICE, devices)
        assertNull(autoKey)
        assertEquals(AppI18n.current.desktop.audioDeviceSystemDefault, autoTitle)

        val (blankKey, _) = resolveEqualizerDevice("  ", devices)
        assertNull(blankKey)

        val (hpKey, hpTitle) = resolveEqualizerDevice("wasapi/{abc-123}", devices)
        assertEquals("wasapi/{abc-123}", hpKey)
        assertEquals("耳机", hpTitle)

        val (unknownKey, unknownTitle) = resolveEqualizerDevice("alsa/hw:0,0", devices)
        assertEquals("alsa/hw:0,0", unknownKey)
        assertEquals("alsa/hw:0,0", unknownTitle)
    }
}
