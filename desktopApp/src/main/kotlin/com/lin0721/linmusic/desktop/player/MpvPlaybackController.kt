package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.decrypt.UnavailableAudioDecryptor
import com.lin0721.linmusic.core.dlna.DlnaCastEvent
import com.lin0721.linmusic.core.dlna.DlnaCastManager
import com.lin0721.linmusic.core.dlna.DlnaCastSession
import com.lin0721.linmusic.core.dlna.DlnaLoadResult
import com.lin0721.linmusic.core.dlna.DlnaQualityLadder
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.model.PlaybackQuality
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRouter
import com.lin0721.linmusic.core.player.CrossfadePolicy
import com.lin0721.linmusic.core.player.LoudnessMeasureRequest
import com.lin0721.linmusic.core.player.LoudnessPolicy
import com.lin0721.linmusic.core.player.LoudnessSource
import com.lin0721.linmusic.core.player.LoudnessStore
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.ClimaxSegmentPolicy
import com.lin0721.linmusic.core.player.ClimaxSegmentTracker
import com.lin0721.linmusic.core.player.PersonalFmController
import com.lin0721.linmusic.core.player.PlatformRadioController
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController.Companion.CONTEXT_INTELLIGENCE
import com.lin0721.linmusic.core.player.PlaybackController.Companion.CONTEXT_PERSONAL_FM
import com.lin0721.linmusic.core.player.PlaybackController.Companion.CONTEXT_PODCAST
import com.lin0721.linmusic.core.player.PlaybackLevel
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.PlaybackQueue
import com.lin0721.linmusic.core.player.PlaybackState
import com.lin0721.linmusic.core.player.PlaybackStateStore
import com.lin0721.linmusic.core.player.PlaybackTrackMeta
import com.lin0721.linmusic.core.player.PlatformPlaybackRouter
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.canReuseLoadedTrack
import com.lin0721.linmusic.core.player.isSamePendingTrack
import com.lin0721.linmusic.core.source.ExternalTrackResolver
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.player.SimilarRoamingController
import com.lin0721.linmusic.core.player.SleepTimer
import com.lin0721.linmusic.core.player.StartupAutoPlayGate
import com.lin0721.linmusic.core.player.StartupAutoPlayPolicy
import com.lin0721.linmusic.core.player.TrackLoudnessMeter
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.player.data.getPlaybackInfo
import com.lin0721.linmusic.core.player.equalizer.EqualizerRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.feature.podcast.data.PodcastProgressPreferences
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgressEntry
import com.lin0721.linmusic.feature.podcast.domain.buildPodcastFlushEntry
import com.lin0721.linmusic.feature.podcast.domain.resolvePodcastResumePosition
import com.lin0721.linmusic.desktop.app.AppVisibility
import com.lin0721.linmusic.desktop.data.CacheLimits
import com.lin0721.linmusic.desktop.data.DesktopCacheManager
import com.lin0721.linmusic.desktop.data.DesktopPreferences
import com.lin0721.linmusic.desktop.player.cache.AudioCache
import com.lin0721.linmusic.desktop.player.decrypt.LocalDecryptProxy
import com.lin0721.linmusic.desktop.player.mpv.MpvAudioInfo
import com.lin0721.linmusic.desktop.player.mpv.MpvEngine
import com.lin0721.linmusic.desktop.player.mpv.mergePlaybackQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

private const val TAG = "MpvPlayback"

// 连续取地址失败达到该数即停止，避免整队无版权时空转
private const val MAX_CONSECUTIVE_FAILURES = 3

// 听不满该时长的曲目不上报播放时长，与 Android 端一致
private const val MIN_REPORT_PLAYED_MS = 5_000L

// 上一首按钮：已播放超过该时长时回到本曲开头
private const val RESTART_THRESHOLD_MS = 3_000L

private const val TICK_INTERVAL_MS = 1_000L

private const val HIDDEN_POSITION_STEP_MS = 1_000L

private const val PERIODIC_STATE_SAVE_INTERVAL_MS = 5_000L

// 退出时同步落盘的最长等待
private const val EXIT_SAVE_TIMEOUT_MS = 1_500L

private const val VOLUME_SAVE_DELAY_MS = 400L

private const val CROSSFADE_PREPARE_TIMEOUT_MS = 8_000L
private const val CROSSFADE_PREPARE_POLL_MS = 100L

// 到点时下一首仍是它才执行
private class CrossfadePlan(
    val index: Int,
    val songId: Long,
    val fadeMs: Long,
    val url: String,
    val declaredLevel: String? = null,
    val proxyToken: String? = null,
    val startMs: Long = 0L,
    val allowClimax: Boolean = true
)

// record 为空表示本地文件或缓存命中，非空表示联网播放时录制缓存
private class Playback(
    val url: String,
    val record: RecordRequest?,
    val declaredLevel: String? = null,
    val proxyToken: String? = null,
    val allowClimax: Boolean = true
)

class MpvPlaybackController(
    private val repository: PlaybackRepository,
    private val settingsPreferences: SettingsPreferences,
    private val preferences: PlaybackPreferences,
    private val desktopPreferences: DesktopPreferences,
    private val localAudioOf: suspend (item: QueueItem) -> String?,
    private val scope: CoroutineScope,
    // 仅测试用
    engineOptions: Map<String, String> = emptyMap(),
    private val audioCache: AudioCache? = null,
    private val cacheManager: DesktopCacheManager? = null,
    private val externalResolver: ExternalTrackResolver? = null,
    // 音量平衡结果的持久化文件，为空时只存内存
    loudnessStoreFile: File? = null,
    // 跨平台播放路由（可选，平台官方直链/响度/历史接入）
    private val platformPlaybackRouter: PlatformPlaybackRouter? = null,
    private val userPreferences: UserPreferences? = null,
    private val platformDiscoverRouter: PlatformDiscoverRouter? = null,
    private val dlnaCastManager: DlnaCastManager? = null,
    private val podcastProgressPreferences: PodcastProgressPreferences? = null,
    private val equalizerRepository: EqualizerRepository? = null,
    private val localDecryptProxy: LocalDecryptProxy? = null,
    private val platformEnablement: PlatformEnablement = PlatformEnablement(settingsPreferences),
    private val encryptedAudioDecryptor: EncryptedAudioDecryptor = UnavailableAudioDecryptor
) : DesktopPlaybackController, MpvEngine.Listener {

    private val playbackQueue = PlaybackQueue()
    private val stateStore = PlaybackStateStore(scope, preferences)
    private val sleepTimer = SleepTimer(scope) { pause() }
    private val roaming = SimilarRoamingController(scope, repository, settingsPreferences, playbackQueue, stateStore)
    private val personalFm = PersonalFmController(
        scope, repository, settingsPreferences, playbackQueue, stateStore,
        userPreferences = userPreferences,
        discoverRepository = platformDiscoverRouter
    )
    private val platformRadio = PlatformRadioController(
        scope, platformDiscoverRouter, settingsPreferences, playbackQueue, stateStore
    )

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playWhenReady = MutableStateFlow(false)
    override val playWhenReady: StateFlow<Boolean> = _playWhenReady.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _playbackLevel = MutableStateFlow<PlaybackLevel?>(null)
    override val playbackLevel: StateFlow<PlaybackLevel?> = _playbackLevel.asStateFlow()

    private val _playbackQuality = MutableStateFlow<PlaybackQuality?>(null)
    override val playbackQuality: StateFlow<PlaybackQuality?> = _playbackQuality.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    override val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    override val duration: StateFlow<Long> = _duration.asStateFlow()

    override val sleepTimerRemaining: StateFlow<Long> = sleepTimer.remaining
    override val playContext: StateFlow<String?> = playbackQueue.playContext
    override val playSource: StateFlow<PlaySource?> = playbackQueue.playSource
    // 播放「我喜欢的音乐」时是否自动进入心动
    private var intelligencePreferred = false
    private var intelligenceRequestSeq = 0L
    override val currentIndex: StateFlow<Int> = playbackQueue.currentIndex
    override val playMode: StateFlow<PlayMode> = playbackQueue.playMode
    override val queue: StateFlow<List<QueueItem>> = playbackQueue.items

    override val currentQueueItem: StateFlow<QueueItem?> = combine(playbackQueue.items, playbackQueue.currentIndex) { items, index ->
        if (index in items.indices) items[index] else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val previousQueueItem: StateFlow<QueueItem?> = combine(
        playbackQueue.items,
        playbackQueue.currentIndex,
        playbackQueue.playContext
    ) { items, index, ctx ->
        if (ctx != CONTEXT_PERSONAL_FM && items.size > 1 && index in items.indices) {
            items[(index - 1 + items.size) % items.size]
        } else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val nextQueueItem: StateFlow<QueueItem?> = combine(playbackQueue.items, playbackQueue.currentIndex) { items, index ->
        if (items.size > 1 && index in items.indices) items[(index + 1) % items.size] else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _volume = MutableStateFlow(100)
    override val volume: StateFlow<Int> = _volume.asStateFlow()

    private val _lastAudibleVolume = MutableStateFlow(DesktopPreferences.DEFAULT_VOLUME)
    override val lastAudibleVolume: StateFlow<Int> = _lastAudibleVolume.asStateFlow()

    // 已读到存档或已被用户调整过；之前不能把默认值写回存档
    private var volumeReady = false
    private var volumeSaveJob: Job? = null

    private val _audioDevices = MutableStateFlow<List<AudioDevice>>(emptyList())
    override val audioDevices: StateFlow<List<AudioDevice>> = _audioDevices.asStateFlow()

    private val _audioDevice = MutableStateFlow(AUTO_AUDIO_DEVICE)
    override val audioDevice: StateFlow<String> = _audioDevice.asStateFlow()

    // 桌面端专用提示（取地址失败等），由界面层弹出
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val decryptPromptCoordinator = DesktopDecryptInstallPromptCoordinator()
    override val decryptInstallPrompt: StateFlow<DesktopDecryptInstallPrompt?> = decryptPromptCoordinator.prompt

    override val unavailableReason: String? = null

    private var playJob: Job? = null
    private var restoreQualityJob: Job? = null
    private var consecutiveFailures = 0

    // mpv 已载入的曲目；冷启动恢复出的曲目只有元数据，首次播放时才取地址载入
    private var loadedSongId: Long? = null
    private var loadedTrackId: TrackId? = null
    // 已载入曲目的播放地址，供尾部分析读取
    private var loadedUrl: String? = null
    private var currentDeclaredLevel: String? = null
    private var currentAudioInfo: MpvAudioInfo? = null
    private var restoreAttempted = false
    private val startupAutoPlayGate = StartupAutoPlayGate()
    private var lastPeriodicSaveMs = 0L

    // 播放时长上报：累计实际发声的挂钟时长，暂停段不计
    private var reportingSongId: Long? = null
    private var reportingItem: QueueItem? = null
    private var reportingSource: PlaySource? = null
    private var playedMs = 0L
    private var playingSince: Long? = null

    // 交叉淡化：触发位置由 mpv 事件线程读取，其余状态只在主线程读写
    @Volatile private var crossfadeEnabled = false
    private var crossfadeSettingMs = CrossfadePolicy.DEFAULT_DURATION_MS
    @Volatile private var smartCrossfadeEnabled = false
    @Volatile private var previousRestartsTrack = true
    private val pcmDecoder = MpvPcmDecoder()
    private val edgeAnalyzer = MpvEdgeAnalyzer(pcmDecoder)

    // 音量平衡：每首歌只测一次，结果持久缓存
    @Volatile private var loudnessEnabled = false
    private val loudnessMeter = TrackLoudnessMeter(LoudnessStore(loudnessStoreFile), pcmDecoder)
    private var loudnessJob: Job? = null
    private var loudnessPredictJob: Job? = null
    private var crossfadePlan: CrossfadePlan? = null
    private var crossfadePrepareJob: Job? = null
    private val climaxTracker = ClimaxSegmentTracker()
    @Volatile private var climaxEndMs = Long.MAX_VALUE
    @Volatile private var crossfadeTriggerMs = Long.MAX_VALUE

    // 每首歌只尝试预载一次，避免失败后每个 tick 重复取地址
    private var crossfadeAttemptedSongId: Long? = null

    // 独占输出设置；独占失败后引擎本次运行改用共享，重新打开开关或下次启动再试
    @Volatile private var exclusiveEnabled = false

    // DLNA 投放状态：非空时出声与控制路由到远端渲染会话，本机 mpv 停止解码
    @Volatile private var activeDlnaSession: DlnaCastSession? = null
    private var dlnaSessionJobs: Job? = null
    private var dlnaFirewallJob: Job? = null
    private var dlnaFirewallHintShown = false
    private var dlnaDisconnectedHandled = false

    // mpv 上报的最新进度，界面不可见期间节流推送时暂存
    @Volatile
    private var latestPositionMs = 0L

    // 本回调最近一次推送的进度；进度被跳转、切歌或恢复改写后两者不等，暂存值即作废
    @Volatile
    private var lastPushedPositionMs = Long.MIN_VALUE

    @Volatile
    private var podcastProgressMap: Map<Long, PodcastProgressEntry> = emptyMap()

    // 必须最后创建：mpv 事件线程一启动就可能回调，此前所有状态字段须已初始化
    private val engine = MpvEnginePair(this, scope, engineOptions, audioCache?.dir, onRecordingFinished = ::commitRecording)
    // 替换 af 会同步阻塞，放到串行的 IO 线程上，避免拖动均衡器时卡住界面
    private val equalizerApplyDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val equalizerDebouncer = EqualizerApplyDebouncer(scope) { enabled, profile ->
        scope.launch(equalizerApplyDispatcher) {
            runCatching { engine.setEqualizer(enabled, profile) }
                .onFailure { AppLogger.e(TAG, "应用均衡器失败", it) }
        }
    }
    private var eqDeviceJob: Job? = null
    private var eqConfigJob: Job? = null

    init {
        scope.launch {
            while (true) {
                if (!_isPlaying.value) _isPlaying.first { it }
                delay(TICK_INTERVAL_MS)
                onTick()
            }
        }
        scope.launch {
            // 回到前台补推暂存进度，只在进度仍是本回调写入时才补
            AppVisibility.uiHidden.drop(1).collect { hidden ->
                if (!hidden && activeDlnaSession == null && _currentPosition.value == lastPushedPositionMs) {
                    pushPosition(latestPositionMs)
                }
            }
        }
        scope.launch { restoreAudioDevice() }
        scope.launch { restoreVolume() }
        scope.launch {
            settingsPreferences.crossfadeEnabled.collect { enabled ->
                crossfadeEnabled = enabled
                if (!enabled) abortCrossfadePlan()
            }
        }
        scope.launch { settingsPreferences.crossfadeDurationMs.collect { crossfadeSettingMs = it } }
        scope.launch { settingsPreferences.smartCrossfadeEnabled.collect { smartCrossfadeEnabled = it } }
        scope.launch { settingsPreferences.previousRestartsTrack.collect { previousRestartsTrack = it } }
        if (podcastProgressPreferences != null) {
            scope.launch {
                podcastProgressPreferences.entries.collect { entries ->
                    podcastProgressMap = entries.associateBy(PodcastProgressEntry::songId)
                }
            }
        }
        scope.launch {
            settingsPreferences.exclusiveOutput.collect { enabled ->
                exclusiveEnabled = enabled
                if (enabled) abortCrossfadePlan()
                engine.setExclusive(enabled)
            }
        }
        scope.launch {
            settingsPreferences.loudnessNormalizationEnabled.collect { enabled ->
                loudnessEnabled = enabled
                if (enabled) {
                    applyLoudness()
                    predictQueueLoudness(playbackQueue.items.value, playbackQueue.currentIndex.value)
                } else {
                    loudnessJob?.cancel()
                    cancelLoudnessPrediction()
                    engine.setTrackGain(null)
                }
            }
        }
        dlnaCastManager?.let { manager ->
            scope.launch {
                var previousSession: DlnaCastSession? = null
                manager.session.collect { newSession ->
                    if (newSession === previousSession) return@collect
                    val oldSession = previousSession
                    previousSession = newSession
                    onDlnaSessionChanged(oldSession, newSession)
                }
            }
        }
        equalizerRepository?.let { repo ->
            eqDeviceJob = scope.launch {
                combine(_audioDevice, _audioDevices) { name, devices ->
                    resolveEqualizerDevice(name, devices)
                }
                    .distinctUntilChanged()
                    .collect { (deviceKey, deviceName) ->
                        repo.setActiveDevice(deviceKey, deviceName)
                    }
            }
            eqConfigJob = scope.launch {
                combine(repo.config, repo.activeDeviceKey) { cfg, key ->
                    cfg.enabled to cfg.profileForDevice(key)
                }
                    .distinctUntilChanged()
                    .collect { (enabled, profile) ->
                        equalizerDebouncer.submit(enabled, profile)
                    }
            }
        }
    }

    // 保存的设备已不在系统列表里时保持跟随系统默认，偏好不清除，设备插回后下次启动仍可用
    private suspend fun restoreAudioDevice() {
        val saved = desktopPreferences.audioDevice.first()
        val devices = runCatching { withContext(Dispatchers.IO) { engine.audioDevices() } }
            .onFailure { AppLogger.w(TAG, "初始化枚举音频设备失败", it) }
            .getOrDefault(emptyList())
        _audioDevices.value = devices
        if (saved == AUTO_AUDIO_DEVICE || devices.none { it.name == saved }) return
        val switched = runCatching { withContext(Dispatchers.IO) { engine.setAudioDevice(saved) } }
            .getOrDefault(false)
        if (switched) _audioDevice.value = saved
    }

    private suspend fun restoreVolume() {
        val saved = desktopPreferences.volume.first()
        val lastAudible = desktopPreferences.lastAudibleVolume.first()
        // 读取期间用户已调过音量时不再覆盖
        if (volumeReady) return
        volumeReady = true
        _lastAudibleVolume.value = lastAudible
        _volume.value = saved
        engine.setVolume(saved)
    }

    override fun refreshAudioDevices() {
        val devices = engine.audioDevices()
        // 读取失败时返回空列表，不据此判断设备已断开
        if (devices.isEmpty()) return
        _audioDevices.value = devices
        val current = _audioDevice.value
        if (current != AUTO_AUDIO_DEVICE && devices.none { it.name == current } && engine.setAudioDevice(AUTO_AUDIO_DEVICE)) {
            _audioDevice.value = AUTO_AUDIO_DEVICE
            _messages.tryEmit(AppI18n.current.desktop.audioDeviceDisconnectedToast)
        }
    }

    override fun setAudioDevice(name: String) {
        if (name == _audioDevice.value) return
        if (!engine.setAudioDevice(name)) {
            _messages.tryEmit(AppI18n.current.desktop.audioDeviceSwitchFailedToast)
            return
        }
        _audioDevice.value = name
        scope.launch { desktopPreferences.saveAudioDevice(name) }
    }

    // 恢复上次退出时的队列、播放模式与曲目进度，恢复后保持暂停
    override suspend fun initController() {
        if (restoreAttempted) return
        restoreAttempted = true
        scope.launch {
            preferences.intelligencePreferred.collect { intelligencePreferred = it }
        }
        val mode = stateStore.loadPlayMode()
        val queueState = stateStore.loadQueueState()
        val lastTrack = stateStore.loadLastTrack()
        // 读取期间用户已开始播放时不再覆盖
        if (_nowPlaying.value != null || !playbackQueue.isEmpty) return

        playbackQueue.setPlayMode(mode)
        playbackQueue.restore(queueState.queue, queueState.currentIndex, queueState.playContext, queueState.playSource)
        personalFm.onQueueRestored()
        if (lastTrack == null) return

        val current = playbackQueue.currentItem()
        if (current == null || current.songId != lastTrack.songId) {
            val index = playbackQueue.items.value.indexOfFirst { it.songId == lastTrack.songId }
            if (index >= 0) {
                playbackQueue.setCurrentIndex(index)
            } else {
                playbackQueue.replaceWithSingle(QueueItem(lastTrack.songId, lastTrack.title, lastTrack.artist, lastTrack.coverUrl))
            }
        }
        _nowPlaying.value = NowPlaying(
            mediaId = lastTrack.songId.toString(),
            title = lastTrack.title,
            artist = lastTrack.artist,
            artworkUri = lastTrack.coverUrl.takeIf { it.isNotBlank() }
        )
        _currentPosition.value = lastTrack.lastPositionMs
        _duration.value = lastTrack.durationMs
        playbackQueue.currentItem()?.let { launchRestoreDeclaredLevel(it, playbackQueue.playContext.value) }
    }

    override suspend fun autoPlayOnStartupIfNeeded() {
        val enabled = settingsPreferences.autoPlayOnStartup.first()
        val hasRestorable = _nowPlaying.value != null && playbackQueue.currentItem() != null
        val alreadyActive = _isPlaying.value || _playWhenReady.value || loadedSongId != null
        if (!startupAutoPlayGate.tryConsume(enabled, hasRestorable, alreadyActive)) return
        playIndex(
            index = playbackQueue.currentIndex.value,
            startMs = _currentPosition.value,
            fadeInMs = StartupAutoPlayPolicy.FADE_IN_DURATION_MS
        )
    }

    override fun playQueue(
        items: List<QueueItem>,
        startIndex: Int,
        playContext: String?,
        source: PlaySource?,
        startPositionMs: Long
    ) {
        if (items.isEmpty()) return
        val seq = ++intelligenceRequestSeq
        playQueueInternal(items, startIndex, playContext, source, startPositionMs)
        if (playContext == null && intelligencePreferred &&
            com.lin0721.linmusic.core.player.IntelligenceModePolicy.isNeteaseLikedPlaylistSource(source)
        ) {
            val seedItem = items.getOrNull(startIndex.coerceIn(items.indices)) ?: return
            scope.launch {
                val likedId = repository.getLikedPlaylistId().getOrNull() ?: return@launch
                if (!com.lin0721.linmusic.core.player.IntelligenceModePolicy.canAutoEnter(
                        intelligencePreferred = intelligencePreferred,
                        playContext = playContext,
                        source = source,
                        likedPlaylistId = likedId,
                        seedItem = seedItem
                    ) || intelligenceRequestSeq != seq
                ) return@launch
                val tracks = repository.getIntelligenceSongs(seedItem.songId, likedId).first().getOrNull()
                // 请求期间用户已切歌则放弃替换，避免切回种子歌曲
                if (intelligenceRequestSeq != seq || playbackQueue.currentItem()?.songId != seedItem.songId) return@launch
                if (!tracks.isNullOrEmpty()) {
                    val intelligenceItems = listOf(seedItem) + tracks.map { track ->
                        QueueItem(
                            songId = track.id,
                            title = track.name,
                            artist = track.ar.joinToString("/") { it.name },
                            coverUrl = track.al.picUrl
                        )
                    }
                    playQueueInternal(intelligenceItems, 0, CONTEXT_INTELLIGENCE, source, startPositionMs)
                } else {
                    _messages.tryEmit(AppI18n.current.player.core.heartModeFallbackToast)
                }
            }
        }
    }

    private fun playQueueInternal(
        items: List<QueueItem>,
        startIndex: Int,
        playContext: String?,
        source: PlaySource?,
        startPositionMs: Long
    ) {
        if (items.isEmpty()) return

        if (playContext != CONTEXT_PERSONAL_FM) {
            personalFm.cancel()
        }
        if (PlatformRadioController.parse(playContext) == null) {
            platformRadio.cancel()
        }

        when (playContext) {
            SimilarRoamingController.CONTEXT_ROAMING -> roaming.prepare()
            CONTEXT_PERSONAL_FM -> personalFm.prepare()
            CONTEXT_INTELLIGENCE -> {
                // 备份进入心动模式前的队列，心动中重复开启时保留最初的备份
                if (playbackQueue.playContext.value != CONTEXT_INTELLIGENCE) playbackQueue.takeSnapshot()
            }
        }

        val playingSongId = _nowPlaying.value?.songId
        val loadedItemBeforeReplace = playbackQueue.currentItem()
        val loadedMediaIdBeforeReplace =
            (loadedSongId ?: _nowPlaying.value?.songId?.takeIf { activeDlnaSession != null })?.toString()
        val isLoadedBeforeReplace = loadedSongId != null || (activeDlnaSession != null && _nowPlaying.value != null)
        val isPendingBeforeReplace = playJob?.isActive == true
        val targetBeforeReplace = items[startIndex.coerceIn(items.indices)]
        val willReuseLoaded = canReuseLoadedTrack(
            loadedMediaId = loadedMediaIdBeforeReplace,
            loadedItem = loadedItemBeforeReplace,
            isLoaded = isLoadedBeforeReplace,
            isPendingSwitch = isPendingBeforeReplace,
            target = targetBeforeReplace,
            playContext = playContext,
            startPositionMs = startPositionMs
        )
        val willReusePending = _playWhenReady.value && isSamePendingTrack(
            isPendingSwitch = isPendingBeforeReplace,
            pendingItem = loadedItemBeforeReplace,
            target = targetBeforeReplace,
            playContext = playContext,
            startPositionMs = startPositionMs
        )
        val isSeedBeforeReplace =
            (playContext == CONTEXT_INTELLIGENCE || playContext == SimilarRoamingController.CONTEXT_ROAMING) &&
                targetBeforeReplace.songId == playingSongId
        if (!willReuseLoaded && !willReusePending && !isSeedBeforeReplace) {
            flushCurrentPodcastProgress(markFinished = false)
        }

        playbackQueue.startContext(playContext)
        playbackQueue.setPlaySource(source)
        playbackQueue.replaceAll(items, startIndex)
        consecutiveFailures = 0
        saveQueueState()
        predictQueueLoudness(items, playbackQueue.currentIndex.value)

        val index = playbackQueue.currentIndex.value
        val target = playbackQueue.itemAt(index)
        val isSeedPlaying = target != null && target.songId == playingSongId
        if ((playContext == CONTEXT_INTELLIGENCE || playContext == SimilarRoamingController.CONTEXT_ROAMING) && isSeedPlaying) {
            // 以当前曲目为种子时平滑衔接，不重载音频
            prefetchRoaming(target.songId)
            return
        }
        if (willReuseLoaded) {
            if (!_playWhenReady.value) resume()
            return
        }
        if (willReusePending) {
            return
        }
        playIndex(index, startPositionFor(index, startPositionMs, playContext))
    }

    override fun playAudio(
        songId: Long,
        url: String,
        title: String,
        artist: String,
        coverUrl: String,
        startPosition: Long,
        playContext: String?
    ) {
        if (playContext != CONTEXT_PERSONAL_FM) {
            personalFm.cancel()
        }
        if (PlatformRadioController.parse(playContext) == null) {
            platformRadio.cancel()
        }
        playbackQueue.replaceWithSingle(QueueItem(songId, title, artist, coverUrl))
        playbackQueue.startContext(playContext)
        playbackQueue.setPlaySource(null)
        consecutiveFailures = 0
        saveQueueState()
        playIndex(0, startPosition, knownUrl = url)
    }

    override fun addToPlayNext(items: List<QueueItem>) {
        if (items.isEmpty()) return
        if (playbackQueue.isEmpty) {
            playQueue(items, 0, null)
            return
        }
        playbackQueue.insertNext(items)
        saveQueueState()
    }

    override fun playNextNow(item: QueueItem, startPositionMs: Long) {
        if (playbackQueue.isEmpty) {
            playQueue(listOf(item), 0, null, startPositionMs = startPositionMs)
            return
        }
        playbackQueue.insertNext(listOf(item))
        consecutiveFailures = 0
        saveQueueState()
        playIndex(playbackQueue.currentIndex.value + 1, startPositionMs.coerceAtLeast(0L))
    }

    override fun appendToQueue(items: List<QueueItem>) {
        if (items.isEmpty()) return
        if (playbackQueue.isEmpty) {
            playQueue(items, 0, null)
            return
        }
        playbackQueue.append(items)
        saveQueueState()
    }

    override fun extendQueue(source: PlaySource, items: List<QueueItem>) {
        if (playbackQueue.playSource.value != source) return
        if (playbackQueue.extend(items)) saveQueueState()
    }

    override fun playNext() {
        flushCurrentPodcastProgress(markFinished = false)
        consecutiveFailures = 0
        nextIndex(fromUser = true)?.let { playIndex(it, startPositionFor(it)) }
    }

    override fun playPrevious() {
        if (personalFm.isPersonalFm || playbackQueue.isEmpty) return
        flushCurrentPodcastProgress(markFinished = false)
        consecutiveFailures = 0
        val prevIndex = playbackQueue.previousIndex()
        playIndex(prevIndex, startPositionFor(prevIndex))
    }

    override fun skipToPrevious() {
        if (personalFm.isPersonalFm) return
        if (previousRestartsTrack &&
            playbackQueue.playContext.value != CONTEXT_PODCAST &&
            _currentPosition.value > RESTART_THRESHOLD_MS
        ) {
            seekTo(0)
        } else {
            playPrevious()
        }
    }

    override fun playAtIndex(index: Int) {
        if (index !in 0 until playbackQueue.size) return
        consecutiveFailures = 0
        if (index == playbackQueue.currentIndex.value) {
            val currentItem = playbackQueue.currentItem()
            val targetItem = playbackQueue.itemAt(index)
            val playContext = playbackQueue.playContext.value
            if (canReuseCurrentTrack(targetItem, playContext, 0L)) {
                if (!_playWhenReady.value) resume()
                return
            }
            if (_playWhenReady.value && isSamePendingTrack(
                    isPendingSwitch = playJob?.isActive == true,
                    pendingItem = currentItem,
                    target = targetItem,
                    playContext = playContext,
                    startPositionMs = 0L
                )
            ) {
                return
            }
        }
        flushCurrentPodcastProgress(markFinished = false)
        playIndex(index, startPositionFor(index))
    }

    override fun removeFromQueue(index: Int) {
        if (index !in 0 until playbackQueue.size || playbackQueue.size <= 1) return
        if (index == playbackQueue.currentIndex.value) {
            flushCurrentPodcastProgress(markFinished = false)
        }
        val replayIndex = playbackQueue.removeAt(index)
        if (replayIndex >= 0) playIndex(replayIndex, startPositionFor(replayIndex))
        saveQueueState()
    }

    override fun moveInQueue(from: Int, to: Int) {
        if (playbackQueue.move(from, to)) saveQueueState()
    }

    override fun reverseQueue() {
        val ctx = playbackQueue.playContext.value
        if (personalFm.isPersonalFm ||
            ctx == SimilarRoamingController.CONTEXT_ROAMING ||
            ctx == CONTEXT_INTELLIGENCE
        ) return
        val wasShuffle = playbackQueue.playMode.value == PlayMode.SHUFFLE
        if (!playbackQueue.reverseOrder()) return
        if (wasShuffle) {
            stateStore.savePlayMode(PlayMode.LIST_LOOP)
        }
        abortCrossfadePlan()
        saveQueueState()
        predictQueueLoudness(playbackQueue.items.value, playbackQueue.currentIndex.value)
    }

    // 与 Android 一致：只保留当前曲目并回到开头暂停
    override fun clearQueue() {
        val kept = playbackQueue.keepOnlyCurrent()
        decryptPromptCoordinator.clear()
        abortCrossfadePlan()
        restoreQualityJob?.cancel()
        playJob?.cancel()
        finishReporting()
        _playWhenReady.value = false
        _isPlaying.value = false
        _currentPosition.value = 0L
        if (kept == null) {
            engine.stop()
            releaseCurrentProxyToken()
            loadedSongId = null
            loadedTrackId = null
            _nowPlaying.value = null
            _duration.value = 0L
            clearQuality()
        } else if (loadedSongId == kept.songId) {
            engine.setPaused(true)
            engine.seekTo(0L)
        }
        saveQueueState()
        saveState()
    }

    // 切换或退出账户时彻底停止播放并清空队列与持久化状态
    override fun stopAndClearQueue() {
        decryptPromptCoordinator.clear()
        abortCrossfadePlan()
        restoreQualityJob?.cancel()
        playJob?.cancel()
        finishReporting()
        playbackQueue.clear()
        _playWhenReady.value = false
        _isPlaying.value = false
        engine.stop()
        releaseCurrentProxyToken()
        loadedSongId = null
        loadedTrackId = null
        _nowPlaying.value = null
        _currentPosition.value = 0L
        _duration.value = 0L
        clearQuality()
        saveQueueState()
        saveState()
    }

    override fun toggleShuffle() {
        if (personalFm.isPersonalFm) return
        applyMode(if (playbackQueue.playMode.value == PlayMode.SHUFFLE) PlayMode.LIST_LOOP else PlayMode.SHUFFLE)
    }

    override fun toggleRepeat() {
        if (personalFm.isPersonalFm) return
        applyMode(if (playbackQueue.playMode.value == PlayMode.SINGLE_LOOP) PlayMode.LIST_LOOP else PlayMode.SINGLE_LOOP)
    }

    override fun rotatePlayMode() {
        if (personalFm.isPersonalFm) return
        applyMode(
            when (playbackQueue.playMode.value) {
                PlayMode.LIST_LOOP -> PlayMode.SHUFFLE
                PlayMode.SHUFFLE -> PlayMode.SINGLE_LOOP
                PlayMode.SINGLE_LOOP -> PlayMode.LIST_LOOP
            }
        )
    }

    private fun applyMode(mode: PlayMode) {
        playbackQueue.applyMode(mode, playbackQueue.currentItem())
        stateStore.savePlayMode(mode)
        saveQueueState()
    }

    override fun pause() {
        flushCurrentPodcastProgress(markFinished = false)
        val dlna = activeDlnaSession
        if (dlna != null) {
            _playWhenReady.value = false
            scope.launch { dlna.pause() }
            saveState()
            return
        }
        _playWhenReady.value = false
        engine.setPaused(true)
        saveState()
    }

    override fun resume() {
        startupAutoPlayGate.markHandled()
        if (_nowPlaying.value == null) return
        val dlna = activeDlnaSession
        if (dlna != null) {
            _playWhenReady.value = true
            scope.launch { dlna.play() }
            return
        }
        val current = playbackQueue.currentItem()
        // 恢复出的曲目尚未载入，按记录的进度取地址起播
        if (current != null && loadedSongId != current.songId) {
            playIndex(playbackQueue.currentIndex.value, _currentPosition.value)
            return
        }
        _playWhenReady.value = true
        engine.setPaused(false)
    }

    override fun togglePlayPause() {
        if (_playWhenReady.value) pause() else resume()
    }

    override fun seekTo(positionMs: Long) {
        if (climaxTracker.cancel()) stopClimaxSchedule()
        val target = positionMs.coerceAtLeast(0L)
        _currentPosition.value = target
        val dlna = activeDlnaSession
        if (dlna != null) {
            scope.launch { dlna.seekTo(target) }
            saveState()
            return
        }
        if (loadedSongId != null) engine.seekTo(target)
        saveState()
    }

    override fun reloadCurrentTrack() {
        val index = playbackQueue.currentIndex.value
        if (index in 0 until playbackQueue.size) playIndex(index, _currentPosition.value)
    }

    override fun setSleepTimer(minutes: Int) {
        sleepTimer.start(minutes)
    }

    override fun setPositionUpdateInterval(intervalMs: Long) = Unit

    override fun cancelPendingSkip(): Boolean = false

    override fun disableRoaming() {
        roaming.disable()
    }

    override fun disableIntelligence() {
        // 作废进行中的推荐请求，避免关闭后又被切回心动队列
        intelligenceRequestSeq++
        setIntelligencePreferred(false)
        if (playbackQueue.playContext.value != CONTEXT_INTELLIGENCE) return
        playbackQueue.exitSpecialContext()
        saveQueueState()
    }

    override fun setIntelligencePreferred(enabled: Boolean) {
        intelligencePreferred = enabled
        scope.launch { preferences.saveIntelligencePreferred(enabled) }
    }

    override fun toggleIntelligence() {
        if (playbackQueue.playContext.value == CONTEXT_INTELLIGENCE) {
            disableIntelligence()
            return
        }
        val current = playbackQueue.currentItem()
        if (current != null && current.effectivePlatform != MusicPlatform.NETEASE) {
            _messages.tryEmit(AppI18n.current.player.core.heartModeNeteaseOnlyToast)
            return
        }
        if (current == null) {
            setIntelligencePreferred(true)
            _messages.tryEmit(AppI18n.current.player.core.heartModeLikedOnlyToast)
            return
        }
        val source = playbackQueue.playSource.value
        val seq = ++intelligenceRequestSeq
        // 手动开启不限歌单，以当前歌为种子立即进入；playlistId 传 0 由仓库取红心歌单
        scope.launch {
            val tracks = repository.getIntelligenceSongs(current.songId, 0L).first().getOrNull()
            if (intelligenceRequestSeq != seq || playbackQueue.currentItem()?.songId != current.songId) return@launch
            if (!tracks.isNullOrEmpty()) {
                val intelligenceItems = listOf(current) + tracks.map { track ->
                    QueueItem(
                        songId = track.id,
                        title = track.name,
                        artist = track.ar.joinToString("/") { it.name },
                        coverUrl = track.al.picUrl
                    )
                }
                setIntelligencePreferred(true)
                playQueueInternal(intelligenceItems, 0, CONTEXT_INTELLIGENCE, source, 0L)
                _messages.tryEmit(AppI18n.current.home.toastHeartModeStarted)
            } else {
                _messages.tryEmit(AppI18n.current.home.toastHeartModeFailed)
            }
        }
    }

    override fun startPersonalFm(items: List<QueueItem>) {
        if (items.isEmpty()) return
        val inferred = items.first().effectivePlatform.takeIf { it.usesPlatformRepository } ?: MusicPlatform.NETEASE
        startPersonalFm(items, inferred)
    }

    override fun startPersonalFm(items: List<QueueItem>, platform: MusicPlatform) {
        if (items.isEmpty()) return
        personalFm.setPlatform(platform)
        playQueue(items, 0, playContext = CONTEXT_PERSONAL_FM)
    }

    override fun disablePersonalFm() {
        personalFm.disable()
    }

    override fun trashCurrentFmSong() {
        if (!personalFm.isPersonalFm) return
        personalFm.trashCurrent(currentPlayedSeconds()) { nextIndex ->
            consecutiveFailures = 0
            playIndex(nextIndex, climaxStartFor(playbackQueue.itemAt(nextIndex)))
        }
    }

    override fun switchPersonalFmMode(mode: PersonalFmMode) {
        personalFm.switchMode(mode)
    }

    override fun switchPersonalFmPlatform(platform: MusicPlatform) {
        personalFm.switchPlatform(platform)
    }

    override fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        volumeReady = true
        _volume.value = clamped
        if (clamped > 0) _lastAudibleVolume.value = clamped
        engine.setVolume(clamped)
        saveVolumeDebounced()
    }

    // 拖动滑块会连续触发，停手后才写盘
    private fun saveVolumeDebounced() {
        volumeSaveJob?.cancel()
        volumeSaveJob = scope.launch {
            delay(VOLUME_SAVE_DELAY_MS)
            desktopPreferences.saveVolume(_volume.value, _lastAudibleVolume.value)
        }
    }

    override fun replayAfterDecryptInstall() {
        decryptPromptCoordinator.replay(
            currentIndex = playbackQueue.currentIndex.value,
            queueSize = playbackQueue.size
        ) { targetIndex, startPositionMs ->
            consecutiveFailures = 0
            playIndex(targetIndex, startMs = startPositionMs, playWhenReady = true)
        }
    }

    override fun dismissDecryptInstallPrompt() {
        decryptPromptCoordinator.dismiss(
            currentIndex = playbackQueue.currentIndex.value,
            queueSize = playbackQueue.size
        ) { targetIndex, startPositionMs ->
            scope.launch {
                settingsPreferences.setDecryptComponentPromptSuppressed(true)
                // 等待偏好落盘后再重走正常播放，避免再次弹出下载窗口
                playIndex(targetIndex, startMs = startPositionMs, playWhenReady = true)
            }
        }
    }

    // 退出时同步落盘，异步写入来不及在进程结束前完成
    override fun release() {
        decryptPromptCoordinator.clear()
        restoreQualityJob?.cancel()
        playJob?.cancel()
        dlnaSessionJobs?.cancel()
        dlnaFirewallJob?.cancel()
        sleepTimer.cancel()
        roaming.cancel()
        personalFm.cancel()
        platformRadio.cancel()
        clearClimaxSegment()
        volumeSaveJob?.cancel()
        eqDeviceJob?.cancel()
        eqConfigJob?.cancel()
        equalizerDebouncer.cancel()
        finishReporting()
        val state = currentPlaybackState()
        val saveVolume = volumeReady
        val volumeNow = _volume.value
        val lastAudibleNow = _lastAudibleVolume.value
        val items = playbackQueue.original
        val index = playbackQueue.currentIndexInOriginal()
        val context = playbackQueue.playContext.value
        val source = playbackQueue.playSource.value
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(EXIT_SAVE_TIMEOUT_MS) {
                runCatching {
                    if (state != null) preferences.savePlaybackState(state)
                    preferences.saveQueueState(items, index, context, source)
                    if (saveVolume) desktopPreferences.saveVolume(volumeNow, lastAudibleNow)
                }.onFailure { AppLogger.w(TAG, "退出时保存播放状态失败", it) }
            }
        }
        engine.release()
        releaseAllProxyTokens()
        localDecryptProxy?.close()
    }

    override fun onPositionChanged(positionMs: Long) {
        latestPositionMs = positionMs
        // 界面不可见时按秒推送，后退或跳转照常立即推送
        val delta = positionMs - _currentPosition.value
        if (!AppVisibility.uiHidden.value || delta < 0L || delta >= HIDDEN_POSITION_STEP_MS) {
            pushPosition(positionMs)
        }
        if (positionMs >= crossfadeTriggerMs) {
            crossfadeTriggerMs = Long.MAX_VALUE
            scope.launch { startCrossfade() }
        }
        if (positionMs >= climaxEndMs) {
            climaxEndMs = Long.MAX_VALUE
            scope.launch { finishClimaxSegment() }
        }
    }

    private fun pushPosition(positionMs: Long) {
        lastPushedPositionMs = positionMs
        _currentPosition.value = positionMs
    }

    override fun onDurationChanged(durationMs: Long) {
        _duration.value = durationMs
    }

    // 以下回调来自 mpv 事件线程，涉及计时与计数的状态统一切回主线程处理
    override fun onPauseChanged(paused: Boolean) {
        scope.launch {
            _isPlaying.value = !paused && _nowPlaying.value != null
            if (paused) pauseClock() else startClock()
        }
    }

    override fun onFileLoaded() {
        scope.launch {
            consecutiveFailures = 0
            _isPlaying.value = _playWhenReady.value
            startClock()
        }
    }

    override fun onAudioInfoChanged(info: MpvAudioInfo) {
        scope.launch {
            val mediaId = _nowPlaying.value?.mediaId ?: return@launch
            // 切歌等待取地址期间 loadedSongId 为空，忽略旧引擎滞后事件
            if (loadedSongId?.toString() != mediaId) return@launch
            currentAudioInfo = info
            publishQuality(mediaId, info)
        }
    }

    // 音量平衡中途开启时给当前歌补上增益
    private fun applyLoudness() {
        loudnessJob?.cancel()
        if (!loudnessEnabled) return
        val songId = loadedSongId ?: return
        val trackId = loadedTrackId ?: currentQueueItem.value?.takeIf { it.songId == songId }?.effectiveTrackId
            ?: if (songId >= 0L) TrackId.netease(songId) else TrackId.of(MusicPlatform.NETEASE, songId.toString())
        val url = loadedUrl ?: return
        loudnessJob = scope.launch {
            val gainDb = resolveGainDb(trackId, songId, url) ?: return@launch
            if (loudnessEnabled && loadedSongId == songId) engine.setTrackGain(gainDb)
        }
    }

    // 缓存（含网易/酷狗值）> 本地标签 > 起播前限时测量，超时用兜底值；waitFully 供预载下一首等测完
    private suspend fun resolveGainDb(trackId: TrackId, songId: Long, uri: String, waitFully: Boolean = false): Double? {
        if (!loudnessEnabled) return null
        loudnessMeter.cachedGainDb(trackId)?.let { return it }
        val local = DesktopReplayGainReader.isLocalUri(uri)
        if (local) {
            DesktopReplayGainReader.trackLoudness(uri)?.let {
                loudnessMeter.remember(trackId, it, LoudnessSource.TAG)
                return LoudnessPolicy.gainDb(it)
            }
        }
        val measured = if (waitFully) {
            loudnessMeter.measure(trackId, uri, fullTrack = local)
        } else {
            loudnessMeter.measureBeforeStart(trackId, uri, fullTrack = local) { delayedDb ->
                scope.launch {
                    if (loudnessEnabled && loadedSongId == songId) engine.setTrackGain(delayedDb)
                }
            }
        }
        return measured ?: LoudnessPolicy.FALLBACK_GAIN_DB
    }

    private fun cancelLoudnessPrediction() {
        loudnessPredictJob?.cancel()
        loudnessMeter.cancelAll()
    }

    // 按播放顺序串行测量队列里的本地与已下载歌曲
    private fun predictQueueLoudness(items: List<QueueItem>, startIndex: Int) {
        cancelLoudnessPrediction()
        if (!loudnessEnabled || items.isEmpty()) return
        val from = startIndex.coerceIn(0, items.size - 1)
        val ordered = items.subList(from, items.size) + items.subList(0, from)
        loudnessPredictJob = scope.launch(Dispatchers.IO) {
            for (item in ordered) {
                val path = item.localUri?.takeIf { it.isNotBlank() }
                    ?: if (platformEnablement.routesToRepository(item.effectivePlatform)) localAudioOf(item)
                    else if (item.external == null) lookupOfflineNetease(item).path else null
                if (path != null) {
                    loudnessMeter.enqueue(
                        listOf(LoudnessMeasureRequest(item.songId, path, fullTrack = true, trackId = item.effectiveTrackId))
                    )
                }
            }
        }
    }

    private fun canReuseCurrentTrack(
        target: QueueItem?,
        playContext: String?,
        startPositionMs: Long
    ): Boolean {
        val loadedMediaId =
            (loadedSongId ?: _nowPlaying.value?.songId?.takeIf { activeDlnaSession != null })?.toString()
        val isLoaded = loadedSongId != null || (activeDlnaSession != null && _nowPlaying.value != null)
        return canReuseLoadedTrack(
            loadedMediaId = loadedMediaId,
            loadedItem = playbackQueue.currentItem(),
            isLoaded = isLoaded,
            isPendingSwitch = playJob?.isActive == true,
            target = target,
            playContext = playContext,
            startPositionMs = startPositionMs
        )
    }

    private fun flushCurrentPodcastProgress(markFinished: Boolean = false) {
        if (playbackQueue.playContext.value != CONTEXT_PODCAST) return
        if (!markFinished && loadedSongId == null && activeDlnaSession == null) return
        val currentItem = playbackQueue.currentItem() ?: return
        val loadedId = loadedSongId ?: _nowPlaying.value?.songId
        if (loadedId != null && loadedId != currentItem.songId) return
        val dur = _duration.value.coerceAtLeast(currentItem.durationMs)
        val entry = buildPodcastFlushEntry(
            songId = currentItem.songId,
            title = currentItem.title,
            subtitle = currentItem.artist,
            coverUrl = currentItem.coverUrl,
            radioId = currentItem.radioId,
            positionMs = _currentPosition.value,
            durationMs = dur,
            nowMs = System.currentTimeMillis(),
            markFinished = markFinished
        ) ?: return
        podcastProgressMap = podcastProgressMap + (entry.songId to entry)
        val prefs = podcastProgressPreferences ?: return
        scope.launch {
            try {
                prefs.upsert(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "播客进度立即落盘失败 songId=${entry.songId}", e)
            }
        }
    }

    private fun startPositionFor(
        index: Int,
        explicitStartMs: Long = 0L,
        playContext: String? = playbackQueue.playContext.value
    ): Long {
        val item = playbackQueue.itemAt(index) ?: return 0L
        val podcastResume = resolvePodcastResumePosition(item.songId, playContext, explicitStartMs, podcastProgressMap)
        return if (podcastResume > 0L) podcastResume else climaxStartFor(item, playContext)
    }

    // 只听高潮时的起播位置，其他情况和投屏时为 0
    private fun climaxStartFor(item: QueueItem?, playContext: String? = playbackQueue.playContext.value): Long =
        if (activeDlnaSession != null) 0L
        else ClimaxSegmentPolicy.startPositionFor(item, playContext, personalFm.currentMode.value)

    private fun applyClimaxSegment(item: QueueItem, startMs: Long, allowed: Boolean) {
        climaxEndMs = climaxTracker.onLoaded(
            item = item,
            playContext = playbackQueue.playContext.value,
            mode = personalFm.currentMode.value,
            startMs = startMs,
            allowed = allowed
        )?.endMs ?: Long.MAX_VALUE
    }

    private fun clearClimaxSegment() {
        climaxTracker.onLoading()
        climaxEndMs = Long.MAX_VALUE
    }

    // 改放整首后，按片段结尾准备好的淡化一并作废
    private fun stopClimaxSchedule() {
        climaxEndMs = Long.MAX_VALUE
        abortCrossfadePlan()
        crossfadeAttemptedSongId = null
    }

    // 淡化接管的瞬间可能拿新歌进度撞上旧歌结尾，按当前片段复核
    private fun finishClimaxSegment() {
        val segment = climaxTracker.segmentFor(loadedTrackId?.canonical) ?: return
        if (latestPositionMs < segment.endMs) climaxEndMs = segment.endMs else onEnded(isError = false)
    }

    // 高潮起点落在实际音频之外（多为只给试听片段）时一帧都放不出来，同一首改从头放
    private fun replayFromStartWithoutClimax(): Boolean {
        val segment = climaxTracker.segmentFor(loadedTrackId?.canonical) ?: return false
        if (segment.startMs == 0L || _currentPosition.value > segment.startMs) return false
        climaxTracker.cancel()
        playIndex(playbackQueue.currentIndex.value, playWhenReady = _playWhenReady.value)
        return true
    }

    override fun onEnded(isError: Boolean) {
        scope.launch {
            if (isError) {
                if (replayFromStartWithoutClimax()) return@launch
                AppLogger.w(TAG, "播放出错，跳到下一首")
                handleFailure(AppI18n.current.desktop.playbackTrackUnavailable)
            } else {
                flushCurrentPodcastProgress(markFinished = true)
                nextIndex(fromUser = false)?.let { playIndex(it, startPositionFor(it)) } ?: run { _isPlaying.value = false }
            }
        }
    }

    // 独占失败先退回共享从原进度重来，共享也打不开说明设备被占用或已失效，停下等用户处理，不当作歌曲故障跳过
    override fun onAudioOutputFailed() {
        scope.launch {
            val index = playbackQueue.currentIndex.value
            val positionMs = _currentPosition.value
            if (engine.exclusive) {
                engine.setExclusive(false)
                _messages.tryEmit(AppI18n.current.desktop.exclusiveOutputFallbackToast)
                if (playbackQueue.itemAt(index) != null) {
                    playIndex(index, positionMs, knownUrl = loadedUrl, knownDeclaredLevel = currentDeclaredLevel)
                }
                return@launch
            }
            _messages.tryEmit(AppI18n.current.desktop.audioDeviceBusyToast)
            _playWhenReady.value = false
            _isPlaying.value = false
            pauseClock()
            // 恢复播放时按当前进度重新载入
            loadedSongId = null
            loadedTrackId = null
        }
    }

    // 漫游/FM续接与定期存档，只在实际发声时推进
    private suspend fun onTick() {
        if (!_isPlaying.value) return
        val songId = loadedSongId ?: (if (activeDlnaSession != null) playbackQueue.currentItem()?.songId else null) ?: return
        val dur = _duration.value
        val isPlatformCurrent = playbackQueue.currentItem()?.effectivePlatform?.usesPlatformRepository == true
        if (dur > 0L && (isOnlineSong(songId) || isPlatformCurrent)) {
            val trackKey = loadedTrackId?.canonical
            if (!climaxTracker.checkDuration(trackKey, dur)) {
                stopClimaxSchedule()
                engine.seekTo(0L)
                _currentPosition.value = 0L
            }
            val (remainingMs, playedMs) = ClimaxSegmentPolicy.fmProgressFor(
                climaxTracker.segmentFor(trackKey),
                _currentPosition.value,
                dur
            )
            if (isOnlineSong(songId)) {
                roaming.onProgressTick(songId, remainingMs)
            }
            personalFm.onProgressTick(songId, remainingMs, playedMs)
            platformRadio.onProgressTick(songId, remainingMs)
        }
        maybePrepareCrossfade(songId)
        val now = System.currentTimeMillis()
        if (now - lastPeriodicSaveMs >= PERIODIC_STATE_SAVE_INTERVAL_MS) {
            lastPeriodicSaveMs = now
            saveState()
        }
    }

    private fun playIndex(
        index: Int,
        startMs: Long = 0L,
        knownUrl: String? = null,
        knownDeclaredLevel: String? = null,
        fadeInMs: Long = 0L,
        playWhenReady: Boolean = true
    ) {
        val item = playbackQueue.itemAt(index) ?: return
        startupAutoPlayGate.markHandled()
        decryptPromptCoordinator.clear()
        abortCrossfadePlan()
        crossfadeAttemptedSongId = null
        clearClimaxSegment()
        restoreQualityJob?.cancel()
        playJob?.cancel()
        finishReporting()
        // 取播放地址在弱网下可能很久才返回，界面已切到新歌，旧歌不能继续出声；换音质重载同一首不打断
        if (activeDlnaSession == null && loadedSongId != item.songId) engine.setPaused(true)
        playbackQueue.setCurrentIndex(index)
        loadedSongId = null
        loadedTrackId = null
        clearQuality()
        _currentPosition.value = startMs
        _duration.value = 0L
        _playWhenReady.value = playWhenReady
        _isPlaying.value = false
        _nowPlaying.value = NowPlaying(
            mediaId = item.songId.toString(),
            title = item.title,
            artist = item.artist,
            artworkUri = item.coverUrl.takeIf { it.isNotBlank() }
        )
        saveQueueState()
        playJob = scope.launch {
            val dlna = activeDlnaSession
            if (dlna != null) {
                castItemToSession(dlna, item, startMs, playWhenReady, knownUrl, knownDeclaredLevel)
                return@launch
            }
            val known = knownLocalPlayback(knownUrl, knownDeclaredLevel)
            if (known == null &&
                item.localUri.isNullOrBlank() &&
                localAudioOf(item) == null &&
                shouldPromptDecryptComponentDownload(
                    platform = item.effectivePlatform,
                    isDecryptorAvailable = encryptedAudioDecryptor.isAvailable,
                    isDlnaCasting = false,
                    isPromptSuppressed = settingsPreferences.decryptComponentPromptSuppressed.first()
                )
            ) {
                showDecryptInstallPrompt(index, item, startMs)
                return@launch
            }
            val playback = known ?: resolvePlayback(item).getOrElse { error ->
                AppLogger.w(TAG, "取播放地址失败 songId=${item.songId}", error)
                val failMsg = if (item.external != null || item.effectivePlatform.usesPlatformRepository) {
                    error.message?.takeIf { it.isNotBlank() } ?: AppI18n.current.desktop.playbackTrackNoSource(item.title)
                } else if (item.cloudFileId != null) {
                    AppI18n.current.player.core.cannotGetSongUrlError
                } else {
                    AppI18n.current.desktop.playbackTrackCopyrightOrVip(item.title)
                }
                handleFailure(failMsg)
                return@launch
            }
            try {
                // 换源和试听与片段时间对不上，从头放
                val localStartMs = if (!playback.allowClimax && startMs == climaxStartFor(item)) 0L else startMs
                loadToLocalEngine(item, playback, localStartMs, fadeInMs, paused = !playWhenReady)
            } catch (e: Throwable) {
                // 令牌尚未交给当前播放就中断时自行注销，避免解密会话泄漏
                if (playback.proxyToken != currentProxyToken) localDecryptProxy?.unregister(playback.proxyToken)
                throw e
            }
        }
    }

    // 中转地址只能沿用当前令牌重载，令牌已失效时返回 null 改为重新取链
    private fun knownLocalPlayback(knownUrl: String?, declaredLevel: String?): Playback? {
        knownUrl ?: return null
        if (localDecryptProxy?.isProxyUrl(knownUrl) != true) return Playback(knownUrl, null, declaredLevel)
        val token = currentProxyToken ?: return null
        return Playback(knownUrl, null, declaredLevel, proxyToken = token)
    }

    private suspend fun loadToLocalEngine(
        item: QueueItem,
        playback: Playback,
        startMs: Long,
        fadeInMs: Long,
        paused: Boolean
    ) {
        val mediaId = item.songId.toString()
        currentDeclaredLevel = playback.declaredLevel?.takeIf { it.isNotBlank() }
        currentAudioInfo = null
        // 流参数就绪前先发布接口声明档位
        publishQuality(mediaId, null)
        val gainDb = resolveGainDb(item.effectiveTrackId, item.songId, playback.url)
        loadedSongId = item.songId
        loadedTrackId = item.effectiveTrackId
        loadedUrl = playback.url
        val oldToken = currentProxyToken
        currentProxyToken = playback.proxyToken
        // 从中途起播录不出完整文件
        engine.load(
            playback.url,
            startMs,
            record = playback.record.takeIf { startMs == 0L },
            gainDb = gainDb,
            fadeInMs = fadeInMs,
            paused = paused
        )
        applyClimaxSegment(item, startMs, playback.allowClimax)
        if (oldToken != null && oldToken != currentProxyToken) {
            localDecryptProxy?.unregister(oldToken)
        }
        beginReporting(item)
        prefetchRoaming(item.songId)
        saveState()
    }

    private fun onDlnaSessionChanged(oldSession: DlnaCastSession?, newSession: DlnaCastSession?) {
        dlnaSessionJobs?.cancel()
        dlnaSessionJobs = null
        dlnaFirewallJob?.cancel()
        dlnaFirewallJob = null
        activeDlnaSession = newSession

        if (newSession != null) {
            decryptPromptCoordinator.clear()
            dlnaDisconnectedHandled = false
            dlnaFirewallHintShown = false
            abortCrossfadePlan()
            clearClimaxSegment()
            restoreQualityJob?.cancel()
            playJob?.cancel()
            finishReporting()

            val currentItem = playbackQueue.currentItem()
            val startPos = _currentPosition.value.coerceAtLeast(0L)
            val shouldPlay = _playWhenReady.value

            engine.stop()
            releaseCurrentProxyToken()
            loadedSongId = null
            loadedTrackId = null
            loadedUrl = null

            val jobs = SupervisorJob(scope.coroutineContext[Job])
            val sessionScope = CoroutineScope(scope.coroutineContext + jobs)
            dlnaSessionJobs = jobs

            sessionScope.launch {
                newSession.isPlaying.collect { playing ->
                    if (activeDlnaSession === newSession) {
                        _isPlaying.value = playing
                        if (playing) {
                            startClock()
                        } else {
                            pauseClock()
                        }
                    }
                }
            }
            sessionScope.launch {
                newSession.playWhenReady.collect { ready ->
                    if (activeDlnaSession === newSession) {
                        _playWhenReady.value = ready
                    }
                }
            }
            sessionScope.launch {
                newSession.positionMs.collect { pos ->
                    if (activeDlnaSession === newSession) {
                        _currentPosition.value = pos
                    }
                }
            }
            sessionScope.launch {
                newSession.durationMs.collect { dur ->
                    if (activeDlnaSession === newSession && dur > 0L) {
                        _duration.value = dur
                    }
                }
            }
            sessionScope.launch {
                newSession.events.collect { event ->
                    when (event) {
                        DlnaCastEvent.TrackEnded -> {
                            flushCurrentPodcastProgress(markFinished = true)
                            nextIndex(fromUser = false)?.let { playIndex(it, startPositionFor(it)) } ?: run { _isPlaying.value = false }
                        }
                        is DlnaCastEvent.Disconnected -> {
                            dlnaDisconnectedHandled = true
                            // 管理器稍后才把 session 置空，先摘掉，否则回本机的 playIndex 会把曲目再推给已断开的设备
                            if (activeDlnaSession === newSession) activeDlnaSession = null
                            dlnaFirewallJob?.cancel()
                            handleReturnToLocalFromDlna(event.lastPositionMs)
                        }
                    }
                }
            }

            if (currentItem != null) {
                playJob = scope.launch {
                    castItemToSession(newSession, currentItem, startPos, shouldPlay)
                }
            }
        } else if (oldSession != null) {
            if (!dlnaDisconnectedHandled) {
                handleReturnToLocalFromDlna(oldSession.positionMs.value.coerceAtLeast(0L))
            }
            dlnaDisconnectedHandled = false
        }
    }

    private fun handleReturnToLocalFromDlna(lastPositionMs: Long) {
        val safePos = lastPositionMs.coerceAtLeast(0L)
        playJob?.cancel()
        finishReporting()
        _playWhenReady.value = false
        _isPlaying.value = false
        pauseClock()
        _currentPosition.value = safePos
        loadedSongId = null
        loadedTrackId = null
        loadedUrl = null
        val index = playbackQueue.currentIndex.value
        if (playbackQueue.itemAt(index) != null) {
            playIndex(index, startMs = safePos, playWhenReady = false)
        }
    }

    private suspend fun castItemToSession(
        session: DlnaCastSession,
        item: QueueItem,
        startMs: Long,
        playWhenReady: Boolean,
        knownUrl: String? = null,
        knownDeclaredLevel: String? = null
    ) {
        val usableKnownUrl = knownUrl?.takeIf { localDecryptProxy?.isProxyUrl(it) != true }
        var currentPlayback = usableKnownUrl?.let { Playback(it, null, knownDeclaredLevel) }
            ?: resolvePlayback(item, forDlna = true).getOrElse { error ->
                AppLogger.w(TAG, "DLNA 取播放地址失败 songId=${item.songId}", error)
                val failMsg = if (item.external != null || item.effectivePlatform.usesPlatformRepository) {
                    error.message?.takeIf { it.isNotBlank() } ?: AppI18n.current.desktop.playbackTrackNoSource(item.title)
                } else if (item.cloudFileId != null) {
                    AppI18n.current.player.core.cannotGetSongUrlError
                } else {
                    AppI18n.current.desktop.playbackTrackCopyrightOrVip(item.title)
                }
                handleFailure(failMsg)
                return
            }

        var currentLevelAttempt = currentPlayback.declaredLevel
        var downgradedToLevel: String? = null
        val durationHint = _duration.value.takeIf { it > 0L }

        for (attempt in 0 until 3) {
            if (activeDlnaSession !== session) return
            val track = DlnaQualityFallback.buildCastTrack(item, currentPlayback.url, durationHint)
            when (val result = session.load(track, startPositionMs = startMs, playWhenReady = playWhenReady)) {
                DlnaLoadResult.Success -> {
                    if (activeDlnaSession !== session) return
                    if (downgradedToLevel != null) {
                        _messages.tryEmit(DlnaQualityFallback.downgradeMessage(downgradedToLevel))
                    }
                    currentDeclaredLevel = currentPlayback.declaredLevel?.takeIf { it.isNotBlank() }
                    currentAudioInfo = null
                    publishQuality(item.songId.toString(), null)
                    beginReporting(item)
                    prefetchRoaming(item.songId)
                    saveState()
                    if (playWhenReady) {
                        scheduleDlnaFirewallCheck(session, item.songId)
                    }
                    return
                }
                is DlnaLoadResult.UnsupportedFormat -> {
                    if (DlnaQualityFallback.isLocalOnlyTrack(item, platformEnablement.routesToRepository(item.effectivePlatform))) {
                        _messages.tryEmit(DlnaQualityLadder.SKIP_TOAST_MESSAGE)
                        skipToNextAfterDlnaFailure()
                        return
                    }
                    val nextLevel = DlnaQualityFallback.nextDowngradeLevel(currentLevelAttempt, result.mimeType)
                    if (nextLevel == null) {
                        _messages.tryEmit(DlnaQualityLadder.SKIP_TOAST_MESSAGE)
                        skipToNextAfterDlnaFailure()
                        return
                    }
                    val downgraded = resolvePlayback(item, maxQualityLevel = nextLevel, forDlna = true).getOrNull()
                    if (downgraded == null) {
                        _messages.tryEmit(DlnaQualityLadder.SKIP_TOAST_MESSAGE)
                        skipToNextAfterDlnaFailure()
                        return
                    }
                    currentPlayback = downgraded
                    currentLevelAttempt = nextLevel
                    downgradedToLevel = nextLevel
                }
                is DlnaLoadResult.Failed -> {
                    if (activeDlnaSession !== session) return
                    handleFailure(AppI18n.current.desktop.dlnaCastFailed(item.title, result.reason))
                    return
                }
            }
        }
        _messages.tryEmit(DlnaQualityLadder.SKIP_TOAST_MESSAGE)
        skipToNextAfterDlnaFailure()
    }

    private fun skipToNextAfterDlnaFailure() {
        consecutiveFailures++
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES || playbackQueue.size <= 1) {
            _messages.tryEmit(AppI18n.current.desktop.playbackStoppedConsecutiveFailures)
            consecutiveFailures = 0
            _playWhenReady.value = false
            _isPlaying.value = false
            clearQuality()
            return
        }
        nextIndex(fromUser = true)?.let { playIndex(it, climaxStartFor(playbackQueue.itemAt(it))) }
    }

    private fun scheduleDlnaFirewallCheck(session: DlnaCastSession, songId: Long) {
        dlnaFirewallJob?.cancel()
        if (dlnaFirewallHintShown) return
        dlnaFirewallJob = scope.launch {
            delay(8_000L)
            if (activeDlnaSession === session &&
                !dlnaFirewallHintShown &&
                _playWhenReady.value &&
                playbackQueue.currentItem()?.songId == songId &&
                session.currentTrackRequestCount == 0
            ) {
                dlnaFirewallHintShown = true
                _messages.tryEmit(AppI18n.current.desktop.dlnaFirewallBlockedToast)
            }
        }
    }

    // 启动恢复后后台静默查询一次接口声明档位，不载入引擎；已下载、缓存命中或非网易歌曲均不查询
    private fun launchRestoreDeclaredLevel(item: QueueItem, playContext: String?) {
        if (!isRestorableNeteaseTrack(item, playContext)) return
        restoreQualityJob?.cancel()
        restoreQualityJob = scope.launch {
            probeRestoredDeclaredLevel(
                item = item,
                playContext = playContext,
                findOffline = ::lookupOfflineNetease,
                fetchPlaybackInfo = { repository.getPlaybackInfo(it).first() },
                canApply = {
                    shouldApplyRestoredLevel(
                        restoredSongId = item.songId,
                        currentMediaId = _nowPlaying.value?.mediaId,
                        loadedSongId = loadedSongId,
                        isPlaybackLoading = playJob?.isActive == true
                    )
                },
                onLevelResolved = { level ->
                    currentDeclaredLevel = level
                    publishQuality(item.songId.toString(), currentAudioInfo)
                }
            )
        }
    }

    private suspend fun lookupOfflineNetease(item: QueueItem): OfflineNeteaseMatch =
        findOfflineNeteaseMatch(
            item = item,
            localAudioOf = localAudioOf,
            wifiQuality = { settingsPreferences.wifiQuality(item.effectivePlatform).first() },
            cachedFileOf = { songId, level -> audioCache?.completeFile(songId, level) }
        )

    // 外部平台搜索结果用负数 id 且自带直链，不属于网易云曲库，不参与打卡上报、相似漫游与缓存
    private fun isOnlineSong(songId: Long): Boolean = songId > 0L

    private fun prefetchRoaming(songId: Long) {
        if (isOnlineSong(songId)) {
            roaming.prefetchOnPlay(songId)
            personalFm.prefetchOnPlay(songId)
        } else if (playbackQueue.currentItem()?.effectivePlatform?.usesPlatformRepository == true) {
            personalFm.prefetchOnPlay(songId)
            platformRadio.prefetchOnPlay()
        }
    }

    private fun buildPlaybackTrackMeta(
        item: QueueItem,
        source: PlaySource? = playbackQueue.playSource.value,
        allowEncrypted: Boolean = true
    ): PlaybackTrackMeta {
        val ext = item.external
        val effectiveKugouMeta = item.kugouMeta ?: if (item.effectivePlatform == MusicPlatform.KUGOU) {
            val hash = ext?.hash?.trim()?.takeIf { it.isNotEmpty() } ?: item.effectiveTrackId.rawId
            KugouTrackMeta(
                hash = hash,
                albumId = ext?.albumId?.takeIf { it.isNotBlank() }
            )
        } else null
        return PlaybackTrackMeta(
            title = item.title,
            artists = item.artist,
            albumName = ext?.albumName.orEmpty(),
            durationMs = ext?.durationMs ?: 0L,
            kugouMeta = effectiveKugouMeta,
            playSource = source,
            allowEncrypted = allowEncrypted
        )
    }

    private fun showDecryptInstallPrompt(
        index: Int,
        item: QueueItem,
        startMs: Long
    ) {
        decryptPromptCoordinator.show(
            DesktopDecryptInstallPrompt(
                index = index,
                startPositionMs = startMs,
                mediaId = item.songId.toString()
            )
        ) {
            _playWhenReady.value = false
            _isPlaying.value = false
            pauseClock()
            engine.setPaused(true)
            releaseAllProxyTokens()
        }
    }

    // 队列项自带直链时直接使用；平台曲目优先官方路由并支持换源/试听回退；其余外部平台经换源解析；否则按网易云歌曲 id 解析
    private suspend fun resolvePlayback(
        item: QueueItem,
        maxQualityLevel: String? = null,
        forDlna: Boolean = false
    ): Result<Playback> {
        if (maxQualityLevel == null) {
            item.localUri?.takeIf { it.isNotBlank() }?.let { return Result.success(Playback(it, null)) }
        }
        if (platformPlaybackRouter != null && platformEnablement.routesToRepository(item.effectivePlatform)) {
            if (maxQualityLevel == null) {
                localAudioOf(item)?.let { return Result.success(Playback(it, null)) }
            }
            val rawQuality = maxQualityLevel ?: settingsPreferences.wifiQuality(item.effectivePlatform).first()
            val preferredQuality = UnifiedAudioQuality.fromNeteaseCode(rawQuality)
                ?: UnifiedAudioQuality.EXHIGH
            val meta = buildPlaybackTrackMeta(item, allowEncrypted = !forDlna)
            val officialResult = platformPlaybackRouter!!.resolvePlayback(item.effectiveTrackId, preferredQuality, meta)
            val officialInfo = officialResult.getOrNull()
            if (officialInfo != null && officialInfo.url.isNotBlank() && !officialInfo.isFreeTrial) {
                if (officialInfo.encrypted) {
                    val registered = if (!forDlna) registerEncryptedPlayback(officialInfo) else null
                    if (registered != null) {
                        if (loudnessEnabled) officialInfo.loudness?.let {
                            loudnessMeter.remember(item.effectiveTrackId, it, LoudnessSource.NETEASE)
                        }
                        return Result.success(
                            Playback(
                                url = registered.proxyUrl,
                                record = null,
                                declaredLevel = officialInfo.level,
                                proxyToken = registered.token
                            )
                        )
                    }
                    // 加密结果不能直接交给 mpv 或 DLNA，回退换源或报错
                } else {
                    if (loudnessEnabled) officialInfo.loudness?.let {
                        loudnessMeter.remember(item.effectiveTrackId, it, LoudnessSource.NETEASE)
                    }
                    return Result.success(Playback(officialInfo.url, null, declaredLevel = officialInfo.level))
                }
            }
            item.external?.let { ext -> externalResolver?.resolve(ext) }?.let { fallbackUrl ->
                return Result.success(Playback(fallbackUrl, null, allowClimax = false))
            }
            if (officialInfo != null && officialInfo.url.isNotBlank() && !officialInfo.encrypted) {
                _messages.tryEmit(AppI18n.current.player.core.fallbackFailedTrialOnlyToast)
                return Result.success(Playback(officialInfo.url, null, declaredLevel = officialInfo.level, allowClimax = false))
            }
            val cause = officialResult.exceptionOrNull()
                ?: IllegalStateException(
                    if (officialInfo?.encrypted == true) {
                        AppI18n.current.desktop.encryptedAudioProxyUnavailable
                    } else {
                        item.external?.let { externalResolver?.explainFailure(it) } ?: AppI18n.current.player.core.noPlayableSourceForPlatform
                    }
                )
            return Result.failure(cause)
        }
        val external = item.external ?: return resolveNeteasePlayback(item, maxQualityLevel)
        val resolver = externalResolver ?: return Result.failure(
            IllegalStateException(AppI18n.current.desktop.playbackNoPluginForPlatform)
        )
        val url = resolver.resolve(external) ?: return Result.failure(
            IllegalStateException(resolver.explainFailure(external))
        )
        return Result.success(Playback(url, null))
    }

    private fun registerEncryptedPlayback(info: SongPlaybackInfo) =
        localDecryptProxy?.register(
            url = info.url,
            ekey = info.ekey.orEmpty(),
            audioLength = info.audioLength ?: 0L
        )

    @Volatile
    private var currentProxyToken: String? = null

    @Volatile
    private var spareProxyToken: String? = null

    private fun releaseCurrentProxyToken() {
        val token = currentProxyToken
        currentProxyToken = null
        localDecryptProxy?.unregister(token)
    }

    private fun releaseSpareProxyToken() {
        val token = spareProxyToken
        spareProxyToken = null
        localDecryptProxy?.unregister(token)
    }

    private fun releaseAllProxyTokens() {
        releaseSpareProxyToken()
        releaseCurrentProxyToken()
    }

    // 已下载 > 缓存命中 > 联网（同时录制缓存）；联网失败退回任意音质缓存；降级重试时跳过本地缓存、不录制
    private suspend fun resolveNeteasePlayback(item: QueueItem, maxQualityLevel: String? = null): Result<Playback> {
        val songId = item.songId
        val offline = if (maxQualityLevel == null) {
            lookupOfflineNetease(item).also { match ->
                match.path?.let { return Result.success(Playback(it, null)) }
            }
        } else {
            OfflineNeteaseMatch(null, maxQualityLevel)
        }
        val level = offline.preferredLevel ?: settingsPreferences.wifiQuality(MusicPlatform.NETEASE).first()
        return repository.getPlaybackInfo(item, maxQualityLevel).first().fold(
            onSuccess = { info ->
                // 网易返回的有效响度优先于自测，覆盖已缓存的值
                if (loudnessEnabled) info.loudness?.let { loudnessMeter.remember(songId, it, LoudnessSource.NETEASE) }
                val record = if (maxQualityLevel == null) {
                    audioCache?.let { RecordRequest(songId, it.tempFile(songId, level).absolutePath) }
                } else {
                    null
                }
                val declaredLevel = info.level?.takeIf { it.isNotBlank() } ?: maxQualityLevel
                Result.success(Playback(info.url, record, declaredLevel = declaredLevel))
            },
            onFailure = { error ->
                if (maxQualityLevel == null) {
                    audioCache?.anyCompleteFile(songId)?.let { Result.success(Playback(it.absolutePath, null)) }
                        ?: Result.failure(error)
                } else {
                    Result.failure(error)
                }
            }
        )
    }

    // 来自 mpv 事件线程；改名要等 mpv 释放文件，放 IO 线程重试
    private fun commitRecording(songId: Long, path: String) {
        val cache = audioCache ?: return
        scope.launch(Dispatchers.IO) {
            if (cache.commit(File(path))) {
                AppLogger.i(TAG, "已缓存 songId=$songId")
                cacheManager?.enforce(CacheLimits.normalize(settingsPreferences.audioCacheMaxSize.first()))
            }
        }
    }

    private fun maybePrepareCrossfade(songId: Long) {
        if (activeDlnaSession != null) return
        if (!crossfadeEnabled || exclusiveEnabled || !_playWhenReady.value || crossfadePlan != null) return
        if (crossfadePrepareJob?.isActive == true || engine.isFading || crossfadeAttemptedSongId == songId) return
        val climax = climaxTracker.segmentFor(loadedTrackId?.canonical)
        val duration = climax?.endMs ?: _duration.value
        val remaining = duration - _currentPosition.value
        val fadeMs = CrossfadePolicy.autoFadeMs(crossfadeSettingMs, climax?.lengthMs ?: duration)
        if (fadeMs <= 0L || remaining <= 0L || remaining > CrossfadePolicy.prefetchWindowMs(true)) return

        val nextIdx = nextIndex(fromUser = false) ?: return
        val next = playbackQueue.itemAt(nextIdx) ?: return
        // 单曲循环或队列只有一首时没有可交叉的下一首
        if (nextIdx == playbackQueue.currentIndex.value || next.songId == songId) return

        crossfadeAttemptedSongId = songId
        val currentUrl = loadedUrl
        crossfadePrepareJob = scope.launch {
            val playback = resolvePlayback(next).getOrNull() ?: return@launch
            var tokenHandedOver = false
            try {
                // 智能过渡分析当前歌尾部与下一首开头，按有效结尾触发、从有效开头起播；音量平衡同时测下一首增益
                val smart = climax == null && smartCrossfadeEnabled
                val nextClimaxStart = if (playback.allowClimax) climaxStartFor(next) else 0L
                val (endMs, startMs, nextGainDb) = coroutineScope {
                    val endDeferred = async { if (smart) currentUrl?.let { edgeAnalyzer.effectiveEndMs(songId, it, duration) } else null }
                    val startDeferred = async { if (smart) edgeAnalyzer.effectiveStartMs(next.songId, playback.url) else null }
                    val gainDeferred = async { resolveGainDb(next.effectiveTrackId, next.songId, playback.url, waitFully = true) }
                    Triple(endDeferred.await(), maxOf(nextClimaxStart, startDeferred.await() ?: 0L), gainDeferred.await())
                }
                if (loadedSongId != songId) return@launch
                val effectiveEndMs = endMs?.coerceAtMost(duration) ?: duration
                val plannedFadeMs = CrossfadePolicy.autoFadeMs(crossfadeSettingMs, climax?.lengthMs ?: effectiveEndMs)
                if (plannedFadeMs <= 0L) return@launch
                if (!engine.prepareSpare(playback.url, playback.record.takeIf { startMs == 0L }, startMs, nextGainDb)) return@launch
                val oldSpare = spareProxyToken
                spareProxyToken = playback.proxyToken
                tokenHandedOver = true
                if (oldSpare != null && oldSpare != spareProxyToken) {
                    localDecryptProxy?.unregister(oldSpare)
                }
                val ready = withTimeoutOrNull(CROSSFADE_PREPARE_TIMEOUT_MS) {
                    while (!engine.spareReady) delay(CROSSFADE_PREPARE_POLL_MS)
                    true
                }
                // 预载期间已切歌或被取消时，备用引擎里的内容作废
                if (ready != true || loadedSongId != songId) {
                    engine.discardSpare()
                    releaseSpareProxyToken()
                    return@launch
                }
                if (smart) AppLogger.i(TAG, "智能过渡 songId=$songId end=$effectiveEndMs/$duration nextStart=$startMs")
                crossfadePlan = CrossfadePlan(
                    index = nextIdx,
                    songId = next.songId,
                    fadeMs = plannedFadeMs,
                    url = playback.url,
                    declaredLevel = playback.declaredLevel,
                    proxyToken = playback.proxyToken,
                    startMs = startMs,
                    allowClimax = playback.allowClimax
                )
                crossfadeTriggerMs = CrossfadePolicy.triggerPositionMs(effectiveEndMs, plannedFadeMs)
            } finally {
                if (!tokenHandedOver) localDecryptProxy?.unregister(playback.proxyToken)
            }
        }
    }

    // 到点时下一首仍是计划中的才交接，否则走常规切歌
    private fun startCrossfade() {
        val plan = crossfadePlan ?: return
        crossfadePlan = null
        val stillNext = nextIndex(fromUser = false) == plan.index &&
            playbackQueue.itemAt(plan.index)?.songId == plan.songId
        if (!_playWhenReady.value || loadedSongId == null || !stillNext) {
            engine.discardSpare()
            return
        }
        val (position, duration) = engine.promote(plan.fadeMs) ?: run {
            engine.discardSpare()
            releaseSpareProxyToken()
            return
        }
        val oldActiveToken = currentProxyToken
        currentProxyToken = plan.proxyToken
        spareProxyToken = null
        if (oldActiveToken != null && oldActiveToken != currentProxyToken) {
            localDecryptProxy?.unregister(oldActiveToken)
        }
        val item = playbackQueue.itemAt(plan.index) ?: return
        finishReporting()
        playbackQueue.setCurrentIndex(plan.index)
        loadedSongId = item.songId
        loadedTrackId = item.effectiveTrackId
        loadedUrl = plan.url
        consecutiveFailures = 0
        _currentPosition.value = position
        _duration.value = duration
        applyClimaxSegment(item, plan.startMs, plan.allowClimax)
        val mediaId = item.songId.toString()
        _nowPlaying.value = NowPlaying(
            mediaId = mediaId,
            title = item.title,
            artist = item.artist,
            artworkUri = item.coverUrl.takeIf { it.isNotBlank() }
        )
        currentDeclaredLevel = plan.declaredLevel?.takeIf { it.isNotBlank() }
        currentAudioInfo = engine.activeAudioInfo()
        publishQuality(mediaId, currentAudioInfo)
        saveQueueState()
        beginReporting(item)
        startClock()
        prefetchRoaming(item.songId)
        saveState()
    }

    private fun abortCrossfadePlan() {
        crossfadeTriggerMs = Long.MAX_VALUE
        crossfadePrepareJob?.cancel()
        crossfadePrepareJob = null
        if (crossfadePlan != null) engine.discardSpare()
        releaseSpareProxyToken()
        crossfadePlan = null
    }

    private fun clearQuality() {
        currentDeclaredLevel = null
        currentAudioInfo = null
        _playbackQuality.value = null
        _playbackLevel.value = null
    }

    private fun publishQuality(mediaId: String, audioInfo: MpvAudioInfo?) {
        val level = currentDeclaredLevel
        _playbackLevel.value = level?.let { l -> mediaId.toLongOrNull()?.let { PlaybackLevel(it, l) } }
        _playbackQuality.value = mergePlaybackQuality(mediaId, level, audioInfo)
    }

    private fun handleFailure(message: String) {
        consecutiveFailures++
        _messages.tryEmit(message)
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES || playbackQueue.size <= 1) {
            _messages.tryEmit(AppI18n.current.desktop.playbackStoppedConsecutiveFailures)
            consecutiveFailures = 0
            _playWhenReady.value = false
            _isPlaying.value = false
            loadedSongId = null
            loadedTrackId = null
            clearQuality()
            engine.stop()
            releaseCurrentProxyToken()
            return
        }
        nextIndex(fromUser = true)?.let { playIndex(it, climaxStartFor(playbackQueue.itemAt(it))) }
    }

    // 单曲循环仅在自然播完时重播本曲，手动切歌照常前进；随机顺序已由队列打乱
    private fun nextIndex(fromUser: Boolean): Int? {
        if (playbackQueue.isEmpty) return null
        return if (playbackQueue.playMode.value == PlayMode.SINGLE_LOOP && !fromUser) {
            playbackQueue.currentIndex.value.coerceAtLeast(0)
        } else {
            playbackQueue.nextIndex()
        }
    }

    private fun saveQueueState() {
        stateStore.saveQueue(playbackQueue)
    }

    private fun saveState() {
        stateStore.savePlaybackState { currentPlaybackState() ?: PlaybackState() }
    }

    private fun currentPlaybackState(): PlaybackState? {
        val track = _nowPlaying.value ?: return null
        val songId = track.songId ?: return null
        return PlaybackState(
            songId = songId,
            title = track.title,
            artist = track.artist,
            coverUrl = track.artworkUri.orEmpty(),
            lastPositionMs = _currentPosition.value,
            durationMs = _duration.value
        )
    }

    private fun beginReporting(item: QueueItem) {
        if (item.effectivePlatform.usesPlatformRepository) {
            reportingItem = item
            reportingSongId = item.songId
            val source = playbackQueue.playSource.value
            reportingSource = source
            playedMs = 0L
            playingSince = null
            scope.launch {
                platformPlaybackRouter?.reportPlayStart(item.effectiveTrackId, buildPlaybackTrackMeta(item, source))
                    ?.onFailure { AppLogger.w(TAG, "平台打卡上报 startplay 失败 trackId=${item.effectiveTrackId}", it) }
            }
            return
        }
        val songId = item.songId
        if (!isOnlineSong(songId)) return
        reportingItem = item
        reportingSongId = songId
        val source = playbackQueue.playSource.value
        reportingSource = source
        playedMs = 0L
        playingSince = null
        scope.launch {
            repository.reportStartPlay(songId, source).collect { result ->
                result.onFailure { AppLogger.w(TAG, "打卡上报 startplay 失败 songId=$songId", it) }
            }
        }
    }

    private fun startClock() {
        if (reportingSongId != null && playingSince == null) playingSince = System.currentTimeMillis()
    }

    private fun pauseClock() {
        val since = playingSince ?: return
        playedMs += System.currentTimeMillis() - since
        playingSince = null
    }

    private fun finishReporting() {
        val item = reportingItem
        val songId = reportingSongId ?: return
        pauseClock()
        val played = playedMs
        reportingItem = null
        reportingSongId = null
        playedMs = 0L
        if (played < MIN_REPORT_PLAYED_MS) return
        val playedSeconds = played / 1000
        val source = reportingSource
        if (item?.effectivePlatform?.usesPlatformRepository == true) {
            scope.launch {
                platformPlaybackRouter?.reportPlayEnd(item.effectiveTrackId, playedSeconds, buildPlaybackTrackMeta(item, source))
                    ?.onFailure { AppLogger.w(TAG, "平台播放历史上传失败 trackId=${item.effectiveTrackId}", it) }
            }
            return
        }
        scope.launch {
            repository.reportPlayEnd(songId, playedSeconds, source).collect { result ->
                result.onFailure { AppLogger.w(TAG, "打卡上报 play 失败 songId=$songId", it) }
            }
        }
    }

    private fun currentPlayedSeconds(): Long {
        val ongoingMs = playingSince?.let { System.currentTimeMillis() - it } ?: 0L
        return (playedMs + ongoingMs).coerceAtLeast(0L) / 1000L
    }
}

internal fun shouldPromptDecryptComponentDownload(
    platform: MusicPlatform,
    isDecryptorAvailable: Boolean,
    isDlnaCasting: Boolean,
    isPromptSuppressed: Boolean
): Boolean =
    platform == MusicPlatform.QQ &&
        !isDecryptorAvailable &&
        !isDlnaCasting &&
        !isPromptSuppressed

// 管理桌面端解密组件自动下载弹窗状态流转，便于在不加载 libmpv 时独立验证
internal class DesktopDecryptInstallPromptCoordinator {
    private val _prompt = MutableStateFlow<DesktopDecryptInstallPrompt?>(null)
    val prompt: StateFlow<DesktopDecryptInstallPrompt?> = _prompt.asStateFlow()

    fun show(
        prompt: DesktopDecryptInstallPrompt,
        pauseAndReleaseTokens: () -> Unit
    ) {
        pauseAndReleaseTokens()
        _prompt.value = prompt
    }

    fun clear() {
        _prompt.value = null
    }

    fun replay(
        currentIndex: Int,
        queueSize: Int,
        onReplay: (targetIndex: Int, startPositionMs: Long) -> Unit
    ) {
        val prompt = _prompt.value ?: return
        _prompt.value = null
        val targetIndex = prompt.index.takeIf { it in 0 until queueSize } ?: currentIndex
        if (targetIndex in 0 until queueSize) {
            onReplay(targetIndex, prompt.startPositionMs)
        }
    }

    fun dismiss(
        currentIndex: Int,
        queueSize: Int,
        onContinue: (targetIndex: Int, startPositionMs: Long) -> Unit
    ) {
        val prompt = _prompt.value ?: return
        _prompt.value = null
        val targetIndex = prompt.index.takeIf { it in 0 until queueSize } ?: currentIndex
        if (targetIndex in 0 until queueSize) {
            onContinue(targetIndex, prompt.startPositionMs)
        }
    }
}

// 与 resolveNeteasePlayback 顺序一致的本地/缓存查找结果
internal data class OfflineNeteaseMatch(
    val path: String?,
    val preferredLevel: String?
)

// 判断启动恢复出的队列项是否满足仅取档位探测条件：网易歌曲、非播客、非本地/外部直链
internal fun isRestorableNeteaseTrack(item: QueueItem?, playContext: String?): Boolean =
    item != null &&
        item.songId > 0L &&
        item.radioId == 0L &&
        playContext != CONTEXT_PODCAST &&
        item.localUri.isNullOrBlank() &&
        item.external == null

// 判断恢复探测结果返回后是否仍可发布：未切歌、未载入引擎且未开始切歌起播
internal fun shouldApplyRestoredLevel(
    restoredSongId: Long,
    currentMediaId: String?,
    loadedSongId: Long?,
    isPlaybackLoading: Boolean
): Boolean =
    currentMediaId == restoredSongId.toString() &&
        loadedSongId == null &&
        !isPlaybackLoading

// 先查已下载，再查当前目标音质缓存；与 resolveNeteasePlayback 顺序一致
internal suspend fun findOfflineNeteaseMatch(
    item: QueueItem,
    localAudioOf: suspend (QueueItem) -> String?,
    wifiQuality: suspend () -> String,
    cachedFileOf: (songId: Long, level: String) -> File?
): OfflineNeteaseMatch {
    localAudioOf(item)?.let { return OfflineNeteaseMatch(path = it, preferredLevel = null) }
    val level = wifiQuality()
    val cached = cachedFileOf(item.songId, level)?.absolutePath
    return OfflineNeteaseMatch(path = cached, preferredLevel = level)
}

// 启动恢复后的后台档位探测：本地/缓存命中或条件不满足不请求，失败静默，切歌/开播即丢弃
internal suspend fun probeRestoredDeclaredLevel(
    item: QueueItem,
    playContext: String?,
    findOffline: suspend (QueueItem) -> OfflineNeteaseMatch,
    fetchPlaybackInfo: suspend (QueueItem) -> Result<SongPlaybackInfo>,
    canApply: () -> Boolean,
    onLevelResolved: (String) -> Unit
) {
    if (!isRestorableNeteaseTrack(item, playContext)) return
    if (findOffline(item).path != null) return
    if (!canApply()) return
    val info = try {
        fetchPlaybackInfo(item).getOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    } ?: return
    val level = info.level?.trim()?.takeIf { it.isNotEmpty() } ?: return
    if (!canApply()) return
    onLevelResolved(level)
}

