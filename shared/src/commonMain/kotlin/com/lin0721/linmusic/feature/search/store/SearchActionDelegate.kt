package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.auth.LoginSyncResult
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.deeplink.LinkPreview
import com.lin0721.linmusic.core.deeplink.LinkPreviewResolver
import com.lin0721.linmusic.core.deeplink.SongLinkTarget
import com.lin0721.linmusic.core.deeplink.enqueueLinkQueueItemNext
import com.lin0721.linmusic.core.deeplink.enqueueLinkTrackNext
import com.lin0721.linmusic.core.deeplink.playLinkQueueItem
import com.lin0721.linmusic.core.deeplink.playLinkTrack
import com.lin0721.linmusic.core.deeplink.toFallbackQueueItem
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.librarystore.LibraryListStore
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.ArtistAvatarKey
import com.lin0721.linmusic.core.platform.repository.ArtistAvatarResolver
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRouter
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedUserPlaylist
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.songlike.SongLikeRepository
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.ExternalTrackResolver
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.PlaylistCollectItem
import com.lin0721.linmusic.feature.artist.data.ArtistRepository
import com.lin0721.linmusic.feature.playlist.domain.CollectionActionsDelegate
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.podcast.data.PodcastRepository
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgram
import com.lin0721.linmusic.feature.podcast.domain.playPodcastPrograms
import com.lin0721.linmusic.feature.podcast.domain.toQueueItem
import com.lin0721.linmusic.feature.search.data.SearchHistoryPreferences
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.ExternalSearchUiState
import com.lin0721.linmusic.feature.search.ui.SearchResultsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

// 承接搜索页的播放、插队、收藏/红心、关注订阅、链接直达、外源解析与登录同步动作
class SearchActionDelegate(
    private val scope: CoroutineScope,
    private val historyPreferences: SearchHistoryPreferences,
    private val playerManager: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    private val songCollectDelegate: SongCollectDelegate,
    private val loadLikedSongIdsUseCase: LoadLikedSongIdsUseCase,
    private val songLikeRepository: SongLikeRepository,
    private val syncProfileAfterLoginUseCase: SyncProfileAfterLoginUseCase,
    private val externalResolver: ExternalTrackResolver?,
    private val collectionActions: CollectionActionsDelegate?,
    private val artistRepository: ArtistRepository?,
    private val podcastRepository: PodcastRepository?,
    private val linkPreviewResolver: LinkPreviewResolver?,
    private val platformSearchRouter: PlatformSearchRouter?,
    private val platformArtistRouter: PlatformArtistRouter?,
    private val libraryListStore: LibraryListStore?,
    private val artistAvatarResolver: ArtistAvatarResolver?,
    private val enabledPlatforms: StateFlow<Set<MusicPlatform>>,
    private val selectedPlatform: StateFlow<MusicPlatform>,
    private val discoveryStore: SearchDiscoveryStore,
    private val inputStore: SearchInputStore,
    private val resultsStore: SearchResultsStore,
    private val onToast: suspend (String) -> Unit
) {

    private val _resolvingTrackKey = MutableStateFlow<String?>(null)
    val resolvingTrackKey: StateFlow<String?> = _resolvingTrackKey.asStateFlow()

    private var externalPlayJob: Job? = null

    private val searchSourceLabel: String
        get() = AppI18n.current.search.searchSourceLabel

    private val linkSourceLabel: String
        get() = AppI18n.current.common.linkSourceLabel

    private fun isNativeActive(platform: MusicPlatform): Boolean =
        platform.usesPlatformRepository && platform in enabledPlatforms.value && platformSearchRouter != null

    private fun Track.toQueueItem(): QueueItem =
        resultsStore.unifiedTracks.value[id]?.let(QueueItem::fromUnified)
            ?: QueueItem(id, name, ar.joinToString("/") { it.name }, al.picUrl)

    fun loadLikedSongIds() {
        scope.launch {
            loadLikedSongIdsUseCase()
        }
    }

    fun addTrackToPlayNext(track: Track) {
        playerManager.addToPlayNext(listOf(track.toQueueItem()))
        scope.launch { onToast(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun quickLike(songId: Long) {
        resolveTrackForCollect(songId)?.let { unified ->
            scope.launch {
                songCollectDelegate.quickLikeUnified(unified, legacySongId = songId) { onToast(it) }
            }
            return
        }
        scope.launch {
            songCollectDelegate.quickLike(songId) { onToast(it) }
        }
    }

    fun prepareCollectDialog(songId: Long) {
        resultsStore.unifiedTracks.value[songId]?.let { unified ->
            scope.launch {
                songCollectDelegate.prepareUnified(unified, songLikeRepository.likedSongIds.value) { onToast(it) }
            }
            return
        }
        searchedExternal(songId)?.let { return prepareExternalCollectDialog(it) }
        scope.launch {
            songCollectDelegate.prepare(songId, songLikeRepository.likedSongIds.value) { onToast(it) }
        }
    }

    fun savePlaylistCollection(songId: Long, items: List<PlaylistCollectItem>, silent: Boolean = false) {
        searchedExternal(songId)?.let { return saveExternalCollection(it, items, silent) }
        val unified = resolveTrackForCollect(songId)
        if (unified != null && (unified.platform != MusicPlatform.NETEASE || items.any { it.platform.usesPlatformRepository })) {
            scope.launch {
                songCollectDelegate.saveUnified(
                    track = unified,
                    items = items,
                    likedSongIds = songLikeRepository.likedSongIds.value,
                    onToast = onToast,
                    onLikedChanged = { songLikeRepository.syncLikedSongIds(it) },
                    silent = silent
                )
            }
            return
        }
        scope.launch {
            songCollectDelegate.save(
                songId = songId,
                items = items,
                silent = silent,
                likedSongIds = songLikeRepository.likedSongIds.value,
                onToast = onToast,
                onLikedChanged = { newLiked ->
                    songLikeRepository.syncLikedSongIds(newLiked)
                }
            )
        }
    }

    fun createPlaylistAndAddSong(name: String, songId: Long) {
        val unified = resultsStore.unifiedTracks.value[songId]
        if (unified != null) {
            val defaultPlatform = unified.platform.takeIf { it.usesPlatformRepository } ?: MusicPlatform.NETEASE
            createPlaylistAndAddSongForPlatform(defaultPlatform, name, songId)
            return
        }
        searchedExternal(songId)?.let { return createPlaylistAndAddExternal(name, it) }
        scope.launch {
            songCollectDelegate.createAndAdd(name, songId, songLikeRepository.likedSongIds.value) { onToast(it) }
        }
    }

    fun createPlaylistAndAddSongForPlatform(platform: MusicPlatform, name: String, songId: Long) {
        scope.launch {
            val unified = resolveTrackForCollect(songId)
            if ((unified != null && unified.platform != MusicPlatform.NETEASE) || platform.usesPlatformRepository) {
                val targetUnified = unified ?: UnifiedTrack(id = TrackId.netease(songId), name = "")
                songCollectDelegate.createAndAddUnified(
                    name = name,
                    track = targetUnified,
                    targetPlatform = platform,
                    likedSongIds = songLikeRepository.likedSongIds.value
                ) { onToast(it) }
            } else {
                songCollectDelegate.createAndAdd(name, songId, songLikeRepository.likedSongIds.value) { onToast(it) }
            }
        }
    }

    fun toggleLikeSong(songId: Long, like: Boolean) {
        scope.launch {
            val unified = resolveTrackForCollect(songId)
            val flow = if (unified != null) {
                songLikeRepository.likeTrack(
                    trackId = unified.id,
                    like = like,
                    title = unified.name,
                    kugouMeta = unified.kugouMeta,
                    legacyExternalId = songId,
                    track = unified
                )
            } else {
                songLikeRepository.likeSong(songId, like)
            }
            flow.collect { result ->
                result.onSuccess {
                    onToast(
                        if (like) AppI18n.current.search.toastAddedToLiked
                        else AppI18n.current.search.toastRemovedFromLiked
                    )
                }.onFailure { e ->
                    onToast(e.toUserMessage(resourceProvider))
                }
            }
        }
    }

    fun handleLoginSuccess(cookies: String) {
        scope.launch {
            when (syncProfileAfterLoginUseCase.syncAccount(cookies)) {
                is LoginSyncResult.Success -> {
                    onToast(AppI18n.current.search.toastLoginSyncing)
                    loadLikedSongIds()
                }
                LoginSyncResult.LimitReached -> onToast(AppI18n.current.common.onboardingAccountLimitReached(5))
                LoginSyncResult.Failed -> onToast(AppI18n.current.common.onboardingLoginFailed)
            }
        }
    }

    fun playLinkSong(songId: Long, cachedTrack: Track? = null, onOpened: (() -> Unit)? = null) {
        scope.launch {
            val track = cachedTrack
                ?: (linkPreviewResolver?.resolve(SongLinkTarget.Song(songId))?.track)
            if (track == null) {
                onToast(AppI18n.current.common.songUnavailable)
                return@launch
            }
            playerManager.playLinkTrack(track, linkSourceLabel)
            onOpened?.invoke()
        }
    }

    fun playLinkTarget(target: SongLinkTarget, cachedPreview: LinkPreview? = null, onOpened: (() -> Unit)? = null) {
        scope.launch {
            when (target) {
                is SongLinkTarget.Song -> {
                    val track = cachedPreview?.track
                        ?: linkPreviewResolver?.resolve(target)?.track
                    if (track == null) {
                        onToast(AppI18n.current.common.songUnavailable)
                        return@launch
                    }
                    playerManager.playLinkTrack(track, linkSourceLabel)
                }
                is SongLinkTarget.ExternalSong -> {
                    val item = cachedPreview?.queueItem
                        ?: linkPreviewResolver?.resolve(target)?.queueItem
                        ?: target.toFallbackQueueItem()
                    if (item == null) {
                        onToast(AppI18n.current.common.unsupportedOrExpiredLink)
                        return@launch
                    }
                    playerManager.playLinkQueueItem(item, linkSourceLabel)
                }
                is SongLinkTarget.Playlist, is SongLinkTarget.Artist, is SongLinkTarget.ExternalCollection -> return@launch
            }
            onOpened?.invoke()
        }
    }

    fun enqueueLinkSongNext(songId: Long, cachedTrack: Track? = null) {
        scope.launch {
            val track = cachedTrack
                ?: (linkPreviewResolver?.resolve(SongLinkTarget.Song(songId))?.track)
            if (track == null) {
                onToast(AppI18n.current.common.songUnavailable)
                return@launch
            }
            playerManager.enqueueLinkTrackNext(track)
            onToast(AppI18n.current.home.toastAddedToPlayNext)
        }
    }

    fun enqueueLinkTargetNext(target: SongLinkTarget, cachedPreview: LinkPreview? = null) {
        scope.launch {
            when (target) {
                is SongLinkTarget.Song -> {
                    val track = cachedPreview?.track
                        ?: linkPreviewResolver?.resolve(target)?.track
                    if (track == null) {
                        onToast(AppI18n.current.common.songUnavailable)
                        return@launch
                    }
                    playerManager.enqueueLinkTrackNext(track)
                    onToast(AppI18n.current.home.toastAddedToPlayNext)
                }
                is SongLinkTarget.ExternalSong -> {
                    val item = cachedPreview?.queueItem
                        ?: linkPreviewResolver?.resolve(target)?.queueItem
                        ?: target.toFallbackQueueItem()
                    if (item == null) {
                        onToast(AppI18n.current.common.unsupportedOrExpiredLink)
                        return@launch
                    }
                    playerManager.enqueueLinkQueueItemNext(item)
                    onToast(AppI18n.current.home.toastAddedToPlayNext)
                }
                is SongLinkTarget.Playlist, is SongLinkTarget.Artist, is SongLinkTarget.ExternalCollection -> Unit
            }
        }
    }

    fun playSongHit(track: Track) {
        val keyword = inputStore.inputState.value.query
        if (keyword.isNotBlank()) scope.launch { historyPreferences.addKeyword(keyword) }
        val item = resultsStore.unifiedTracks.value[track.id]?.let(QueueItem::fromUnified)
            ?: QueueItem(track.id, track.name, track.ar.joinToString { it.name }, track.al.picUrl)
        playerManager.playQueue(listOf(item), 0, searchSourceLabel)
    }

    // 点击后该行进入解析状态；解析期间重复点同一首忽略，点别的歌则取消上一首
    fun playExternalTrack(track: ExternalTrack) {
        val key = track.resolveKey
        if (_resolvingTrackKey.value == key) return
        externalPlayJob?.cancel()
        externalPlayJob = scope.launch {
            _resolvingTrackKey.value = key
            try {
                val playUrl = externalResolver?.resolve(track)
                if (playUrl == null) {
                    onToast(externalResolver?.explainFailure(track) ?: AppI18n.current.search.noAudioSourcePlugin)
                    return@launch
                }
                playerManager.playQueue(listOf(track.toQueueItem(playUrl)), 0, searchSourceLabel)
            } finally {
                if (_resolvingTrackKey.value == key) _resolvingTrackKey.value = null
            }
        }
    }

    // 不预先解析，轮到时由播放器解析，避免直链在排队期间过期
    fun addExternalToPlayNext(track: ExternalTrack) {
        playerManager.addToPlayNext(listOf(track.toQueueItem(null)))
        scope.launch { onToast(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun quickLikeExternal(track: ExternalTrack) {
        scope.launch {
            songCollectDelegate.quickLikeExternal(track) { onToast(it) }
        }
    }

    fun prepareExternalCollectDialog(track: ExternalTrack) {
        scope.launch {
            songCollectDelegate.prepareExternal(track) { onToast(it) }
        }
    }

    fun saveExternalCollection(track: ExternalTrack, items: List<PlaylistCollectItem>, silent: Boolean = false) {
        scope.launch {
            songCollectDelegate.saveExternal(track, items, silent) { onToast(it) }
        }
    }

    fun createPlaylistAndAddExternal(name: String, track: ExternalTrack) {
        scope.launch {
            songCollectDelegate.createAndAddExternal(name, track) { onToast(it) }
        }
    }

    fun playCollection(id: Long, isAlbum: Boolean) {
        val actions = collectionActions ?: return
        scope.launch { actions.play(id, isAlbum) { onToast(it) } }
    }

    fun playCollectionEntity(entityId: String, isAlbum: Boolean) {
        val actions = collectionActions ?: return
        scope.launch { actions.playEntity(entityId, isAlbum) { onToast(it) } }
    }

    fun addCollectionToPlayNext(id: Long, isAlbum: Boolean) {
        val actions = collectionActions ?: return
        scope.launch { actions.addToPlayNext(id, isAlbum) { onToast(it) } }
    }

    fun addCollectionEntityToPlayNext(entityId: String, isAlbum: Boolean) {
        val actions = collectionActions ?: return
        scope.launch { actions.addEntityToPlayNext(entityId, isAlbum) { onToast(it) } }
    }

    fun downloadCollection(id: Long, isAlbum: Boolean, level: String) {
        val actions = collectionActions ?: return
        scope.launch {
            actions.download(id, isAlbum, level, "search_collection_$id") { onToast(it) }
        }
    }

    fun downloadCollectionEntity(entityId: String, isAlbum: Boolean, level: String) {
        val actions = collectionActions ?: return
        scope.launch {
            actions.downloadEntity(entityId, isAlbum, level, "search_collection_$entityId") { onToast(it) }
        }
    }

    fun subscribePlaylist(playlistId: Long) {
        val actions = collectionActions ?: return
        val optimistic = findSearchNeteasePlaylist(playlistId)
        scope.launch { actions.subscribePlaylist(playlistId, optimisticItem = optimistic) { onToast(it) } }
    }

    fun subscribePlaylistEntity(entityId: String) {
        val actions = collectionActions ?: return
        val optimistic = findSearchEntityPlaylist(entityId)
        scope.launch { actions.subscribeEntity(entityId, optimisticItem = optimistic) { onToast(it) } }
    }

    suspend fun isArtistFollowed(artistId: Long, entityId: String? = null): Boolean? {
        val parsed = entityId?.let(ArtistId::parseOrNull)
        if (parsed != null && parsed.platform.usesPlatformRepository) {
            return platformArtistRouter?.checkArtistFollowed(parsed)?.firstOrNull()?.getOrNull()
        }
        return artistRepository?.checkArtistFollowed(artistId)?.firstOrNull()?.getOrNull()
    }

    fun setArtistFollowed(artistId: Long, follow: Boolean, entityId: String? = null) {
        val parsed = entityId?.let(ArtistId::parseOrNull)
        if (parsed != null && parsed.platform.usesPlatformRepository) {
            val router = platformArtistRouter ?: return
            val optimistic = if (follow) findSearchArtist(artistId, parsed) else null
            scope.launch {
                val account = userPreferences.activeAccountOf(parsed.platform).firstOrNull()
                val result = if (account != null && libraryListStore != null) {
                    libraryListStore.setArtistFollowed(
                        accountId = account.accountId,
                        artistId = parsed,
                        follow = follow,
                        optimisticItem = optimistic
                    ) {
                        router.subscribeArtist(parsed, follow).first()
                    }
                } else {
                    router.subscribeArtist(parsed, follow).firstOrNull()
                }
                result?.fold(
                    onSuccess = {
                        val s = AppI18n.current.search
                        onToast(if (follow) s.toastFollowed else s.toastUnfollowed)
                    },
                    onFailure = { onToast(it.toUserMessage(resourceProvider)) }
                )
            }
            return
        }
        val repo = artistRepository ?: return
        val neteaseArtistId = ArtistId.netease(artistId)
        val optimistic = if (follow) findSearchArtist(artistId, neteaseArtistId) else null
        scope.launch {
            val uid = userPreferences.userProfile.firstOrNull()?.uid
            val result = if (uid != null && libraryListStore != null) {
                libraryListStore.setArtistFollowed(
                    accountId = AccountId.netease(uid),
                    artistId = neteaseArtistId,
                    follow = follow,
                    optimisticItem = optimistic
                ) { repo.subscribeArtist(artistId, follow).first() }
            } else {
                repo.subscribeArtist(artistId, follow).firstOrNull()
            }
            result?.fold(
                onSuccess = {
                    val s = AppI18n.current.search
                    onToast(if (follow) s.toastFollowed else s.toastUnfollowed)
                },
                onFailure = { onToast(it.toUserMessage(resourceProvider)) }
            )
        }
    }

    suspend fun isRadioSubscribed(radioId: Long): Boolean? =
        podcastRepository?.getRadioDetail(radioId)?.firstOrNull()?.getOrNull()?.subscribed

    fun setRadioSubscribed(radioId: Long, subscribe: Boolean) {
        val repo = podcastRepository ?: return
        scope.launch {
            repo.setRadioSubscribed(radioId, subscribe).firstOrNull()?.fold(
                onSuccess = {
                    val s = AppI18n.current.search
                    onToast(if (subscribe) s.toastSubscribed else s.toastUnsubscribed)
                },
                onFailure = { onToast(it.toUserMessage(resourceProvider)) }
            )
        }
    }

    fun addProgramToPlayNext(program: PodcastProgram) {
        playerManager.addToPlayNext(listOf(program.toQueueItem()))
        scope.launch { onToast(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun playFeaturedTrack() {
        val track = discoveryStore.featuredTrack.value ?: return
        val item = QueueItem(track.id, track.name, track.ar.joinToString { it.name }, track.al.picUrl)
        playerManager.playQueue(listOf(item), 0, searchSourceLabel)
    }

    fun playSong(track: Track) {
        val activePlatform = selectedPlatform.value
        val state = if (isNativeActive(activePlatform)) {
            val type = resultsStore.selectedTypeOf(activePlatform).value
            resultsStore.resultsByTypeOf(activePlatform).getValue(type).value
        } else {
            val activeType = if (resultsStore.selectedType.value == SearchType.LYRIC) SearchType.LYRIC else SearchType.SONG
            resultsStore.resultsByType.getValue(activeType).value
        }
        if (state !is SearchResultsUiState.Success) {
            playerManager.playQueue(listOf(track.toQueueItem()), 0, searchSourceLabel)
            return
        }
        val tracks = state.items.mapNotNull { item ->
            when (item) {
                is SearchResultItem.SongItem -> item.track
                is SearchResultItem.LyricItem -> item.track
                else -> null
            }
        }
        val queueItems = tracks.map { t ->
            resultsStore.unifiedTracks.value[t.id]?.let(QueueItem::fromUnified)
                ?: QueueItem(t.id, t.name, t.ar.joinToString { it.name }, t.al.picUrl)
        }
        val startIndex = tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playerManager.playQueue(queueItems, startIndex, searchSourceLabel)
    }

    suspend fun resolveArtistAvatars(keys: List<ArtistAvatarKey>): Map<String, String> =
        artistAvatarResolver?.resolveAvatars(keys).orEmpty()

    fun playProgram(program: PodcastProgram) {
        val state = resultsStore.resultsByType.getValue(SearchType.PROGRAM).value
        if (state !is SearchResultsUiState.Success) return
        val programs = state.items.filterIsInstance<SearchResultItem.ProgramItem>().map { it.program }
        val startIndex = programs.indexOfFirst { it.id == program.id }.coerceAtLeast(0)
        playerManager.playPodcastPrograms(programs, startIndex, emptyMap())
    }

    private fun resolveTrackForCollect(songId: Long): UnifiedTrack? {
        resultsStore.unifiedTracks.value[songId]?.let { return it }
        searchedExternal(songId)?.let { return it.toUnified() }
        if (songId <= 0L) return null
        val songFromResults = (resultsStore.resultsByType[SearchType.SONG]?.value as? SearchResultsUiState.Success)
            ?.items
            ?.asSequence()
            ?.filterIsInstance<SearchResultItem.SongItem>()
            ?.firstOrNull { it.track.id == songId }
            ?.track
            ?: inputStore.inputState.value.songHits.firstOrNull { it.id == songId }
            ?: discoveryStore.featuredTrack.value?.takeIf { it.id == songId }
        return songFromResults?.toUnified()
    }

    private fun searchedExternal(songId: Long): ExternalTrack? {
        if (songId >= 0L) return null
        return resultsStore.externalResults.values.asSequence()
            .mapNotNull { (it.value as? ExternalSearchUiState.Success)?.tracks }
            .flatten()
            .firstOrNull { it.queueSongId == songId }
    }

    private fun ExternalTrack.toQueueItem(playUrl: String?) = QueueItem(
        songId = queueSongId,
        title = name,
        artist = artists,
        coverUrl = coverUrl,
        localUri = playUrl,
        external = this
    )

    private fun findSearchNeteasePlaylist(playlistId: Long): UnifiedUserPlaylist? {
        val playlist = resultsStore.resultsByType.values.asSequence()
            .mapNotNull { it.value as? SearchResultsUiState.Success }
            .flatMap { it.items.asSequence() }
            .filterIsInstance<SearchResultItem.PlaylistItem>()
            .firstOrNull { it.playlist.id == playlistId }
            ?.playlist ?: return null
        return UnifiedUserPlaylist(
            id = PlaylistId.netease(playlist.id),
            name = playlist.name,
            coverUrl = playlist.coverImgUrl,
            playCount = playlist.playCount,
            trackCount = playlist.trackCount,
            ownerId = playlist.creator?.userId?.takeIf { it > 0L }?.let { AccountId.netease(it) },
            creator = playlist.creator?.toUnified(MusicPlatform.NETEASE),
            isCollected = true
        )
    }

    private fun findSearchEntityPlaylist(entityId: String): UnifiedUserPlaylist? {
        val pid = PlaylistId.parseOrNull(entityId) ?: return null
        pid.neteaseIdOrNull()?.let { return findSearchNeteasePlaylist(it) }
        if (!pid.platform.usesPlatformRepository) return null
        for (flow in resultsStore.resultsByTypeOf(pid.platform).values) {
            val success = flow.value as? SearchResultsUiState.Success ?: continue
            val matched = success.items.asSequence()
                .filterIsInstance<SearchResultItem.PlaylistItem>()
                .firstOrNull { success.entityIds[it.stableKey] == entityId }
                ?.playlist
            if (matched != null) {
                return UnifiedUserPlaylist(
                    id = pid,
                    name = matched.name,
                    coverUrl = matched.coverImgUrl,
                    playCount = matched.playCount,
                    trackCount = matched.trackCount,
                    creator = matched.creator?.toUnified(pid.platform),
                    isCollected = true
                )
            }
        }
        return null
    }

    private fun findSearchArtist(artistId: Long, targetId: ArtistId): UnifiedArtist? {
        val flows = if (targetId.platform.usesPlatformRepository) {
            resultsStore.resultsByTypeOf(targetId.platform).values
        } else {
            resultsStore.resultsByType.values
        }
        for (flow in flows) {
            val success = flow.value as? SearchResultsUiState.Success ?: continue
            val artistItems = success.items.asSequence().filterIsInstance<SearchResultItem.ArtistItem>()
            val matched = if (targetId.platform.usesPlatformRepository) {
                artistItems.firstOrNull { success.entityIds[it.stableKey] == targetId.canonical }
                    ?: artistId.takeIf { it > 0L }?.let { id -> artistItems.firstOrNull { it.artist.id == id } }
            } else {
                artistItems.firstOrNull { it.artist.id == artistId }
            }?.artist
            if (matched != null) {
                return UnifiedArtist(
                    id = targetId,
                    name = matched.name,
                    avatarUrl = matched.picUrl,
                    picUrl = matched.picUrl
                )
            }
        }
        return null
    }
}
