package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.platform.repository.PersonalFmFeedback
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

private const val TAG = "PersonalFmController"

// 私人FM播放控制：管理快照备份、队尾自动补全、不喜欢切歌、模式与双平台切换
class PersonalFmController(
    private val scope: CoroutineScope,
    private val repository: PlaybackRepository,
    private val settingsPreferences: SettingsPreferences,
    private val queue: PlaybackQueue,
    private val stateStore: PlaybackStateStore,
    private val userPreferences: UserPreferences? = null,
    private val discoverRepository: PlatformDiscoverRepository? = null,
    private val platformEnablement: PlatformEnablement = PlatformEnablement(settingsPreferences)
) {

    companion object {
        const val CONTEXT_PERSONAL_FM = PlaybackController.CONTEXT_PERSONAL_FM

        // 触发按进度兜底补全的剩余时间阈值
        private const val PREFETCH_THRESHOLD_MS = 15_000L

        // 剩余不足 10 秒视为播完
        private const val FINISHED_THRESHOLD_MS = 10_000L

        // 未播曲目少于该数时拉取下一批
        private const val MIN_UNPLAYED_ITEMS = 2

        private const val RECENT_FM_TRACK_LIMIT = 3
    }

    private class TrackPlayProgress(
        val item: QueueItem,
        var playedMs: Long = 0L,
        var finished: Boolean = false
    )

    private val _currentMode = MutableStateFlow(PersonalFmMode.DEFAULT)
    val currentMode: StateFlow<PersonalFmMode> = _currentMode.asStateFlow()

    private val _currentPlatform = MutableStateFlow(MusicPlatform.NETEASE)
    val currentPlatform: StateFlow<MusicPlatform> = _currentPlatform.asStateFlow()

    // 切平台时立刻取用，等异步读取会让第一首按旧模式播
    private val savedModes = MutableStateFlow<Map<MusicPlatform, PersonalFmMode>>(emptyMap())

    private var fmJob: Job? = null
    private var saveModeJob: Job? = null
    private var lastTriggeredSongId = -1L
    private var activeProgress: TrackPlayProgress? = null
    private val reportedTrackIds = HashSet<String>()

    // 防止初始化异步读取首帧覆盖同步触发的模式/平台切换
    @Volatile
    private var userSwitchedMode = false

    @Volatile
    private var userSwitchedPlatform = false

    @Volatile
    private var modeInitialized = false

    val isPersonalFm: Boolean get() = queue.playContext.value == CONTEXT_PERSONAL_FM

    init {
        PersonalFmMode.entries.map { it.platform }.distinct().forEach { platform ->
            scope.launch {
                settingsPreferences.personalFmModeOf(platform).collect { mode ->
                    savedModes.update { it + (platform to mode) }
                }
            }
        }
        scope.launch {
            var isFirst = true
            @OptIn(ExperimentalCoroutinesApi::class)
            _currentPlatform
                .flatMapLatest { platform -> settingsPreferences.personalFmModeOf(platform) }
                .distinctUntilChanged()
                .collect { mode ->
                    modeInitialized = true
                    if (isFirst) {
                        isFirst = false
                        if (!userSwitchedMode) _currentMode.value = mode
                    } else {
                        _currentMode.value = mode
                    }
                }
        }
        if (userPreferences != null) {
            scope.launch {
                combine(
                    platformEnablement.observeEffectivePlatform(userPreferences.currentPlatform),
                    platformEnablement.observeEnabledPlatforms()
                ) { effectiveBrowse, enabledPlatforms ->
                    val effective = if (effectiveBrowse.usesPlatformRepository && discoverRepository != null) {
                        effectiveBrowse
                    } else {
                        MusicPlatform.NETEASE
                    }
                    effective to enabledPlatforms
                }.distinctUntilChanged().collect { (effective, enabledPlatforms) ->
                    val current = _currentPlatform.value
                    if (current.usesPlatformRepository && current !in enabledPlatforms) {
                        if (isPersonalFm) {
                            switchPlatform(MusicPlatform.NETEASE)
                        } else {
                            _currentPlatform.value = MusicPlatform.NETEASE
                        }
                    } else if (!isPersonalFm && !userSwitchedPlatform) {
                        _currentPlatform.value = effective
                    }
                }
            }
        } else {
            scope.launch {
                platformEnablement.observeEnabledPlatforms().collect { enabledPlatforms ->
                    val current = _currentPlatform.value
                    if (current.usesPlatformRepository && current !in enabledPlatforms) {
                        if (isPersonalFm) {
                            switchPlatform(MusicPlatform.NETEASE)
                        } else {
                            _currentPlatform.value = MusicPlatform.NETEASE
                        }
                    }
                }
            }
        }
    }

    fun cancel() {
        fmJob?.cancel()
    }

    fun setPlatform(platform: MusicPlatform) {
        userSwitchedPlatform = true
        val target = if (platform.usesPlatformRepository && discoverRepository != null) {
            platform
        } else {
            MusicPlatform.NETEASE
        }
        _currentPlatform.value = target
        if (_currentMode.value.platform != target) {
            savedModes.value[target]?.let { _currentMode.value = it }
        }
    }

    // 重启后接着放上次的 FM，平台跟队列里的歌走，否则会续上网易云的歌
    fun onQueueRestored() {
        if (!isPersonalFm || userSwitchedPlatform) return
        queue.currentItem()?.let { setPlatform(it.effectivePlatform) }
    }

    // 首次进入 FM 时备份原队列，并强制切回列表循环（禁用单曲循环/随机）
    fun prepare() {
        if (!isPersonalFm) {
            queue.takeSnapshot()
            activeProgress = null
            reportedTrackIds.clear()
        }
        queue.setPlayMode(PlayMode.LIST_LOOP)
        stateStore.savePlayMode(PlayMode.LIST_LOOP)
        lastTriggeredSongId = -1L
    }

    // 切歌起播时记录最近 FM 曲目，酷狗则先上报上一首播放情况，否则检查余量预取下一批
    fun prefetchOnPlay(songId: Long) {
        if (!isPersonalFm) return
        recordRecentFmFromQueue()
        val currentItem = queue.currentItem()
        val previous = activeProgress
        val trackChanged = currentItem != null && previous?.item?.effectiveTrackId != currentItem.effectiveTrackId
        if (trackChanged) activeProgress = TrackPlayProgress(item = currentItem)
        val repo = discoverRepository
        if (repo != null && previous != null && trackChanged &&
            _currentPlatform.value == MusicPlatform.KUGOU &&
            previous.item.effectivePlatform == MusicPlatform.KUGOU &&
            reportedTrackIds.add(previous.item.effectiveTrackId.canonical)
        ) {
            val feedbackItem = previous.item
            val feedback = PersonalFmFeedback(
                track = UnifiedTrack(
                    id = feedbackItem.effectiveTrackId,
                    name = feedbackItem.title,
                    kugouMeta = feedbackItem.kugouMeta
                ),
                playedSeconds = previous.playedMs / 1000L,
                finished = previous.finished
            )
            val remainCount = queue.upcomingCount
            // 上报单独跑，连续跳歌只取消续歌，不丢上一首的上报
            val report = scope.async {
                runCatchingCancellable {
                    repo.reportPersonalFmPlay(MusicPlatform.KUGOU, resolveActiveMode(), feedback, remainCount)
                        .first()
                        .getOrThrow()
                }
            }
            fmJob?.cancel()
            fmJob = scope.launch { extendFromReport(report.await()) }
            return
        }
        if (queue.upcomingCount >= MIN_UNPLAYED_ITEMS) return
        if (fmJob?.isActive == true) return
        fmJob = scope.launch {
            fetchAndExtend(resolveActiveMode(), resolveActivePlatform())
        }
    }

    // 兜底续接：若前一次预取失败导致播到队尾，临近结束时再补拉一次
    suspend fun onProgressTick(songId: Long, remainingMs: Long, positionMs: Long = -1L) {
        if (!isPersonalFm) return
        val progress = activeProgress
        if (progress != null) {
            val currentItem = queue.currentItem()
            if (currentItem != null && currentItem.effectiveTrackId == progress.item.effectiveTrackId) {
                if (positionMs > progress.playedMs) {
                    progress.playedMs = positionMs
                }
                if (remainingMs in 0L until FINISHED_THRESHOLD_MS) {
                    progress.finished = true
                }
            }
        }
        if (queue.upcomingCount > 0) return
        if (remainingMs > PREFETCH_THRESHOLD_MS) return
        if (lastTriggeredSongId == songId) return
        if (fmJob?.isActive == true) return

        lastTriggeredSongId = songId
        fetchAndExtend(resolveActiveMode(), resolveActivePlatform())
    }

    // 切换 FM 模式：保存偏好，若当前在 FM 中则清掉未播曲目并按新模式重拉，当前曲不打断
    fun switchMode(newMode: PersonalFmMode) {
        saveModeJob?.cancel()
        saveModeJob = scope.launch {
            settingsPreferences.savePersonalFmMode(newMode)
        }
        // 其他平台的模式只存偏好，不影响正在放的 FM
        if (newMode.platform != _currentPlatform.value) return
        userSwitchedMode = true
        _currentMode.value = newMode
        if (!isPersonalFm) return
        fmJob?.cancel()
        queue.clearUpcoming()
        stateStore.saveQueue(queue)
        lastTriggeredSongId = -1L
        fmJob = scope.launch {
            fetchAndExtend(newMode, resolveActivePlatform())
        }
    }

    // 切换 FM 平台：清空后续待播并按目标平台补拉（总开关关闭时强制网易）
    fun switchPlatform(newPlatform: MusicPlatform) {
        setPlatform(newPlatform)
        if (!isPersonalFm) return
        fmJob?.cancel()
        queue.clearUpcoming()
        stateStore.saveQueue(queue)
        lastTriggeredSongId = -1L
        fmJob = scope.launch {
            fetchAndExtend(resolveActiveMode(), resolveActivePlatform())
        }
    }

    // 统一拉取一批私人 FM 队列项，供入口起播与后续补拉复用
    suspend fun fetchPersonalFmQueueItems(
        mode: PersonalFmMode,
        platform: MusicPlatform
    ): Result<List<QueueItem>> {
        val usePlatformRepo = platform.usesPlatformRepository &&
            discoverRepository != null &&
            platformEnablement.isEnabled(platform)
        return if (usePlatformRepo) {
            discoverRepository!!.getPersonalFmSongs(platform, mode).first().map { list ->
                list.map(QueueItem::fromUnified).distinctBy { it.effectiveTrackId.canonical }
            }
        } else {
            repository.getPersonalFmSongs(mode).first().map { list ->
                list.filter { it.id > 0L }
                    .distinctBy { it.id }
                    .map { track ->
                        QueueItem(
                            songId = track.id,
                            title = track.name,
                            artist = track.ar.joinToString("/") { it.name },
                            coverUrl = track.al.picUrl
                        )
                    }
            }
        }
    }

    // 不喜欢当前曲目：发请求不阻塞，无论成败立即切下一首并移出队列；余量不足同时触发拉取
    fun trashCurrent(playedSeconds: Long, onPlayIndex: (Int) -> Unit) {
        if (!isPersonalFm) return
        val curIndex = queue.currentIndex.value
        val current = queue.currentItem() ?: return
        // 被移除的歌不再上报 play 反馈
        reportedTrackIds += current.effectiveTrackId.canonical
        if (activeProgress?.item?.effectiveTrackId?.canonical == current.effectiveTrackId.canonical) {
            activeProgress = null
        }

        scope.launch {
            val trackPlatform = current.effectivePlatform
            if (trackPlatform.usesPlatformRepository) {
                val repo = discoverRepository
                if (repo != null && platformEnablement.isEnabled(trackPlatform)) {
                    val track = UnifiedTrack(
                        id = current.effectiveTrackId,
                        name = current.title,
                        kugouMeta = current.kugouMeta
                    )
                    repo.trashFmSong(trackPlatform, track, playedSeconds).collect { result ->
                        result.onFailure {
                            AppLogger.w(TAG, "${trackPlatform.shortName}私人FM标记不喜欢失败 trackId=${current.effectiveTrackId.canonical}", it)
                        }
                    }
                }
            } else if (current.songId > 0L) {
                repository.trashFmSong(current.songId, playedSeconds).collect { result ->
                    result.onFailure {
                        AppLogger.w(TAG, "私人FM标记不喜欢失败 songId=${current.songId}", it)
                    }
                }
            }
        }

        if (queue.upcomingCount > 0) {
            val nextIndex = queue.removeAt(curIndex)
            stateStore.saveQueue(queue)
            if (nextIndex >= 0) {
                onPlayIndex(nextIndex)
            }
            if (isPersonalFm && queue.upcomingCount < MIN_UNPLAYED_ITEMS) {
                prefetchOnPlay(queue.currentItem()?.songId ?: -1L)
            }
            return
        }

        // 队尾已无待播曲目时先拉取新一批再移除当前曲，确保移除后直接落到新歌上
        fmJob?.cancel()
        val trashedTrackId = current.effectiveTrackId
        fmJob = scope.launch {
            val mode = resolveActiveMode()
            val platform = resolveActivePlatform()
            val added = fetchAndExtend(mode, platform, recordRecent = false)
            if (!isPersonalFm) return@launch
            val removeIdx = queue.items.value.indexOfFirst { it.effectiveTrackId == trashedTrackId }
            if (removeIdx >= 0 && queue.size > 1) {
                val replayIndex = queue.removeAt(removeIdx)
                stateStore.saveQueue(queue)
                if (replayIndex >= 0) {
                    onPlayIndex(replayIndex)
                }
            }
            if (added && isPersonalFm && queue.upcomingCount < MIN_UNPLAYED_ITEMS) {
                fetchAndExtend(mode, resolveActivePlatform())
            }
        }
    }

    // 退出私人FM并还原进入前的队列快照
    fun disable() {
        if (!isPersonalFm) return
        fmJob?.cancel()
        queue.exitSpecialContext()
        stateStore.saveQueue(queue)
    }

    private suspend fun resolveActiveMode(): PersonalFmMode {
        val platform = _currentPlatform.value
        val current = _currentMode.value
        if (current.platform == platform && (modeInitialized || userSwitchedMode)) return current
        val persisted = settingsPreferences.personalFmModeOf(platform).first()
        modeInitialized = true
        if (_currentPlatform.value != platform) return persisted
        if (!userSwitchedMode || _currentMode.value.platform != platform) {
            _currentMode.value = persisted
        }
        return _currentMode.value
    }

    private suspend fun extendFromReport(report: Result<List<UnifiedTrack>>) {
        report
            .onSuccess { tracks ->
                if (!isPersonalFm) return
                val picked = selectPersonalFmQueueItems(
                    candidates = tracks.map(QueueItem::fromUnified),
                    queued = queue.items.value
                )
                if (picked.isNotEmpty() && queue.extend(picked)) {
                    stateStore.saveQueue(queue)
                    recordRecentFmFromQueue()
                }
            }
            .onFailure { AppLogger.w(TAG, "酷狗私人FM上报播放情况失败，退回常规续歌", it) }
        // 上报失败、没返回歌或全是重复时仍按余量续歌
        if (isPersonalFm && queue.upcomingCount < MIN_UNPLAYED_ITEMS) {
            fetchAndExtend(resolveActiveMode(), resolveActivePlatform())
        }
    }

    private suspend fun resolveActivePlatform(): MusicPlatform {
        val current = _currentPlatform.value
        if (!current.usesPlatformRepository) return MusicPlatform.NETEASE
        if (discoverRepository == null || !platformEnablement.isEnabled(current)) {
            _currentPlatform.value = MusicPlatform.NETEASE
            return MusicPlatform.NETEASE
        }
        return current
    }

    private suspend fun fetchAndExtend(
        mode: PersonalFmMode,
        platform: MusicPlatform,
        recordRecent: Boolean = true
    ): Boolean {
        val result = fetchPersonalFmQueueItems(mode, platform)
        var added = false
        result.onSuccess { items ->
            if (items.isEmpty() || !isPersonalFm) return@onSuccess
            val picked = selectPersonalFmQueueItems(
                candidates = items,
                queued = queue.items.value
            )
            if (picked.isEmpty()) {
                AppLogger.w(TAG, "私人FM续接无可用新歌 platform=${platform.key} mode=${mode.key} candidates=${items.size}")
                return@onSuccess
            }
            if (queue.extend(picked)) {
                stateStore.saveQueue(queue)
                if (recordRecent) recordRecentFmFromQueue()
                added = true
            }
        }.onFailure {
            AppLogger.w(TAG, "私人FM拉取下一批失败 platform=${platform.key} mode=${mode.key}", it)
        }
        return added
    }

    private fun recordRecentFmFromQueue() {
        if (!isPersonalFm) return
        val items = queue.items.value
        val curIdx = queue.currentIndex.value
        if (items.isEmpty() || curIdx !in items.indices) return
        val recent = items.drop(curIdx)
            .filter { it.songId > 0L || it.effectivePlatform.usesPlatformRepository }
            .distinctBy { it.effectiveTrackId.canonical }
            .take(RECENT_FM_TRACK_LIMIT)
            .map { RecentFmTrack(songId = it.songId, coverUrl = it.coverUrl, title = it.title) }
        if (recent.isNotEmpty()) {
            stateStore.saveRecentFmTracks(recent)
        }
    }
}

// 过滤掉已在队列里的歌（含已播过的）以及本批内重复项（兼容既有网易云单测）
internal fun selectPersonalFmSongs(
    candidates: List<Track>,
    queued: List<QueueItem>
): List<Track> {
    val queuedIds = queued.mapTo(HashSet()) { it.songId }
    return candidates
        .filter { it.id > 0L && it.id !in queuedIds }
        .distinctBy { it.id }
}

internal fun selectPersonalFmQueueItems(
    candidates: List<QueueItem>,
    queued: List<QueueItem>
): List<QueueItem> {
    val queuedCanonical = queued.mapTo(HashSet()) { it.effectiveTrackId.canonical }
    return candidates
        .filter {
            (it.effectivePlatform.usesPlatformRepository || it.songId > 0L) &&
                it.effectiveTrackId.canonical !in queuedCanonical
        }
        .distinctBy { it.effectiveTrackId.canonical }
}
