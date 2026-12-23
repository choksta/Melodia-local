package com.lin0721.linmusic.core.player.equalizer

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

// 均衡器状态与配置仓库，供播放引擎与后续界面层共用
class EqualizerRepository(
    private val settingsPreferences: SettingsPreferences
) {
    private val mutex = Mutex()

    private val _activeDeviceKey = MutableStateFlow<String?>(null)
    val activeDeviceKey: StateFlow<String?> = _activeDeviceKey.asStateFlow()

    private val _activeDeviceName = MutableStateFlow<String?>(null)
    val activeDeviceName: StateFlow<String?> = _activeDeviceName.asStateFlow()

    val config: Flow<EqualizerConfig> = settingsPreferences.eqConfig

    val activeProfile: Flow<EqualizerProfile> = combine(config, activeDeviceKey) { cfg, key ->
        cfg.profileForDevice(key)
    }.distinctUntilChanged()

    fun setActiveDevice(deviceKey: String?, deviceName: String? = null) {
        _activeDeviceKey.value = deviceKey?.takeIf { it.isNotBlank() }
        _activeDeviceName.value = deviceName?.takeIf { it.isNotBlank() }
    }

    suspend fun setEnabled(enabled: Boolean) {
        mutex.withLock {
            settingsPreferences.saveEqEnabled(enabled)
        }
    }

    suspend fun applyPreset(
        presetId: String,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val preset = EqualizerPresets.findPreset(presetId, cfg.customPresets) ?: return
            val targetProfile = EqualizerProfile(
                presetId = preset.id,
                gains = EqualizerBands.normalizeGains(preset.gains),
                frequencies = EqualizerBands.normalizeFrequencies(preset.frequencies),
                qs = EqualizerBands.normalizeQs(preset.qs)
            )
            saveTargetProfileLocked(cfg, deviceKey, targetProfile)
        }
    }

    suspend fun setBandGain(
        bandIndex: Int,
        gainDb: Float,
        deviceKey: String? = activeDeviceKey.value
    ) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            val updated = EqualizerMutations.updateBandGain(current, bandIndex, gainDb)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setBandFrequency(
        bandIndex: Int,
        freqHz: Int,
        deviceKey: String? = activeDeviceKey.value
    ) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            val updated = EqualizerMutations.updateBandFrequency(current, bandIndex, freqHz)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setBandQ(
        bandIndex: Int,
        q: Float,
        deviceKey: String? = activeDeviceKey.value
    ) {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            val updated = EqualizerMutations.updateBandQ(current, bandIndex, q)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setProfileGains(
        gains: List<Float>,
        presetId: String = EqualizerPresets.CUSTOM_ID,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey).normalized()
            val targetProfile = current.copy(
                presetId = presetId.ifBlank { EqualizerPresets.CUSTOM_ID },
                gains = EqualizerBands.normalizeGains(gains)
            )
            saveTargetProfileLocked(cfg, deviceKey, targetProfile)
        }
    }

    // 保存后直接设为该设备当前预设，与预设列表同一次写入
    suspend fun saveCustomPreset(
        name: String,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        deviceKey: String? = activeDeviceKey.value
    ): EqualizerPreset? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        return mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val existingIds = cfg.customPresets.mapTo(HashSet()) { it.id }
            var id: String
            do {
                id = "custom_${Random.nextInt(100_000, 999_999)}"
            } while (id in existingIds)
            val updated = EqualizerMutations.addCustomPreset(
                presets = cfg.customPresets,
                id = id,
                name = cleanName,
                gains = gains,
                frequencies = frequencies,
                qs = qs
            )
            val created = updated.firstOrNull { it.id == id } ?: return@withLock null
            val targetProfile = EqualizerProfile(
                presetId = created.id,
                gains = created.gains,
                frequencies = created.frequencies,
                qs = created.qs
            )
            val cleanKey = deviceKey?.takeIf { it.isNotBlank() }
            if (cleanKey == null) {
                settingsPreferences.saveEqPresetsAndProfiles(updated, targetProfile, cfg.profiles)
            } else {
                settingsPreferences.saveEqPresetsAndProfiles(updated, cfg.defaultProfile, cfg.profiles + (cleanKey to targetProfile))
            }
            created
        }
    }

    suspend fun renameCustomPreset(presetId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val updated = EqualizerMutations.renameCustomPreset(cfg.customPresets, presetId, cleanName)
            if (updated != cfg.customPresets) {
                settingsPreferences.saveEqCustomPresets(updated)
            }
        }
    }

    suspend fun deleteCustomPreset(presetId: String) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val updatedPresets = EqualizerMutations.deleteCustomPreset(cfg.customPresets, presetId)
            if (updatedPresets == cfg.customPresets) return
            val updatedDefault = EqualizerMutations.detachDeletedPresetFromProfile(cfg.defaultProfile, presetId)
            val updatedProfiles = cfg.profiles.mapValues { (_, profile) ->
                EqualizerMutations.detachDeletedPresetFromProfile(profile, presetId)
            }
            settingsPreferences.saveEqPresetsAndProfiles(updatedPresets, updatedDefault, updatedProfiles)
        }
    }

    suspend fun clearDeviceProfile(deviceKey: String) {
        if (deviceKey.isBlank()) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            if (deviceKey !in cfg.profiles) return
            val updatedProfiles = cfg.profiles - deviceKey
            settingsPreferences.saveEqProfiles(cfg.defaultProfile, updatedProfiles)
        }
    }

    private suspend fun saveTargetProfileLocked(
        cfg: EqualizerConfig,
        deviceKey: String?,
        profile: EqualizerProfile
    ) {
        val cleanKey = deviceKey?.takeIf { it.isNotBlank() }
        if (cleanKey == null) {
            settingsPreferences.saveEqProfiles(profile, cfg.profiles)
        } else {
            val updatedProfiles = cfg.profiles + (cleanKey to profile)
            settingsPreferences.saveEqProfiles(cfg.defaultProfile, updatedProfiles)
        }
    }
}
