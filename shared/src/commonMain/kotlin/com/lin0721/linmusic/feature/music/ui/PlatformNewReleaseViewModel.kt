package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSong
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset

// 供关注新发与新歌新碟页共用的专辑播放状态与切换逻辑
internal class PlatformAlbumPlaybackHelper(
    private val playbackController: PlaybackController,
    private val startedAlbum: MutableStateFlow<Pair<AlbumId, Set<TrackId>>?>
) {
    fun currentAlbumId(): AlbumId? {
        val (albumId, trackIds) = startedAlbum.value ?: return null
        val current = playbackController.currentQueueItem.value ?: return null
        return albumId.takeIf { current.effectiveTrackId in trackIds }
    }

    suspend fun togglePlayAlbum(
        albumId: AlbumId,
        albumName: String,
        resolveTracks: suspend () -> List<UnifiedTrack>?
    ) {
        if (currentAlbumId() == albumId) {
            playbackController.togglePlayPause()
            return
        }
        val items = resolveTracks()?.map(QueueItem::fromUnified) ?: return
        startedAlbum.value = albumId to items.mapTo(HashSet()) { it.effectiveTrackId }
        playbackController.playQueue(items, 0, albumName)
    }
}

sealed interface PlatformNewSongsSectionState {
    data object Loading : PlatformNewSongsSectionState
    data object Empty : PlatformNewSongsSectionState
    data class Error(val message: String) : PlatformNewSongsSectionState
    data class Success(
        val songs: List<UnifiedNewSong> = emptyList(),
        val page: Int = 1,
        val hasMore: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreError: String? = null
    ) : PlatformNewSongsSectionState
}

data class PlatformNewAlbumDay(
    val date: String,
    val albums: List<UnifiedAlbum>
)

sealed interface PlatformNewAlbumsSectionState {
    data object Loading : PlatformNewAlbumsSectionState
    data object Empty : PlatformNewAlbumsSectionState
    data class Error(val message: String) : PlatformNewAlbumsSectionState
    data class Success(
        val albums: List<UnifiedAlbum> = emptyList(),
        val days: List<PlatformNewAlbumDay> = emptyList(),
        val page: Int = 1,
        val hasMore: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreError: String? = null
    ) : PlatformNewAlbumsSectionState
}

sealed interface PlatformNewReleaseUiState {
    data object Loading : PlatformNewReleaseUiState
    data object Empty : PlatformNewReleaseUiState
    data object Disabled : PlatformNewReleaseUiState
    data class Error(val message: String) : PlatformNewReleaseUiState

    // 地区放在区块状态之外，某个地区加载中、为空或失败时仍能切换
    data class Success(
        val songs: PlatformNewSongsSectionState,
        val albums: PlatformNewAlbumsSectionState,
        val songRegions: List<MusicRegion> = emptyList(),
        val selectedSongRegion: MusicRegion = MusicRegion.LATEST,
        val albumRegions: List<MusicRegion> = emptyList(),
        val selectedAlbumRegion: MusicRegion? = null
    ) : PlatformNewReleaseUiState
}

data class PlatformNewReleaseAlbumStatus(
    val currentAlbumId: AlbumId? = null,
    val isPlaying: Boolean = false
) {
    fun isAlbumPlaying(album: UnifiedAlbum): Boolean =
        isPlaying && album.id != null && currentAlbumId == album.id
}

// 酷狗与 QQ 首页「新歌」页 ViewModel：新歌与新碟状态独立，无需登录
class PlatformNewReleaseViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val albumRepository: PlatformAlbumRepository,
    private val playbackController: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformNewReleaseUiState>(PlatformNewReleaseUiState.Loading)
    val uiState: StateFlow<PlatformNewReleaseUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val startedAlbum = MutableStateFlow<Pair<AlbumId, Set<TrackId>>?>(null)
    private val albumPlayback = PlatformAlbumPlaybackHelper(playbackController, startedAlbum)

    val status: StateFlow<PlatformNewReleaseAlbumStatus> = combine(
        startedAlbum,
        playbackController.currentQueueItem,
        playbackController.playWhenReady
    ) { _, _, playing ->
        PlatformNewReleaseAlbumStatus(currentAlbumId = albumPlayback.currentAlbumId(), isPlaying = playing)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlatformNewReleaseAlbumStatus())

    private var songsState: PlatformNewSongsSectionState = PlatformNewSongsSectionState.Loading
    private var albumsState: PlatformNewAlbumsSectionState = PlatformNewAlbumsSectionState.Loading
    private var selectedSongRegion: MusicRegion = MusicRegion.LATEST
    private var selectedAlbumRegion: MusicRegion? = null
    private val songRegionCache = HashMap<MusicRegion, List<UnifiedNewSong>>()
    private val albumRegionCache = HashMap<MusicRegion?, List<UnifiedAlbum>>()

    private val hasRegions = platform == MusicPlatform.QQ
    private var hasShownContent = false
    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var songsSeq = 0L
    private var albumsSeq = 0L
    private var songsJob: Job? = null
    private var albumsJob: Job? = null
    private var loadMoreSongsJob: Job? = null
    private var loadMoreAlbumsJob: Job? = null
    private var refreshJob: Job? = null
    private var playJob: Job? = null

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    if (hasActivated) {
                        load()
                    }
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        cancelAllJobs()
                        songRegionCache.clear()
                        albumRegionCache.clear()
                        _uiState.value = PlatformNewReleaseUiState.Disabled
                    } else if (_uiState.value is PlatformNewReleaseUiState.Disabled && hasActivated) {
                        load()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformNewReleaseUiState.Success ||
            songsJob?.isActive == true ||
            albumsJob?.isActive == true
        ) {
            return
        }
        load()
    }

    fun load() {
        hasActivated = true
        cancelAllJobs()
        songRegionCache.clear()
        albumRegionCache.clear()
        songsState = PlatformNewSongsSectionState.Loading
        albumsState = PlatformNewAlbumsSectionState.Loading
        hasShownContent = false
        publishState()
        loadSongs(selectedSongRegion)
        loadAlbums(selectedAlbumRegion)
    }

    // 下拉刷新：保留已显示的内容和选中地区，两块各自成功才替换，失败只提示
    fun refresh() {
        if (_uiState.value !is PlatformNewReleaseUiState.Success) {
            load()
            return
        }
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val songRegion = selectedSongRegion
                val albumRegion = selectedAlbumRegion
                val songsDeferred = async {
                    runCatchingCancellable { discoverRepository.getNewSongs(platform, songRegion, page = 1).first().getOrThrow() }
                }
                val albumsDeferred = async {
                    runCatchingCancellable { discoverRepository.getNewAlbums(platform, albumRegion, page = 1).first().getOrThrow() }
                }
                val songs = songsDeferred.await()
                val albums = albumsDeferred.await()
                songs.onSuccess { page ->
                    songRegionCache.clear()
                    if (hasRegions) songRegionCache[songRegion] = page.songs
                    if (songRegion == selectedSongRegion) {
                        cancelSongLoads()
                        songsState = songsSection(page.songs, page = page.page, hasMore = page.hasMore)
                    }
                }
                albums.onSuccess { page ->
                    albumRegionCache.clear()
                    if (hasRegions) albumRegionCache[albumRegion] = page.albums
                    if (albumRegion == selectedAlbumRegion) {
                        cancelAlbumLoads()
                        albumsState = albumsSection(page.albums, page = page.page, hasMore = page.hasMore)
                    }
                }
                publishState()
                (songs.exceptionOrNull() ?: albums.exceptionOrNull())?.let {
                    _toastEvent.emit(it.toUserMessage(resourceProvider))
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    // 递增序号让在途的旧请求结果作废
    private fun cancelSongLoads() {
        songsJob?.cancel()
        loadMoreSongsJob?.cancel()
        songsSeq++
    }

    private fun cancelAlbumLoads() {
        albumsJob?.cancel()
        loadMoreAlbumsJob?.cancel()
        albumsSeq++
    }

    fun selectSongRegion(region: MusicRegion) {
        if (!hasRegions || region == selectedSongRegion) return
        selectedSongRegion = region
        val cached = songRegionCache[region]
        if (cached == null) {
            loadSongs(region)
            return
        }
        songsJob?.cancel()
        songsSeq++
        songsState = songsSection(cached, page = 1, hasMore = false)
        publishState()
    }

    fun retrySongs() {
        loadSongs(selectedSongRegion)
    }

    fun loadMoreSongs() {
        if (hasRegions) return
        val current = songsState as? PlatformNewSongsSectionState.Success ?: return
        if (current.isLoadingMore || !current.hasMore || loadMoreSongsJob?.isActive == true) return
        val nextPage = current.page + 1
        songsState = current.copy(isLoadingMore = true, loadMoreError = null)
        publishState()

        val seq = ++songsSeq
        loadMoreSongsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformNewReleaseUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getNewSongs(platform, selectedSongRegion, nextPage).first().getOrThrow()
            }
            if (seq != songsSeq) return@launch
            val latest = songsState as? PlatformNewSongsSectionState.Success ?: return@launch
            result.fold(
                onSuccess = { page ->
                    val existing = latest.songs.asSequence().map { it.track.id.canonical }.toHashSet()
                    val appended = page.songs.filter { existing.add(it.track.id.canonical) }
                    songsState = latest.copy(
                        songs = latest.songs + appended,
                        page = page.page,
                        hasMore = page.hasMore && appended.isNotEmpty(),
                        isLoadingMore = false
                    )
                    publishState()
                },
                onFailure = { error ->
                    songsState = latest.copy(
                        isLoadingMore = false,
                        loadMoreError = error.toUserMessage(resourceProvider)
                    )
                    publishState()
                }
            )
        }
    }

    fun selectAlbumRegion(region: MusicRegion?) {
        if (!hasRegions || region == selectedAlbumRegion) return
        selectedAlbumRegion = region
        val cached = albumRegionCache[region]
        if (cached == null) {
            loadAlbums(region)
            return
        }
        albumsJob?.cancel()
        albumsSeq++
        albumsState = albumsSection(cached, page = 1, hasMore = false)
        publishState()
    }

    fun retryAlbums() {
        loadAlbums(selectedAlbumRegion)
    }

    fun loadMoreAlbums() {
        if (hasRegions) return
        val current = albumsState as? PlatformNewAlbumsSectionState.Success ?: return
        if (current.isLoadingMore || !current.hasMore || loadMoreAlbumsJob?.isActive == true) return
        val nextPage = current.page + 1
        albumsState = current.copy(isLoadingMore = true, loadMoreError = null)
        publishState()

        val seq = ++albumsSeq
        loadMoreAlbumsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformNewReleaseUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getNewAlbums(platform, selectedAlbumRegion, nextPage).first().getOrThrow()
            }
            if (seq != albumsSeq) return@launch
            val latest = albumsState as? PlatformNewAlbumsSectionState.Success ?: return@launch
            result.fold(
                onSuccess = { page ->
                    val existing = latest.albums.asSequence().map { albumDedupKey(it) }.toHashSet()
                    val appended = page.albums.filter { existing.add(albumDedupKey(it)) }
                    albumsState = latest.copy(
                        albums = latest.albums + appended,
                        page = page.page,
                        hasMore = page.hasMore && appended.isNotEmpty(),
                        isLoadingMore = false
                    )
                    publishState()
                },
                onFailure = { error ->
                    albumsState = latest.copy(
                        isLoadingMore = false,
                        loadMoreError = error.toUserMessage(resourceProvider)
                    )
                    publishState()
                }
            )
        }
    }

    fun playSong(index: Int) {
        val current = songsState as? PlatformNewSongsSectionState.Success ?: return
        if (current.songs.isEmpty()) return
        val items = current.songs.map { QueueItem.fromUnified(it.track) }
        playbackController.playQueue(items, index.coerceIn(0, items.lastIndex), AppI18n.current.home.tabNew)
    }

    fun togglePlayAlbum(album: UnifiedAlbum) {
        val albumId = album.id ?: return
        if (albumPlayback.currentAlbumId() == albumId) {
            playbackController.togglePlayPause()
            return
        }
        playJob?.cancel()
        playJob = viewModelScope.launch {
            albumPlayback.togglePlayAlbum(albumId = albumId, albumName = album.name) {
                if (!isPlatformEnabled()) {
                    _toastEvent.emit(PlatformMessages.searchDisabledError(platform))
                    return@togglePlayAlbum null
                }
                val detail = runCatchingCancellable {
                    albumRepository.getAlbumDetail(albumId).first().getOrThrow()
                }.getOrElse { error ->
                    _toastEvent.emit(error.toUserMessage(resourceProvider))
                    return@togglePlayAlbum null
                }
                if (detail.tracks.isEmpty()) {
                    _toastEvent.emit(AppI18n.current.artist.emptySongs)
                    null
                } else {
                    detail.tracks
                }
            }
        }
    }

    private fun loadSongs(region: MusicRegion) {
        songsJob?.cancel()
        loadMoreSongsJob?.cancel()
        val seq = ++songsSeq
        songsState = PlatformNewSongsSectionState.Loading
        publishState()

        songsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformNewReleaseUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getNewSongs(platform, region, page = 1).first().getOrThrow()
            }
            if (seq != songsSeq) return@launch
            result.fold(
                onSuccess = { page ->
                    if (hasRegions) {
                        songRegionCache[region] = page.songs
                    }
                    songsState = songsSection(page.songs, page = page.page, hasMore = page.hasMore)
                },
                onFailure = { error ->
                    songsState = PlatformNewSongsSectionState.Error(error.toUserMessage(resourceProvider))
                }
            )
            publishState()
        }
    }

    private fun loadAlbums(region: MusicRegion?) {
        albumsJob?.cancel()
        loadMoreAlbumsJob?.cancel()
        val seq = ++albumsSeq
        albumsState = PlatformNewAlbumsSectionState.Loading
        publishState()

        albumsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformNewReleaseUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getNewAlbums(platform, region, page = 1).first().getOrThrow()
            }
            if (seq != albumsSeq) return@launch
            result.fold(
                onSuccess = { page ->
                    if (hasRegions) {
                        albumRegionCache[region] = page.albums
                    }
                    albumsState = albumsSection(page.albums, page = page.page, hasMore = page.hasMore)
                },
                onFailure = { error ->
                    albumsState = PlatformNewAlbumsSectionState.Error(error.toUserMessage(resourceProvider))
                }
            )
            publishState()
        }
    }

    private fun songsSection(
        songs: List<UnifiedNewSong>,
        page: Int,
        hasMore: Boolean
    ): PlatformNewSongsSectionState = if (songs.isEmpty()) {
        PlatformNewSongsSectionState.Empty
    } else {
        PlatformNewSongsSectionState.Success(songs = songs, page = page, hasMore = hasMore && !hasRegions)
    }

    private fun albumsSection(
        albums: List<UnifiedAlbum>,
        page: Int,
        hasMore: Boolean
    ): PlatformNewAlbumsSectionState = if (albums.isEmpty()) {
        PlatformNewAlbumsSectionState.Empty
    } else {
        PlatformNewAlbumsSectionState.Success(
            albums = albums,
            days = if (hasRegions) groupAlbumsByDate(albums) else emptyList(),
            page = page,
            hasMore = hasMore && !hasRegions
        )
    }

    private fun groupAlbumsByDate(albums: List<UnifiedAlbum>): List<PlatformNewAlbumDay> =
        albums
            .filter { it.publishTimeMs > 0L }
            .groupBy { formatDateGmt8(it.publishTimeMs) }
            .entries
            .sortedByDescending { it.key }
            .take(MAX_ALBUM_DAYS)
            .map { (date, list) -> PlatformNewAlbumDay(date = date, albums = list) }

    private fun formatDateGmt8(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atOffset(GMT8_OFFSET).toLocalDate().toString()

    // 整页的加载、空、失败只用于首屏，出现过内容后由各区块自己呈现
    private fun publishState() {
        val songs = songsState
        val albums = albumsState
        if (songs is PlatformNewSongsSectionState.Success || albums is PlatformNewAlbumsSectionState.Success) {
            hasShownContent = true
        }
        _uiState.value = when {
            !hasShownContent && songs is PlatformNewSongsSectionState.Loading &&
                albums is PlatformNewAlbumsSectionState.Loading -> PlatformNewReleaseUiState.Loading
            !hasShownContent && songs is PlatformNewSongsSectionState.Error &&
                albums is PlatformNewAlbumsSectionState.Error -> PlatformNewReleaseUiState.Error(songs.message)
            !hasRegions && songs is PlatformNewSongsSectionState.Empty &&
                albums is PlatformNewAlbumsSectionState.Empty -> PlatformNewReleaseUiState.Empty
            else -> PlatformNewReleaseUiState.Success(
                songs = songs,
                albums = albums,
                songRegions = if (hasRegions) MusicRegion.entries else emptyList(),
                selectedSongRegion = selectedSongRegion,
                albumRegions = if (hasRegions) MusicRegion.entries - MusicRegion.LATEST else emptyList(),
                selectedAlbumRegion = selectedAlbumRegion
            )
        }
    }

    private fun albumDedupKey(album: UnifiedAlbum): String =
        album.id?.canonical ?: "${album.name}:${album.artists.joinToString { it.name }}"

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true

    private fun cancelAllJobs() {
        songsJob?.cancel()
        albumsJob?.cancel()
        loadMoreSongsJob?.cancel()
        loadMoreAlbumsJob?.cancel()
        refreshJob?.cancel()
    }

    private companion object {
        const val MAX_ALBUM_DAYS = 5
        val GMT8_OFFSET: ZoneOffset = ZoneOffset.ofHours(8)
    }
}
