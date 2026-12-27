package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.builtins.serializer

internal const val MAX_SYNC_TEXT_CHARS = 32_000
internal const val MAX_MANIFEST_ENTRIES = 5_000
private const val MAX_CLOCK_SKEW_MS = 5 * 60 * 1000L

// 只接受 AiGuideTrack.cacheKey 能产生的形式
private val SYNC_KEY = Regex("(ne_[1-9][0-9]{0,18}|local_[0-9a-f]{16})_(zh|en)")

class AiGuideRepository(
    configStore: AiGuideConfigStore,
    private val client: AiGuideClient,
    private val cache: MetadataCache,
    private val infoProvider: AiGuideTrackInfoProvider? = null,
    private val configFlow: Flow<AiGuideConfig> = configStore.config
) {
    private val _generatedKeys = MutableSharedFlow<String>(extraBufferCapacity = 16)

    // 本机新生成的缓存键；同步写入的条目不在其中
    val generatedKeys: SharedFlow<String> = _generatedKeys.asSharedFlow()

    suspend fun cached(track: AiGuideTrack, lang: ResolvedLanguage): String? =
        cache.read(track.cacheKey(lang), String.serializer())?.takeIf { it.isNotBlank() }

    suspend fun cacheSizeBytes(): Long = cache.sizeBytes()

    // 与写入共用缓存内部的锁
    suspend fun clearCache() = cache.clearAll()

    // 缓存键到更新时间，超出上限时保留最新的
    suspend fun syncManifest(): Map<String, Long> = cache.list()
        .filter { SYNC_KEY.matches(it.key) }
        .sortedByDescending { it.modifiedAtMs }
        .take(MAX_MANIFEST_ENTRIES)
        .associate { it.key to it.modifiedAtMs }

    suspend fun syncEntry(key: String): AiGuideSyncEntry? {
        if (!SYNC_KEY.matches(key)) return null
        val updatedAt = cache.modifiedAt(key) ?: return null
        val text = cache.read(key, String.serializer())?.takeIf(::isSyncableText) ?: return null
        return AiGuideSyncEntry(key, text, updatedAt)
    }

    // 对端数据不可信：非法条目丢弃，超前过多的时间钳到当前
    suspend fun applySynced(entry: AiGuideSyncEntry): Boolean {
        if (!SYNC_KEY.matches(entry.key) || !isSyncableText(entry.text) || entry.updatedAtMs <= 0L) return false
        val now = System.currentTimeMillis()
        val updatedAt = if (entry.updatedAtMs > now + MAX_CLOCK_SKEW_MS) now else entry.updatedAtMs
        return cache.writeIfNewer(entry.key, String.serializer(), entry.text, updatedAt)
    }

    private fun isSyncableText(text: String): Boolean = text.isNotBlank() && text.length <= MAX_SYNC_TEXT_CHARS

    fun generate(
        track: AiGuideTrack,
        lang: ResolvedLanguage,
        force: Boolean = false
    ): Flow<AiGuideState> = flow {
        if (track.title.isBlank()) {
            emit(AiGuideState.Error(AiGuideError.Parse))
            return@flow
        }
        val config = configFlow.first()
        if (!config.isConfigured) {
            emit(AiGuideState.NotConfigured)
            return@flow
        }
        val key = track.cacheKey(lang)
        if (!force) {
            val hit = cache.read(key, String.serializer())?.takeIf { it.isNotBlank() }
            if (hit != null) {
                emit(AiGuideState.Done(text = hit, fromCache = true))
                return@flow
            }
        }
        val webSearch = config.isWebSearchActive
        val source = track.infoSource?.takeIf { infoProvider != null }
        val searchQuery = if (webSearch && config.provider == AiGuideProvider.KIMI) {
            listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        } else {
            null
        }
        // 查资料期间先进入生成中状态
        if (source != null || searchQuery != null) emit(AiGuideState.Streaming(""))
        val (info, searchResults) = coroutineScope {
            val info = async { source?.let { infoProvider?.fetch(it) } ?: AiGuideTrackInfo() }
            val results = async { searchQuery?.let { client.searchKimi(config, it) }.orEmpty() }
            info.await() to results.await()
        }
        val searched = webSearch && (searchQuery == null || searchResults.isNotEmpty())
        val messages = AiGuidePrompt.build(track, lang, info, searched, searchResults)
        val buffer = StringBuilder()
        var failure: AiGuideError? = null
        fun visible(complete: Boolean): String {
            val raw = buffer.toString()
            return if (webSearch) AiGuideCitationCleaner.clean(raw, complete) else raw
        }
        client.stream(config, messages).collect { result ->
            result.fold(
                onSuccess = { delta ->
                    buffer.append(delta)
                    emit(AiGuideState.Streaming(visible(complete = false)))
                },
                onFailure = { e -> failure = e as? AiGuideError ?: AiGuideError.Network(e) }
            )
        }
        val error = failure
        val fullText = visible(complete = true)
        when {
            error != null -> emit(AiGuideState.Error(error))
            fullText.isBlank() -> emit(AiGuideState.Error(AiGuideError.Parse))
            else -> {
                // 旧版本可能带着超前的时间戳，重新生成的结果须比它新才能同步出去
                val previous = cache.modifiedAt(key) ?: 0L
                cache.write(key, String.serializer(), fullText, maxOf(System.currentTimeMillis(), previous + 1000))
                _generatedKeys.tryEmit(key)
                emit(AiGuideState.Done(text = fullText, fromCache = false))
            }
        }
    }
}
