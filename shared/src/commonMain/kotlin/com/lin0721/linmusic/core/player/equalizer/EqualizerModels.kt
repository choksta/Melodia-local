package com.lin0721.linmusic.core.player.equalizer

import com.lin0721.linmusic.core.i18n.AppI18n
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class EqualizerPreset(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("gains") val gains: List<Float>,
    @SerialName("frequencies") val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    @SerialName("qs") val qs: List<Float> = EqualizerBands.DEFAULT_QS,
    @SerialName("builtin") val builtin: Boolean = false
) {
    fun normalized(): EqualizerPreset = copy(
        id = id.trim(),
        name = name.trim(),
        gains = EqualizerBands.normalizeGains(gains),
        frequencies = EqualizerBands.normalizeFrequencies(frequencies),
        qs = EqualizerBands.normalizeQs(qs)
    )
}

@Serializable
data class EqualizerProfile(
    @SerialName("presetId") val presetId: String = EqualizerPresets.FLAT_ID,
    @SerialName("gains") val gains: List<Float> = EqualizerBands.FLAT_GAINS,
    @SerialName("frequencies") val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    @SerialName("qs") val qs: List<Float> = EqualizerBands.DEFAULT_QS
) {
    fun normalized(): EqualizerProfile = copy(
        presetId = presetId.ifBlank { EqualizerPresets.CUSTOM_ID },
        gains = EqualizerBands.normalizeGains(gains),
        frequencies = EqualizerBands.normalizeFrequencies(frequencies),
        qs = EqualizerBands.normalizeQs(qs)
    )

    val isFlat: Boolean
        get() = EqualizerBands.isFlat(gains)
}

data class EqualizerConfig(
    val enabled: Boolean = false,
    val customPresets: List<EqualizerPreset> = emptyList(),
    val profiles: Map<String, EqualizerProfile> = emptyMap(),
    val defaultProfile: EqualizerProfile = EqualizerProfile()
) {
    fun profileForDevice(deviceKey: String?): EqualizerProfile {
        if (deviceKey.isNullOrBlank()) return defaultProfile
        return profiles[deviceKey] ?: defaultProfile
    }
}

@Serializable
internal data class EqualizerProfilesPayload(
    @SerialName("defaultProfile") val defaultProfile: EqualizerProfile = EqualizerProfile(),
    @SerialName("profiles") val profiles: Map<String, EqualizerProfile> = emptyMap()
)

object EqualizerPresets {
    const val CUSTOM_ID = "custom"
    const val FLAT_ID = "flat"
    const val POP_ID = "pop"
    const val ROCK_ID = "rock"
    const val CLASSICAL_ID = "classical"
    const val JAZZ_ID = "jazz"
    const val DANCE_ID = "dance"
    const val VOCAL_ID = "vocal"
    const val BASS_BOOST_ID = "bass_boost"
    const val TREBLE_BOOST_ID = "treble_boost"

    private data class BuiltinSpec(
        val id: String,
        val gains: List<Float>,
        val labelProvider: () -> String
    )

    private val builtinSpecs: List<BuiltinSpec> = listOf(
        BuiltinSpec(FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f)) { AppI18n.current.player.audio.eqPresetFlat },
        BuiltinSpec(POP_ID, listOf(-1f, 2f, 4f, 2f, -1f)) { AppI18n.current.player.audio.eqPresetPop },
        BuiltinSpec(ROCK_ID, listOf(4f, 2f, -1f, 2f, 4f)) { AppI18n.current.player.audio.eqPresetRock },
        BuiltinSpec(CLASSICAL_ID, listOf(3f, 1f, 0f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetClassical },
        BuiltinSpec(JAZZ_ID, listOf(3f, 1f, -1f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetJazz },
        BuiltinSpec(DANCE_ID, listOf(5f, 3f, 0f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetDance },
        BuiltinSpec(VOCAL_ID, listOf(-2f, 0f, 3f, 3f, 1f)) { AppI18n.current.player.audio.eqPresetVocal },
        BuiltinSpec(BASS_BOOST_ID, listOf(6f, 4f, 0f, 0f, 0f)) { AppI18n.current.player.audio.eqPresetBassBoost },
        BuiltinSpec(TREBLE_BOOST_ID, listOf(0f, 0f, 0f, 3f, 6f)) { AppI18n.current.player.audio.eqPresetTrebleBoost }
    )

    fun builtins(): List<EqualizerPreset> = builtinSpecs.map { spec ->
        EqualizerPreset(
            id = spec.id,
            name = spec.labelProvider(),
            gains = spec.gains,
            builtin = true
        )
    }

    fun findBuiltin(presetId: String): EqualizerPreset? =
        builtinSpecs.firstOrNull { it.id == presetId }?.let { spec ->
            EqualizerPreset(spec.id, spec.labelProvider(), spec.gains, builtin = true)
        }

    fun findPreset(presetId: String, customPresets: List<EqualizerPreset>): EqualizerPreset? =
        findBuiltin(presetId) ?: customPresets.firstOrNull { it.id == presetId }

    fun displayName(presetId: String, customPresets: List<EqualizerPreset>): String =
        findPreset(presetId, customPresets)?.name ?: AppI18n.current.player.audio.eqPresetCustom
}

// 预设与配置纯函数操作
object EqualizerMutations {
    fun addCustomPreset(
        presets: List<EqualizerPreset>,
        id: String,
        name: String,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS
    ): List<EqualizerPreset> {
        val cleanName = name.trim()
        val cleanId = id.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return presets
        if (EqualizerPresets.findBuiltin(cleanId) != null || cleanId == EqualizerPresets.CUSTOM_ID) return presets
        val created = EqualizerPreset(
            id = cleanId,
            name = cleanName,
            gains = EqualizerBands.normalizeGains(gains),
            frequencies = EqualizerBands.normalizeFrequencies(frequencies),
            qs = EqualizerBands.normalizeQs(qs),
            builtin = false
        )
        return presets.filterNot { it.id == cleanId } + created
    }

    fun renameCustomPreset(
        presets: List<EqualizerPreset>,
        id: String,
        newName: String
    ): List<EqualizerPreset> {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return presets
        return presets.map { preset ->
            if (preset.id == id && !preset.builtin) preset.copy(name = cleanName) else preset
        }
    }

    fun deleteCustomPreset(
        presets: List<EqualizerPreset>,
        id: String
    ): List<EqualizerPreset> = presets.filterNot { it.id == id && !it.builtin }

    fun detachDeletedPresetFromProfile(profile: EqualizerProfile, deletedPresetId: String): EqualizerProfile =
        if (profile.presetId == deletedPresetId) profile.copy(presetId = EqualizerPresets.CUSTOM_ID) else profile

    fun updateBandGain(profile: EqualizerProfile, bandIndex: Int, gainDb: Float): EqualizerProfile {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return profile
        val normalized = profile.normalized()
        val updated = normalized.gains.toMutableList()
        updated[bandIndex] = EqualizerBands.sanitizeGain(gainDb)
        return normalized.copy(presetId = EqualizerPresets.CUSTOM_ID, gains = updated)
    }

    fun updateBandFrequency(profile: EqualizerProfile, bandIndex: Int, freqHz: Int): EqualizerProfile {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return profile
        val normalized = profile.normalized()
        val updated = normalized.frequencies.toMutableList()
        updated[bandIndex] = EqualizerBands.clampBandFrequency(bandIndex, freqHz, normalized.frequencies)
        return normalized.copy(presetId = EqualizerPresets.CUSTOM_ID, frequencies = updated)
    }

    fun updateBandQ(profile: EqualizerProfile, bandIndex: Int, q: Float): EqualizerProfile {
        if (bandIndex !in 0 until EqualizerBands.BAND_COUNT) return profile
        val normalized = profile.normalized()
        val updated = normalized.qs.toMutableList()
        updated[bandIndex] = EqualizerBands.sanitizeQ(q, bandIndex)
        return normalized.copy(presetId = EqualizerPresets.CUSTOM_ID, qs = updated)
    }
}

object EqualizerJson {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val presetListSerializer = ListSerializer(EqualizerPreset.serializer())

    fun encodeCustomPresets(presets: List<EqualizerPreset>): String {
        val normalized = presets.filter { !it.builtin && it.id.isNotBlank() && it.name.isNotBlank() }
            .map { it.normalized().copy(builtin = false) }
        return json.encodeToString(presetListSerializer, normalized)
    }

    fun decodeCustomPresetsOrNull(raw: String): List<EqualizerPreset>? = try {
        json.decodeFromString(presetListSerializer, raw)
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .map { it.normalized().copy(builtin = false) }
    } catch (_: Exception) {
        null
    }

    internal fun encodeProfilesPayload(
        defaultProfile: EqualizerProfile,
        profiles: Map<String, EqualizerProfile>
    ): String {
        val payload = EqualizerProfilesPayload(
            defaultProfile = defaultProfile.normalized(),
            profiles = profiles.entries
                .filter { it.key.isNotBlank() }
                .associate { it.key to it.value.normalized() }
        )
        return json.encodeToString(EqualizerProfilesPayload.serializer(), payload)
    }

    internal fun decodeProfilesPayloadOrNull(raw: String): EqualizerProfilesPayload? = try {
        val decoded = json.decodeFromString(EqualizerProfilesPayload.serializer(), raw)
        EqualizerProfilesPayload(
            defaultProfile = decoded.defaultProfile.normalized(),
            profiles = decoded.profiles.entries
                .filter { it.key.isNotBlank() }
                .associate { it.key to it.value.normalized() }
        )
    } catch (_: Exception) {
        null
    }
}
