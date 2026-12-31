package com.lin0721.linmusic.feature.profile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedCollectedAlbum
import com.lin0721.linmusic.core.platform.repository.UnifiedUserPlaylist
import com.lin0721.linmusic.core.platform.repository.UnifiedUserRecordTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedUserSubcount
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PlatformProfileTab { RECORD, PLAYLIST, ALBUM, ARTIST }

data class PlatformProfileTabState<T>(
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val items: T? = null,
    val error: String? = null
)

data class PlatformProfileUserInfo(
    val accountId: AccountId,
    val nickname: String,
    val avatarUrl: String,
    val vipLabel: String = "",
    val signature: String = ""
)

sealed interface PlatformProfileUiState {
    data object Loading : PlatformProfileUiState
    data object NoAccount : PlatformProfileUiState
    data class Success(
        val userInfo: PlatformProfileUserInfo,
        val playlists: List<UnifiedUserPlaylist> = emptyList(),
        val subcount: UnifiedUserSubcount? = null,
        val tabs: List<PlatformProfileTab> = emptyList(),
        val selectedTab: PlatformProfileTab = tabs.firstOrNull() ?: PlatformProfileTab.PLAYLIST,
        val playlistTab: PlatformProfileTabState<List<UnifiedUserPlaylist>> = PlatformProfileTabState(),
        val albumTab: PlatformProfileTabState<List<UnifiedCollectedAlbum>> = PlatformProfileTabState(),
        val artistTab: PlatformProfileTabState<List<UnifiedArtist>> = PlatformProfileTabState(),
        val recordWeekly: Boolean = true,
        val recordWeeklyTab: PlatformProfileTabState<List<UnifiedUserRecordTrack>> = PlatformProfileTabState(),
        val recordAllTimeTab: PlatformProfileTabState<List<UnifiedUserRecordTrack>> = PlatformProfileTabState()
    ) : PlatformProfileUiState {
        val createdPlaylists: List<UnifiedUserPlaylist> get() = playlists.filter { !it.isCollected }
        val collectedPlaylists: List<UnifiedUserPlaylist> get() = playlists.filter { it.isCollected }
        val activeRecordTab: PlatformProfileTabState<List<UnifiedUserRecordTrack>>
            get() = if (recordWeekly) recordWeeklyTab else recordAllTimeTab
    }
}

class PlatformProfileViewModel(
    private val userPreferences: UserPreferences,
    private val authProvider: PlatformAuthProvider,
    private val platformLibraryRepository: PlatformLibraryRepository,
    private val playbackController: PlaybackController,
    val platform: MusicPlatform = authProvider.platform
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformProfileUiState>(PlatformProfileUiState.Loading)
    val uiState: StateFlow<PlatformProfileUiState> = _uiState.asStateFlow()

    private var activeAccount: StoredAccount? = null
    private val accountJobs = ArrayList<Job>()

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val previousId = activeAccount?.accountId
                activeAccount = account
                if (account == null) {
                    cancelAccountJobs()
                    _uiState.value = PlatformProfileUiState.NoAccount
                } else if (previousId != account.accountId || _uiState.value is PlatformProfileUiState.NoAccount) {
                    loadForAccount(account)
                }
            }
        }
    }

    private fun tabsFor(targetPlatform: MusicPlatform): List<PlatformProfileTab> = when (targetPlatform) {
        MusicPlatform.KUGOU -> listOf(PlatformProfileTab.RECORD, PlatformProfileTab.PLAYLIST, PlatformProfileTab.ARTIST)
        else -> listOf(PlatformProfileTab.PLAYLIST, PlatformProfileTab.ALBUM, PlatformProfileTab.ARTIST)
    }

    fun selectTab(tab: PlatformProfileTab) {
        val current = _uiState.value as? PlatformProfileUiState.Success ?: return
        if (tab !in current.tabs) return
        _uiState.update { state ->
            if (state is PlatformProfileUiState.Success) state.copy(selectedTab = tab) else state
        }
        ensureTabLoaded(tab, force = false)
    }

    fun selectRecordPeriod(weekly: Boolean) {
        val current = _uiState.value as? PlatformProfileUiState.Success ?: return
        if (PlatformProfileTab.RECORD !in current.tabs) return
        _uiState.update { state ->
            if (state is PlatformProfileUiState.Success) state.copy(recordWeekly = weekly) else state
        }
        ensureTabLoaded(PlatformProfileTab.RECORD, force = false)
    }

    fun retryTab(tab: PlatformProfileTab) {
        ensureTabLoaded(tab, force = true)
    }

    fun playListenRankTrack(index: Int) {
        val current = _uiState.value as? PlatformProfileUiState.Success ?: return
        val records = current.activeRecordTab.items.orEmpty()
        if (index !in records.indices) return
        val queueItems = records.map { QueueItem.fromUnified(it.track) }
        playbackController.playQueue(queueItems, index, AppI18n.current.social.profile.tabListenRank)
    }

    private fun cancelAccountJobs() {
        accountJobs.forEach { it.cancel() }
        accountJobs.clear()
    }

    private fun launchForAccount(block: suspend () -> Unit) {
        accountJobs.removeAll { !it.isActive }
        accountJobs.add(viewModelScope.launch { block() })
    }

    private fun loadForAccount(account: StoredAccount) {
        cancelAccountJobs()
        val tabs = tabsFor(platform)
        val initialTab = tabs.first()
        _uiState.value = PlatformProfileUiState.Success(
            userInfo = PlatformProfileUserInfo(
                accountId = account.accountId,
                nickname = account.nickname.ifBlank { account.effectivePlatformUid },
                avatarUrl = account.avatarUrl,
                vipLabel = account.vipLabel
            ),
            tabs = tabs,
            selectedTab = initialTab
        )
        launchForAccount {
            val detail = runCatchingCancellable { authProvider.fetchUserDetail(account) }
                .getOrNull()?.getOrNull() ?: return@launchForAccount
            _uiState.update { state ->
                if (state !is PlatformProfileUiState.Success) return@update state
                state.copy(
                    userInfo = PlatformProfileUserInfo(
                        accountId = detail.accountId,
                        nickname = detail.nickname.takeIf { it.isNotBlank() } ?: state.userInfo.nickname,
                        avatarUrl = detail.avatarUrl.takeIf { it.isNotBlank() } ?: state.userInfo.avatarUrl,
                        vipLabel = detail.vipLabel.takeIf { it.isNotBlank() } ?: state.userInfo.vipLabel,
                        signature = detail.extra["signature"].orEmpty()
                    )
                )
            }
        }
        launchForAccount {
            val subcount = runCatchingCancellable {
                platformLibraryRepository.getUserSubcount(platform).first()
            }.getOrNull()?.getOrNull() ?: return@launchForAccount
            _uiState.update { state ->
                if (state is PlatformProfileUiState.Success) state.copy(subcount = subcount) else state
            }
        }
        ensureTabLoaded(initialTab, force = false)
    }

    private fun ensureTabLoaded(tab: PlatformProfileTab, force: Boolean) {
        val account = activeAccount ?: return
        val current = _uiState.value as? PlatformProfileUiState.Success ?: return
        when (tab) {
            PlatformProfileTab.PLAYLIST -> loadTab(
                state = current.playlistTab,
                force = force,
                fetch = { platformLibraryRepository.getUserPlaylists(account.accountId) },
                apply = { next ->
                    copy(
                        playlists = next.items ?: playlists,
                        playlistTab = next
                    )
                }
            )
            PlatformProfileTab.ALBUM -> loadTab(
                state = current.albumTab,
                force = force,
                fetch = { platformLibraryRepository.getCollectedAlbums(platform) },
                apply = { next -> copy(albumTab = next) }
            )
            PlatformProfileTab.ARTIST -> loadTab(
                state = current.artistTab,
                force = force,
                fetch = { platformLibraryRepository.getFavoriteArtists(platform) },
                apply = { next -> copy(artistTab = next) }
            )
            PlatformProfileTab.RECORD -> {
                val weekly = current.recordWeekly
                loadTab(
                    state = if (weekly) current.recordWeeklyTab else current.recordAllTimeTab,
                    force = force,
                    fetch = { platformLibraryRepository.getListenRank(platform, weekly) },
                    apply = { next ->
                        if (weekly) copy(recordWeeklyTab = next) else copy(recordAllTimeTab = next)
                    }
                )
            }
        }
    }

    private fun <T> loadTab(
        state: PlatformProfileTabState<T>,
        force: Boolean,
        fetch: () -> Flow<Result<T>>,
        apply: PlatformProfileUiState.Success.(PlatformProfileTabState<T>) -> PlatformProfileUiState.Success
    ) {
        if (state.isLoading || (!force && state.loaded)) return
        _uiState.update { curr ->
            if (curr is PlatformProfileUiState.Success) curr.apply(state.copy(isLoading = true, error = null)) else curr
        }
        launchForAccount {
            val res = runCatchingCancellable { fetch().first() }.getOrElse { Result.failure(it) }
            res.fold(
                onSuccess = { items ->
                    _uiState.update { curr ->
                        if (curr is PlatformProfileUiState.Success) {
                            curr.apply(PlatformProfileTabState(loaded = true, items = items))
                        } else curr
                    }
                },
                onFailure = { err ->
                    val msg = err.message?.takeIf { it.isNotBlank() } ?: AppI18n.current.social.profile.errorFetchProfile
                    _uiState.update { curr ->
                        if (curr is PlatformProfileUiState.Success) {
                            curr.apply(state.copy(isLoading = false, error = msg))
                        } else curr
                    }
                }
            )
        }
    }
}
