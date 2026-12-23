package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.deeplink.LinkPreviewResolver
import com.lin0721.linmusic.core.deeplink.LinkPreviewState
import com.lin0721.linmusic.core.deeplink.NeteaseLink
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchSuggestion
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.songquality.SongQualityCache
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchSuggestion
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.SearchInputState
import com.lin0721.linmusic.feature.search.ui.SearchLinkHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val SONG_HIT_LIMIT = 2
private const val SUGGESTION_DEBOUNCE_MS = 300L
private const val SUGGESTION_CACHE_CAPACITY = 60
private const val SUGGESTION_CACHE_TTL_MS = 120_000L
private const val MAX_ALBUM_COVER_CACHE_SIZE = 200

private data class SuggestionCacheKey(
    val platform: MusicPlatform,
    val normalizedQuery: String
)

private data class CachedSuggestions(
    val suggestions: List<SearchSuggestion>,
    val artistEntityIds: Map<Long, String>,
    val albumEntityIds: Map<Long, String>,
    val cachedAtMs: Long
)

// 托管搜索输入态、防抖联想、LRU 联想缓存、专辑封面补全、歌曲直达与链接识别
class SearchInputStore(
    private val scope: CoroutineScope,
    private val repository: SearchRepository,
    private val linkPreviewResolver: LinkPreviewResolver?,
    private val songQualityCache: SongQualityCache?,
    private val platformSearchRouter: PlatformSearchRouter?,
    private val platformAlbumRepository: PlatformAlbumRepository?,
    private val enabledPlatforms: StateFlow<Set<MusicPlatform>>,
    private val onUnifiedTracksDiscovered: (Map<Long, UnifiedTrack>) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    private val _inputState = MutableStateFlow(SearchInputState())
    val inputState: StateFlow<SearchInputState> = _inputState.asStateFlow()

    // 桌面端下拉浮层才需要输入时的歌曲命中卡片，其余端不额外发请求
    var songHitsEnabled: Boolean = false

    private var suggestionEnabled = true
    private var suggestJob: Job? = null
    private var albumCoverJob: Job? = null
    private var hitsJob: Job? = null
    private var linkResolveJob: Job? = null

    private val suggestionCacheMutex = Mutex()
    private val suggestionCache = LinkedHashMap<SuggestionCacheKey, CachedSuggestions>()

    private val albumCoverCacheMutex = Mutex()
    private val albumCoverCache = LinkedHashMap<Long, String>()

    fun updateQuery(newQuery: String, platform: MusicPlatform) {
        _inputState.update { it.copy(query = newQuery, platform = platform) }
        requestSuggestions(newQuery, platform)
        requestLinkDetection(newQuery)
    }

    fun refreshSuggestionsAndLinks(platform: MusicPlatform) {
        val query = _inputState.value.query
        requestSuggestions(query, platform)
        requestLinkDetection(query)
    }

    fun onPlatformChanged(platform: MusicPlatform, isTyping: Boolean) {
        _inputState.update { it.copy(platform = platform) }
        val query = _inputState.value.query
        if (isTyping && query.isNotBlank()) {
            requestSuggestions(query, platform)
        }
    }

    fun onSuggestionEnabledChanged(enabled: Boolean, isTyping: Boolean, platform: MusicPlatform) {
        suggestionEnabled = enabled
        if (!enabled || isTyping) {
            requestSuggestions(_inputState.value.query, platform)
        }
    }

    fun commitQuery(keyword: String, platform: MusicPlatform) {
        cancelPendingJobs()
        _inputState.update { SearchInputState(query = keyword, platform = platform) }
    }

    fun reset(platform: MusicPlatform) {
        cancelPendingJobs()
        _inputState.update { SearchInputState(platform = platform) }
    }

    private fun cancelPendingJobs() {
        suggestJob?.cancel()
        albumCoverJob?.cancel()
        hitsJob?.cancel()
        linkResolveJob?.cancel()
    }

    private fun isNativeActive(platform: MusicPlatform): Boolean =
        platform.usesPlatformRepository && platform in enabledPlatforms.value && platformSearchRouter != null

    private fun requestSuggestions(query: String, platform: MusicPlatform) {
        suggestJob?.cancel()
        albumCoverJob?.cancel()
        hitsJob?.cancel()
        val useNative = isNativeActive(platform)
        if (query.isBlank() || !suggestionEnabled || (!useNative && NeteaseLink.containsRecognizableLink(query))) {
            _inputState.update { state ->
                if (state.query != query) {
                    state
                } else {
                    state.copy(
                        suggestions = emptyList(),
                        suggestionQuery = "",
                        songHits = emptyList(),
                        songHitsQuery = "",
                        platform = platform,
                        suggestionArtistEntityIds = emptyMap(),
                        suggestionAlbumEntityIds = emptyMap(),
                        songHitTrackIds = emptyMap()
                    )
                }
            }
            return
        }

        val sourcePlatform = if (useNative) platform else MusicPlatform.NETEASE
        val normalizedQuery = query.trim().lowercase()

        if (useNative) {
            val router = platformSearchRouter!!
            suggestJob = scope.launch {
                val cached = getCachedSuggestions(sourcePlatform, normalizedQuery)
                if (cached != null) {
                    applySuggestionsResult(
                        query = query,
                        expectedPlatform = platform,
                        suggestions = cached.suggestions,
                        artistIds = cached.artistEntityIds,
                        albumIds = cached.albumEntityIds
                    )
                    return@launch
                }

                delay(SUGGESTION_DEBOUNCE_MS)
                router.getSuggestions(platform, query).firstOrNull()?.onSuccess { unified ->
                    val artistIds = mutableMapOf<Long, String>()
                    val albumIds = mutableMapOf<Long, String>()
                    val mapped = unified.map { item ->
                        when (item) {
                            is UnifiedSearchSuggestion.Keyword -> SearchSuggestion.Keyword(
                                text = item.text,
                                tag = item.tag,
                                tagUrl = item.tagUrl,
                                highlights = item.highlights
                            )
                            is UnifiedSearchSuggestion.SongMatch -> SearchSuggestion.SongMatch(
                                track = item.track.toDisplayTrack(),
                                text = item.text,
                                tag = item.tag,
                                highlights = item.highlights
                            )
                            is UnifiedSearchSuggestion.ArtistMatch -> {
                                val leg = item.id.toDeterministicLegacyId()
                                artistIds[leg] = item.id.canonical
                                SearchSuggestion.ArtistMatch(leg, item.text, item.avatarUrl)
                            }
                            is UnifiedSearchSuggestion.AlbumMatch -> {
                                val leg = item.id.toDeterministicLegacyId()
                                albumIds[leg] = item.id.canonical
                                SearchSuggestion.AlbumMatch(leg, item.text, item.artistName, item.coverUrl)
                            }
                        }
                    }
                    putCachedSuggestions(
                        sourcePlatform,
                        normalizedQuery,
                        CachedSuggestions(mapped, artistIds, albumIds, nowMs())
                    )
                    applySuggestionsResult(
                        query = query,
                        expectedPlatform = platform,
                        suggestions = mapped,
                        artistIds = artistIds,
                        albumIds = albumIds
                    )
                }
            }
            if (songHitsEnabled) {
                hitsJob = scope.launch {
                    delay(SUGGESTION_DEBOUNCE_MS)
                    router.search(platform, query, UnifiedSearchType.SONG, offset = 0, limit = SONG_HIT_LIMIT)
                        .firstOrNull()
                        ?.onSuccess { page ->
                            val additions = LinkedHashMap<Long, UnifiedTrack>()
                            val unifiedHits = page.items.filterIsInstance<UnifiedSearchResultItem.SongItem>().map { it.track }
                            val hitTrackIds = LinkedHashMap<Long, TrackId>()
                            val tracks = unifiedHits.map { unified ->
                                val d = unified.toDisplayTrack()
                                additions[d.id] = unified
                                hitTrackIds[d.id] = unified.id
                                d
                            }
                            if (unifiedHits.isNotEmpty()) {
                                songQualityCache?.prefetchTracks(platform, unifiedHits)
                            }
                            if (additions.isNotEmpty()) onUnifiedTracksDiscovered(additions)
                            _inputState.update { state ->
                                if (state.query != query || state.platform != platform) {
                                    state
                                } else {
                                    state.copy(
                                        songHits = tracks,
                                        songHitsQuery = query,
                                        songHitTrackIds = hitTrackIds
                                    )
                                }
                            }
                        }
                }
            }
            return
        }

        // 网易云及外部平台（QQ/酷我/插件）统一走网易云联想，同时保留 inputState.platform 为当前选中平台
        suggestJob = scope.launch {
            val cached = getCachedSuggestions(sourcePlatform, normalizedQuery)
            if (cached != null) {
                val cachedApplied = applyCachedAlbumCovers(cached.suggestions)
                val applied = applySuggestionsResult(
                    query = query,
                    expectedPlatform = platform,
                    suggestions = cachedApplied,
                    artistIds = cached.artistEntityIds,
                    albumIds = cached.albumEntityIds
                )
                if (applied) {
                    launchMissingAlbumCoverEnrichment(query, platform, cachedApplied)
                }
                return@launch
            }

            delay(SUGGESTION_DEBOUNCE_MS)
            repository.getSuggestions(query).firstOrNull()?.onSuccess { suggestions ->
                putCachedSuggestions(
                    sourcePlatform,
                    normalizedQuery,
                    CachedSuggestions(suggestions, emptyMap(), emptyMap(), nowMs())
                )
                val cachedApplied = applyCachedAlbumCovers(suggestions)
                val applied = applySuggestionsResult(
                    query = query,
                    expectedPlatform = platform,
                    suggestions = cachedApplied,
                    artistIds = emptyMap(),
                    albumIds = emptyMap()
                )
                if (applied) {
                    launchMissingAlbumCoverEnrichment(query, platform, cachedApplied)
                }
            }
        }
        if (songHitsEnabled) {
            hitsJob = scope.launch {
                delay(SUGGESTION_DEBOUNCE_MS)
                repository.search(query, SearchType.SONG, offset = 0, limit = SONG_HIT_LIMIT)
                    .firstOrNull()
                    ?.onSuccess { page ->
                        val tracks = page.items.filterIsInstance<SearchResultItem.SongItem>().map { it.track }
                        if (tracks.isNotEmpty()) songQualityCache?.prefetch(tracks)
                        _inputState.update { state ->
                            if (state.query != query || state.platform != platform) {
                                state
                            } else {
                                state.copy(
                                    songHits = tracks,
                                    songHitsQuery = query,
                                    songHitTrackIds = emptyMap()
                                )
                            }
                        }
                    }
            }
        }
    }

    private fun applySuggestionsResult(
        query: String,
        expectedPlatform: MusicPlatform,
        suggestions: List<SearchSuggestion>,
        artistIds: Map<Long, String>,
        albumIds: Map<Long, String>
    ): Boolean {
        var applied = false
        _inputState.update { state ->
            if (state.query != query || state.platform != expectedPlatform) {
                state
            } else {
                applied = true
                state.copy(
                    suggestions = suggestions,
                    suggestionQuery = query,
                    suggestionArtistEntityIds = artistIds,
                    suggestionAlbumEntityIds = albumIds
                )
            }
        }
        return applied
    }

    private suspend fun getCachedSuggestions(
        platform: MusicPlatform,
        normalizedQuery: String
    ): CachedSuggestions? {
        if (normalizedQuery.isEmpty()) return null
        val key = SuggestionCacheKey(platform, normalizedQuery)
        val currentTime = nowMs()
        return suggestionCacheMutex.withLock {
            val entry = suggestionCache.remove(key) ?: return@withLock null
            if (currentTime - entry.cachedAtMs > SUGGESTION_CACHE_TTL_MS) {
                return@withLock null
            }
            suggestionCache[key] = entry
            entry
        }
    }

    private suspend fun putCachedSuggestions(
        platform: MusicPlatform,
        normalizedQuery: String,
        entry: CachedSuggestions
    ) {
        if (normalizedQuery.isEmpty()) return
        val key = SuggestionCacheKey(platform, normalizedQuery)
        suggestionCacheMutex.withLock {
            suggestionCache.remove(key)
            while (suggestionCache.size >= SUGGESTION_CACHE_CAPACITY) {
                val oldestKey = suggestionCache.keys.firstOrNull() ?: break
                suggestionCache.remove(oldestKey)
            }
            suggestionCache[key] = entry
        }
    }

    private suspend fun applyCachedAlbumCovers(suggestions: List<SearchSuggestion>): List<SearchSuggestion> {
        val hasMissing = suggestions.any { it is SearchSuggestion.AlbumMatch && it.coverUrl.isBlank() && it.id > 0L }
        if (!hasMissing) return suggestions
        return albumCoverCacheMutex.withLock {
            suggestions.map { item ->
                if (item is SearchSuggestion.AlbumMatch && item.coverUrl.isBlank() && item.id > 0L) {
                    val cached = getAlbumCoverCacheLocked(item.id)
                    if (cached != null) item.copy(coverUrl = cached) else item
                } else {
                    item
                }
            }
        }
    }

    private fun launchMissingAlbumCoverEnrichment(
        query: String,
        expectedPlatform: MusicPlatform,
        suggestions: List<SearchSuggestion>
    ) {
        val albumRepo = platformAlbumRepository ?: return
        val missingIds = suggestions.asSequence()
            .filterIsInstance<SearchSuggestion.AlbumMatch>()
            .filter { it.coverUrl.isBlank() && it.id > 0L }
            .map { it.id }
            .distinct()
            .toList()
        if (missingIds.isEmpty()) return

        albumCoverJob?.cancel()
        albumCoverJob = scope.launch {
            coroutineScope {
                missingIds.forEach { albumId ->
                    launch {
                        fetchAndApplyAlbumCover(albumRepo, query, expectedPlatform, albumId)
                    }
                }
            }
        }
    }

    private suspend fun fetchAndApplyAlbumCover(
        albumRepo: PlatformAlbumRepository,
        query: String,
        expectedPlatform: MusicPlatform,
        albumId: Long
    ) {
        val coverUrl = try {
            albumRepo.getAlbumDetail(AlbumId.netease(albumId))
                .firstOrNull()
                ?.getOrNull()
                ?.coverUrl
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return

        albumCoverCacheMutex.withLock {
            putAlbumCoverCacheLocked(albumId, coverUrl)
        }

        // 仅回写同一查询与平台下的联想结果，防止旧请求覆盖新输入
        _inputState.update { state ->
            if (state.suggestionQuery != query || state.query != query || state.platform != expectedPlatform) {
                state
            } else {
                var changed = false
                val updated = state.suggestions.map { item ->
                    if (item is SearchSuggestion.AlbumMatch && item.id == albumId && item.coverUrl != coverUrl) {
                        changed = true
                        item.copy(coverUrl = coverUrl)
                    } else {
                        item
                    }
                }
                if (changed) state.copy(suggestions = updated) else state
            }
        }
    }

    private fun getAlbumCoverCacheLocked(albumId: Long): String? {
        val cached = albumCoverCache.remove(albumId) ?: return null
        albumCoverCache[albumId] = cached
        return cached
    }

    private fun putAlbumCoverCacheLocked(albumId: Long, coverUrl: String) {
        if (coverUrl.isBlank()) return
        albumCoverCache.remove(albumId)
        if (albumCoverCache.size >= MAX_ALBUM_COVER_CACHE_SIZE) {
            albumCoverCache.keys.firstOrNull()?.let(albumCoverCache::remove)
        }
        albumCoverCache[albumId] = coverUrl
    }

    private fun requestLinkDetection(query: String) {
        linkResolveJob?.cancel()
        if (query.isBlank()) {
            _inputState.update { if (it.query != query) it else it.copy(linkHit = null) }
            return
        }
        val direct = NeteaseLink.target(query)
        val shortLink = if (direct == null) NeteaseLink.shortLink(query) else null
        if (direct == null && shortLink == null) {
            _inputState.update { if (it.query != query) it else it.copy(linkHit = null) }
            return
        }
        if (direct != null) {
            _inputState.update {
                if (it.query != query) it
                else it.copy(linkHit = SearchLinkHit(query, direct, LinkPreviewState.Loading))
            }
        } else {
            _inputState.update { if (it.query != query) it else it.copy(linkHit = null) }
        }
        linkResolveJob = scope.launch {
            val target = direct ?: run {
                delay(150)
                NeteaseLink.resolve(shortLink!!) ?: return@launch
            }
            if (_inputState.value.query != query) return@launch
            if (direct == null) {
                _inputState.update {
                    if (it.query != query) it
                    else it.copy(linkHit = SearchLinkHit(query, target, LinkPreviewState.Loading))
                }
            }
            val preview = linkPreviewResolver?.resolve(target)
            _inputState.update {
                if (it.query != query) it
                else it.copy(
                    linkHit = SearchLinkHit(
                        query = query,
                        target = target,
                        previewState = if (preview != null) LinkPreviewState.Ready(preview) else LinkPreviewState.Failed
                    )
                )
            }
        }
    }
}
