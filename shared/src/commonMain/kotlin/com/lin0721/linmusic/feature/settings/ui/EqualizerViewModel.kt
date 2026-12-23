package com.lin0721.linmusic.feature.settings.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.core.player.equalizer.EqualizerRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class EqualizerUiState(
    val enabled: Boolean = false,
    val activeDeviceKey: String? = null,
    val activeDeviceName: String? = null,
    val presetId: String = EqualizerPresets.FLAT_ID,
    val gains: List<Float> = EqualizerBands.FLAT_GAINS,
    val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    val qs: List<Float> = EqualizerBands.DEFAULT_QS,
    val customPresets: List<EqualizerPreset> = emptyList(),
    val savedDeviceProfiles: Map<String, EqualizerProfile> = emptyMap(),
    val isDragging: Boolean = false,
    // 刚由"自定义"保存出的预设，界面沿用自定义 Chip 的位置原地换名
    val chipHandoffPresetId: String? = null
) {
    val isUsbExclusive: Boolean
        get() = activeDeviceKey?.startsWith("usbx:") == true

    val preampDb: Float
        get() = EqualizerPreamp.preampDb(gains, frequencies, qs)
}

class EqualizerViewModel(
    private val repository: EqualizerRepository
) : ViewModel() {

    private val dragGains = MutableStateFlow<List<Float>?>(null)
    private var throttleJob: Job? = null
    private var lastWriteTimeMs: Long = 0L
    private var dirtyAfterLastWrite: Boolean = false

    private var lastEmittedState: EqualizerUiState? = null

    // 配置与当前设备配置取自同一次发射，避免预设列表和选中项分两帧更新
    val uiState: StateFlow<EqualizerUiState> = combine(
        repository.config,
        repository.activeDeviceKey,
        repository.activeDeviceName,
        dragGains
    ) { config, deviceKey, deviceName, previewGains ->
        val profile = config.profileForDevice(deviceKey)
        val effectiveGains = previewGains ?: profile.gains
        val effectivePresetId = if (previewGains != null) EqualizerPresets.CUSTOM_ID else profile.presetId
        val previous = lastEmittedState
        val handoffId = when {
            previous == null -> null
            previous.chipHandoffPresetId == effectivePresetId -> effectivePresetId
            previous.presetId == EqualizerPresets.CUSTOM_ID &&
                previous.customPresets.none { it.id == effectivePresetId } &&
                config.customPresets.any { it.id == effectivePresetId } -> effectivePresetId
            else -> null
        }
        EqualizerUiState(
            enabled = config.enabled,
            activeDeviceKey = deviceKey,
            activeDeviceName = deviceName,
            presetId = effectivePresetId,
            gains = effectiveGains,
            frequencies = profile.frequencies,
            qs = profile.qs,
            customPresets = config.customPresets,
            savedDeviceProfiles = config.profiles,
            isDragging = previewGains != null,
            chipHandoffPresetId = handoffId
        ).also { lastEmittedState = it }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EqualizerUiState()
    )

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setEnabled(enabled)
        }
    }

    fun applyPreset(presetId: String) {
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        viewModelScope.launch {
            repository.applyPreset(presetId)
        }
    }

    fun resetFlat() {
        applyPreset(EqualizerPresets.FLAT_ID)
    }

    fun onDragGain(bandIndex: Int, rawGainDb: Float) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return
        val current = dragGains.value ?: uiState.value.gains
        val snapped = EqualizerCurveMath.snapGain(rawGainDb)
        if (current.getOrNull(bandIndex) == snapped && dragGains.value != null) return

        val updated = current.toMutableList().apply {
            this[bandIndex] = snapped
        }
        dragGains.value = updated
        dirtyAfterLastWrite = true

        val now = System.currentTimeMillis()
        val elapsed = now - lastWriteTimeMs
        if (elapsed >= DRAG_THROTTLE_MS) {
            commitDragSnapshot(updated, now)
        } else if (throttleJob?.isActive != true) {
            val waitMs = DRAG_THROTTLE_MS - elapsed
            throttleJob = viewModelScope.launch {
                delay(waitMs)
                val latest = dragGains.value ?: return@launch
                if (dirtyAfterLastWrite) {
                    commitDragSnapshot(latest, System.currentTimeMillis())
                }
            }
        }
    }

    fun onDragEnd() {
        throttleJob?.cancel()
        val finalGains = dragGains.value ?: return
        val deviceKey = repository.activeDeviceKey.value
        dirtyAfterLastWrite = false
        viewModelScope.launch {
            repository.setProfileGains(
                gains = finalGains,
                presetId = EqualizerPresets.CUSTOM_ID,
                deviceKey = deviceKey
            )
            // 等待仓库写入落盘后再释放本地预览，避免松手瞬间回弹到旧值；期间已开始新拖动则保留新预览
            if (dragGains.value === finalGains) dragGains.value = null
        }
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT || !gainDb.isFinite()) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        // 在仓库锁内读取最新配置，连续输入多个频段时不会互相覆盖
        viewModelScope.launch {
            repository.setBandGain(bandIndex, EqualizerCurveMath.snapGain(gainDb), deviceKey)
        }
    }

    fun setBandFrequency(bandIndex: Int, freqHz: Int) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setBandFrequency(bandIndex, freqHz, deviceKey)
        }
    }

    fun setBandQ(bandIndex: Int, q: Float) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT || !q.isFinite()) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setBandQ(bandIndex, q, deviceKey)
        }
    }

    fun saveCustomPreset(name: String) {
        val currentState = uiState.value
        viewModelScope.launch {
            val created = repository.saveCustomPreset(
                name = name,
                gains = currentState.gains,
                frequencies = currentState.frequencies,
                qs = currentState.qs
            )
            if (created != null) dragGains.value = null
        }
    }

    fun renameCustomPreset(presetId: String, newName: String) {
        viewModelScope.launch {
            repository.renameCustomPreset(presetId, newName)
        }
    }

    fun deleteCustomPreset(presetId: String) {
        viewModelScope.launch {
            repository.deleteCustomPreset(presetId)
        }
    }

    fun clearDeviceProfile(deviceKey: String) {
        viewModelScope.launch {
            repository.clearDeviceProfile(deviceKey)
        }
    }

    private fun commitDragSnapshot(gains: List<Float>, nowMs: Long) {
        lastWriteTimeMs = nowMs
        dirtyAfterLastWrite = false
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setProfileGains(
                gains = gains,
                presetId = EqualizerPresets.CUSTOM_ID,
                deviceKey = deviceKey
            )
        }
    }

    private companion object {
        const val DRAG_THROTTLE_MS = 150L
    }
}
