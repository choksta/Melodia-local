package com.lin0721.linmusic.core.aiguide

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Base64

internal const val CHAT_COMPLETIONS_SUFFIX = "/chat/completions"

internal fun normalizeAiGuideBaseUrl(rawUrl: String): String {
    var trimmed = rawUrl.trim().trimEnd('/')
    if (trimmed.endsWith(CHAT_COMPLETIONS_SUFFIX, ignoreCase = true)) {
        trimmed = trimmed.dropLast(CHAT_COMPLETIONS_SUFFIX.length).trimEnd('/')
    }
    return trimmed
}

internal fun resolveAiGuideEndpoint(rawBaseUrl: String, pathSuffix: String): String? {
    val base = normalizeAiGuideBaseUrl(rawBaseUrl)
    if (base.isEmpty()) return null
    val parsed = base.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "http" && parsed.scheme != "https") return null
    return base + pathSuffix
}

enum class AiGuideConfigField {
    BASE_URL,
    API_KEY,
    MODEL
}

data class AiGuideConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val autoGenerateOnTrackChange: Boolean = false,
    val provider: AiGuideProvider = AiGuideProvider.CUSTOM,
    val webSearch: Boolean = false
) {
    val missingField: AiGuideConfigField?
        get() = when {
            baseUrl.isBlank() -> AiGuideConfigField.BASE_URL
            provider.requiresApiKey && apiKey.isBlank() -> AiGuideConfigField.API_KEY
            model.isBlank() -> AiGuideConfigField.MODEL
            else -> null
        }

    val isConfigured: Boolean
        get() = missingField == null

    // 仅接受 http/https；规范化后补齐 /chat/completions
    fun endpointUrl(): String? = resolveAiGuideEndpoint(baseUrl, CHAT_COMPLETIONS_SUFFIX)
}

data class AiGuideCredential(
    val apiKey: String = "",
    val model: String = "",
    val baseUrl: String = ""
)

data class AiGuideSettings(
    val provider: AiGuideProvider = AiGuideProvider.DEEPSEEK,
    val credentials: Map<AiGuideProvider, AiGuideCredential> = emptyMap(),
    val autoGenerateOnTrackChange: Boolean = false,
    val webSearch: Boolean = false
) {
    fun credentialOf(provider: AiGuideProvider): AiGuideCredential =
        credentials[provider] ?: AiGuideCredential()

    fun toConfig(): AiGuideConfig {
        val cred = credentialOf(provider)
        val resolvedBaseUrl = if (provider == AiGuideProvider.CUSTOM) cred.baseUrl else provider.baseUrl
        return AiGuideConfig(
            baseUrl = resolvedBaseUrl,
            apiKey = cred.apiKey,
            model = cred.model,
            autoGenerateOnTrackChange = autoGenerateOnTrackChange,
            provider = provider,
            webSearch = webSearch
        )
    }
}

// 固定盐 XOR + Base64 可逆混淆，仅防止配置文件中 API Key 被明文直读
object SecretObfuscator {
    private val SALT = byteArrayOf(
        0x4D, 0x65, 0x6C, 0x6F, 0x64, 0x69, 0x61, 0x2D,
        0x41, 0x69, 0x47, 0x75, 0x69, 0x64, 0x65, 0x56,
        0x31, 0x21, 0x5A, 0x7E
    )

    fun encode(plain: String): String {
        if (plain.isEmpty()) return ""
        val xored = xor(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(xored)
    }

    fun decode(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return try {
            val bytes = Base64.getDecoder().decode(encoded)
            String(xor(bytes), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    private fun xor(bytes: ByteArray): ByteArray = ByteArray(bytes.size) { i ->
        (bytes[i].toInt() xor SALT[i % SALT.size].toInt()).toByte()
    }
}

class AiGuideConfigStore(
    private val dataStore: DataStore<Preferences>
) {
    private companion object {
        val KEY_PROVIDER = stringPreferencesKey("provider")
        val KEY_CUSTOM_BASE_URL = stringPreferencesKey("base_url_custom")
        val KEY_AUTO_GENERATE = booleanPreferencesKey("auto_generate_on_track_change")
        val KEY_WEB_SEARCH = booleanPreferencesKey("web_search")

        // 旧版单服务商键名，仅用于兼容读取与首次写入时迁移
        val KEY_LEGACY_BASE_URL = stringPreferencesKey("base_url")
        val KEY_LEGACY_API_KEY = stringPreferencesKey("api_key_obf")
        val KEY_LEGACY_MODEL = stringPreferencesKey("model")

        fun apiKeyKey(provider: AiGuideProvider) = stringPreferencesKey("api_key_obf_${provider.id}")
        fun modelKey(provider: AiGuideProvider) = stringPreferencesKey("model_${provider.id}")
    }

    val settings: Flow<AiGuideSettings> = dataStore.data.map { prefs ->
        parseSettings(prefs)
    }.distinctUntilChanged()

    val config: Flow<AiGuideConfig> = settings.map { it.toConfig() }.distinctUntilChanged()

    suspend fun selectProvider(provider: AiGuideProvider) {
        dataStore.edit { prefs ->
            migrateLegacyIfNeeded(prefs)
            prefs[KEY_PROVIDER] = provider.id
        }
    }

    // 只写指定服务商的键，避免切换服务商后迟到的防抖保存覆盖其他服务商凭据
    suspend fun saveCredential(provider: AiGuideProvider, credential: AiGuideCredential) {
        dataStore.edit { prefs ->
            migrateLegacyIfNeeded(prefs)
            writeCredential(prefs, provider, credential)
        }
    }

    suspend fun setAutoGenerate(enabled: Boolean) {
        dataStore.edit { prefs ->
            migrateLegacyIfNeeded(prefs)
            prefs[KEY_AUTO_GENERATE] = enabled
        }
    }

    suspend fun setWebSearch(enabled: Boolean) {
        dataStore.edit { prefs ->
            migrateLegacyIfNeeded(prefs)
            prefs[KEY_WEB_SEARCH] = enabled
        }
    }

    private fun writeCredential(
        prefs: MutablePreferences,
        provider: AiGuideProvider,
        credential: AiGuideCredential
    ) {
        prefs[apiKeyKey(provider)] = SecretObfuscator.encode(credential.apiKey.trim())
        prefs[modelKey(provider)] = credential.model.trim()
        if (provider == AiGuideProvider.CUSTOM) {
            prefs[KEY_CUSTOM_BASE_URL] = credential.baseUrl.trim()
        }
    }

    private fun parseSettings(prefs: Preferences): AiGuideSettings {
        val credentials = LinkedHashMap<AiGuideProvider, AiGuideCredential>()
        for (provider in AiGuideProvider.entries) {
            val apiKey = SecretObfuscator.decode(prefs[apiKeyKey(provider)].orEmpty())
            val model = prefs[modelKey(provider)].orEmpty()
            val baseUrl = if (provider == AiGuideProvider.CUSTOM) prefs[KEY_CUSTOM_BASE_URL].orEmpty() else ""
            if (apiKey.isNotEmpty() || model.isNotEmpty() || baseUrl.isNotEmpty()) {
                credentials[provider] = AiGuideCredential(apiKey = apiKey, model = model, baseUrl = baseUrl)
            }
        }
        val autoGenerate = prefs[KEY_AUTO_GENERATE] ?: false
        val webSearch = prefs[KEY_WEB_SEARCH] ?: false
        val storedProvider = prefs[KEY_PROVIDER]
        if (storedProvider != null) {
            return AiGuideSettings(
                provider = AiGuideProvider.fromId(storedProvider) ?: AiGuideProvider.DEEPSEEK,
                credentials = credentials,
                autoGenerateOnTrackChange = autoGenerate,
                webSearch = webSearch
            )
        }
        val legacy = readLegacy(prefs)
        if (legacy != null) {
            val (legacyProvider, legacyCredential) = legacy
            credentials[legacyProvider] = legacyCredential
            return AiGuideSettings(
                provider = legacyProvider,
                credentials = credentials,
                autoGenerateOnTrackChange = autoGenerate,
                webSearch = webSearch
            )
        }
        return AiGuideSettings(
            provider = AiGuideProvider.DEEPSEEK,
            credentials = credentials,
            autoGenerateOnTrackChange = autoGenerate,
            webSearch = webSearch
        )
    }

    private fun migrateLegacyIfNeeded(prefs: MutablePreferences) {
        val hasLegacy = prefs.contains(KEY_LEGACY_BASE_URL) ||
            prefs.contains(KEY_LEGACY_API_KEY) ||
            prefs.contains(KEY_LEGACY_MODEL)
        if (!hasLegacy) return
        if (prefs[KEY_PROVIDER] == null) {
            val legacy = readLegacy(prefs)
            if (legacy != null) {
                val (legacyProvider, legacyCredential) = legacy
                prefs[KEY_PROVIDER] = legacyProvider.id
                writeCredential(prefs, legacyProvider, legacyCredential)
            }
        }
        prefs.remove(KEY_LEGACY_BASE_URL)
        prefs.remove(KEY_LEGACY_API_KEY)
        prefs.remove(KEY_LEGACY_MODEL)
    }

    private fun readLegacy(prefs: Preferences): Pair<AiGuideProvider, AiGuideCredential>? {
        val legacyBaseUrl = prefs[KEY_LEGACY_BASE_URL].orEmpty()
        val legacyApiKey = SecretObfuscator.decode(prefs[KEY_LEGACY_API_KEY].orEmpty())
        val legacyModel = prefs[KEY_LEGACY_MODEL].orEmpty()
        if (legacyBaseUrl.isBlank() && legacyApiKey.isBlank() && legacyModel.isBlank()) {
            return null
        }
        val provider = if (legacyBaseUrl.isBlank()) {
            AiGuideProvider.CUSTOM
        } else {
            AiGuideProvider.fromBaseUrl(legacyBaseUrl)
        }
        return provider to AiGuideCredential(
            apiKey = legacyApiKey,
            model = legacyModel,
            baseUrl = if (provider == AiGuideProvider.CUSTOM) legacyBaseUrl else ""
        )
    }
}
