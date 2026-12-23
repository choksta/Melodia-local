package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 将 mpv audio-device 名称与设备列表映射为均衡器仓库所需的 (deviceKey, deviceName)
internal fun resolveEqualizerDevice(
    audioDeviceName: String?,
    devices: List<AudioDevice>
): Pair<String?, String> {
    val normalized = audioDeviceName?.trim()?.takeIf { it.isNotEmpty() }
    if (normalized == null || normalized == AUTO_AUDIO_DEVICE) {
        val autoTitle = devices.firstOrNull { it.isSystemDefault }?.title
            ?: AppI18n.current.desktop.audioDeviceSystemDefault
        return null to autoTitle
    }
    val matched = devices.firstOrNull { it.name == normalized }
    return normalized to (matched?.title ?: normalized)
}

// 均衡器参数应用防抖器：开关切换与首次初始化立即生效，连续调参合并为 150ms 后的单次重建
internal class EqualizerApplyDebouncer(
    private val scope: CoroutineScope,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val onApply: (enabled: Boolean, profile: EqualizerProfile) -> Unit
) {
    private var job: Job? = null
    private var initialized = false
    private var lastAppliedEnabled = false
    private var lastAppliedProfile: EqualizerProfile? = null

    fun submit(enabled: Boolean, profile: EqualizerProfile) {
        val normalized = profile.normalized()
        if (initialized && enabled == lastAppliedEnabled && normalized == lastAppliedProfile) {
            job?.cancel()
            job = null
            return
        }
        if (!initialized || enabled != lastAppliedEnabled) {
            job?.cancel()
            job = null
            applyNow(enabled, normalized)
            return
        }
        if (!enabled) return
        job?.cancel()
        job = scope.launch {
            delay(debounceMs)
            applyNow(enabled, normalized)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    private fun applyNow(enabled: Boolean, profile: EqualizerProfile) {
        initialized = true
        lastAppliedEnabled = enabled
        lastAppliedProfile = profile
        onApply(enabled, profile)
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 150L
    }
}
