package com.lin0721.linmusic.core.songlike

import com.lin0721.linmusic.core.auth.AccountEvents
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouLikeService
import com.lin0721.linmusic.core.librarystore.PlaylistContentStore
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.network.apiFlow
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.platform.toLegacyExternalTrackOrNull
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.playlistexternal.ExternalSongLikes
import com.lin0721.linmusic.core.qq.QqLikeService
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.absoluteValue

// 歌曲红心仓储：喜欢与对勾严格按当前主平台隔离，各平台数据互不干扰
class SongLikeRepositoryImpl(
    private val apiService: SongLikeApi,
    private val externalLikes: ExternalSongLikes? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val kugouLikeService: KugouLikeService? = null,
    private val userPreferences: UserPreferences? = null,
    private val resolveUnifiedTrack: (suspend (TrackId?, Long?) -> UnifiedTrack?)? = null,
    private val isKugouEnabled: suspend () -> Boolean = { true },
    private val playlistContentStoreProvider: (() -> PlaylistContentStore?)? = null,
    private val qqLikeService: QqLikeService? = null,
    private val isQqEnabled: suspend () -> Boolean = { true },
    private val onKugouTrackLikeChanged: (suspend (track: UnifiedTrack, liked: Boolean) -> Unit)? = null
) : SongLikeRepository {

    private val stateLock = Any()
    private var activePlatform: MusicPlatform = MusicPlatform.NETEASE

    private var neteaseLikedIds: Set<Long> = emptySet()
    private var manualNegativeIds: Set<Long> = emptySet()
    private var neteaseExternalTracks: List<ExternalTrack> = emptyList()
    private val neteaseExternalPendingAdds = HashMap<Long, TrackId?>()
    private val neteaseExternalPendingRemoves = HashSet<Long>()
    private val neteaseExternalPendingRemoveTracks = HashSet<TrackId>()

    private val kugouLikedPlaylistId = MutableStateFlow<PlaylistId?>(null)
    private var kugouLikedTracks: Set<TrackId> = emptySet()
    private val kugouLegacyIdsByTrack = ConcurrentHashMap<TrackId, MutableSet<Long>>()
    private var kugouExternalTracks: List<UnifiedTrack> = emptyList()
    private val kugouExternalPendingAdds = HashMap<TrackId, Long?>()
    private val kugouExternalPendingRemoves = HashSet<TrackId>()

    private val qqLikedPlaylistId = MutableStateFlow<PlaylistId?>(null)
    private var qqLikedTracks: Set<TrackId> = emptySet()
    // 本地红心操作的最终状态与序号，防止操作前拉取的旧快照将其覆盖
    private val qqLocalEdits = HashMap<TrackId, Pair<Long, Boolean>>()
    private var qqEditSeq = 0L
    // 未返回的请求按发起顺序排列，失败时只撤销自己那一次
    private val qqPendingLikes = HashMap<TrackId, MutableList<QqLikeOp>>()
    private val qqPendingExternalLikes = HashMap<TrackId, MutableList<QqExternalLikeOp>>()
    private val qqLegacyIdsByTrack = ConcurrentHashMap<TrackId, MutableSet<Long>>()
    private var qqExternalTracks: List<UnifiedTrack> = emptyList()
    private val qqExternalPendingAdds = HashMap<TrackId, Long?>()
    private val qqExternalPendingRemoves = HashSet<TrackId>()

    private val _likedSongIds = MutableStateFlow<Set<Long>>(emptySet())
    override val likedSongIds: StateFlow<Set<Long>> = _likedSongIds.asStateFlow()

    private val _likedTrackIds = MutableStateFlow<Set<TrackId>>(emptySet())
    override val likedTrackIds: StateFlow<Set<TrackId>> = _likedTrackIds.asStateFlow()

    init {
        if (externalLikes != null) {
            scope.launch {
                externalLikes.likedTracks.collect { tracks ->
                    synchronized(stateLock) {
                        neteaseExternalTracks = tracks
                        rebuildStatesLocked()
                    }
                }
            }
            scope.launch {
                @OptIn(ExperimentalCoroutinesApi::class)
                kugouLikedPlaylistId.flatMapLatest { pid ->
                    if (pid == null) flowOf(emptyList()) else externalLikes.unifiedLikedTracks(pid)
                }.collect { tracks ->
                    synchronized(stateLock) {
                        kugouExternalTracks = tracks
                        rebuildStatesLocked()
                    }
                }
            }
            scope.launch {
                @OptIn(ExperimentalCoroutinesApi::class)
                qqLikedPlaylistId.flatMapLatest { pid ->
                    if (pid == null) flowOf(emptyList()) else externalLikes.unifiedLikedTracks(pid)
                }.collect { tracks ->
                    synchronized(stateLock) {
                        qqExternalTracks = tracks
                        rebuildStatesLocked()
                    }
                }
            }
        }
        if (userPreferences != null) {
            scope.launch {
                userPreferences.currentPlatform.collect { platform ->
                    val (shouldSyncKugou, shouldSyncQq) = synchronized(stateLock) {
                        activePlatform = platform
                        rebuildStatesLocked()
                        val syncKugou = platform == MusicPlatform.KUGOU &&
                            kugouLikeService != null &&
                            kugouLikedPlaylistId.value == null
                        val syncQq = platform == MusicPlatform.QQ &&
                            qqLikeService != null &&
                            qqLikedPlaylistId.value == null
                        syncKugou to syncQq
                    }
                    if (shouldSyncKugou && isKugouEnabled() && isKugouLoggedIn()) {
                        syncKugouLikedTracks().first()
                    }
                    if (shouldSyncQq && isQqEnabled() && isQqLoggedIn()) {
                        syncQqLikedTracks().first()
                    }
                }
            }
            if (kugouLikeService != null) {
                scope.launch {
                    val platform = userPreferences.currentPlatform.first()
                    if (platform != MusicPlatform.LOCAL &&
                        platform != MusicPlatform.KUGOU &&
                        isKugouEnabled() &&
                        isKugouLoggedIn()
                    ) {
                        syncKugouLikedTracks().first()
                    }
                }
            }
            if (qqLikeService != null) {
                scope.launch {
                    val platform = userPreferences.currentPlatform.first()
                    if (platform != MusicPlatform.LOCAL &&
                        platform != MusicPlatform.QQ &&
                        isQqEnabled() &&
                        isQqLoggedIn()
                    ) {
                        syncQqLikedTracks().first()
                    }
                }
            }
            scope.launch {
                AccountEvents.platformSwitched.collect { event ->
                    when (event.platform) {
                        MusicPlatform.KUGOU -> {
                            kugouLikeService?.clearCache()
                            kugouLikedPlaylistId.value = null
                            // 切号或退出时先清空旧号酷狗红心与本机跨平台红心，避免新号同步失败残留旧号状态
                            synchronized(stateLock) {
                                kugouLikedTracks = emptySet()
                                kugouLegacyIdsByTrack.clear()
                                kugouExternalTracks = emptyList()
                                kugouExternalPendingAdds.clear()
                                kugouExternalPendingRemoves.clear()
                                rebuildStatesLocked()
                            }
                            if (event.currentAccountId != null && kugouLikeService != null && isKugouEnabled()) {
                                syncKugouLikedTracks().first()
                            }
                        }

                        MusicPlatform.QQ -> {
                            qqLikeService?.clearCache()
                            qqLikedPlaylistId.value = null
                            // 切号或退出时先清空旧号 QQ 红心与本机跨平台红心
                            synchronized(stateLock) {
                                qqLikedTracks = emptySet()
                                qqLegacyIdsByTrack.clear()
                                qqLocalEdits.clear()
                                qqPendingLikes.clear()
                                qqPendingExternalLikes.clear()
                                qqExternalTracks = emptyList()
                                qqExternalPendingAdds.clear()
                                qqExternalPendingRemoves.clear()
                                rebuildStatesLocked()
                            }
                            if (event.currentAccountId != null && qqLikeService != null && isQqEnabled()) {
                                syncQqLikedTracks().first()
                            }
                        }

                        MusicPlatform.NETEASE -> {
                            synchronized(stateLock) {
                                neteaseLikedIds = emptySet()
                                manualNegativeIds = emptySet()
                                neteaseExternalPendingAdds.clear()
                                neteaseExternalPendingRemoves.clear()
                                neteaseExternalPendingRemoveTracks.clear()
                                rebuildStatesLocked()
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }
    }

    override fun getLikedSongIds(uid: Long): Flow<Result<List<Long>>> = apiFlow(
        request = { apiService.getLikedSongIds(LikeSongListRequest(uid = uid)) },
        isSuccess = { it.isSuccess },
        code = { it.code },
        transform = { it.ids }
    ).onEach { result ->
        result.onSuccess { ids ->
            synchronized(stateLock) {
                neteaseLikedIds = ids.filterTo(HashSet()) { it > 0L }
                rebuildStatesLocked()
            }
        }
    }

    override fun likeSong(songId: Long, like: Boolean): Flow<Result<Unit>> = flow {
        if (songId > 0L) {
            likeTrack(
                trackId = TrackId.netease(songId),
                like = like,
                legacyExternalId = songId
            ).collect { emit(it) }
            return@flow
        }
        if (songId == 0L) {
            emit(Result.failure(IllegalArgumentException("无效歌曲 ID: $songId")))
            return@flow
        }

        val resolvedTrack = findTrackByLegacyId(songId)
        if (resolvedTrack != null) {
            likeTrack(
                trackId = resolvedTrack.id,
                like = like,
                title = resolvedTrack.name,
                kugouMeta = resolvedTrack.kugouMeta,
                legacyExternalId = songId,
                track = resolvedTrack
            ).collect { emit(it) }
            return@flow
        }

        when (resolvePrimaryPlatform()) {
            MusicPlatform.NETEASE -> {
                if (userPreferences != null && userPreferences.userProfile.first() == null) {
                    emit(Result.failure(IllegalStateException("请先登录账号")))
                    return@flow
                }
                emit(
                    performNeteaseExternalLike(
                        trackId = null,
                        like = like,
                        title = "",
                        kugouMeta = null,
                        legacyExternalId = songId,
                        track = null
                    )
                )
            }

            MusicPlatform.KUGOU -> {
                val kugouEnabled = isKugouEnabled()
                if (!kugouEnabled) {
                    emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
                    return@flow
                }
                if (kugouLikeService == null || !isKugouLoggedIn()) {
                    emit(Result.failure(IllegalStateException("请先登录酷狗账号")))
                    return@flow
                }
                emit(Result.failure(IllegalStateException("找不到该歌曲信息，无法收藏")))
            }

            MusicPlatform.QQ -> {
                if (!isQqEnabled()) {
                    emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
                    return@flow
                }
                if (qqLikeService == null || !isQqLoggedIn()) {
                    emit(Result.failure(AppError.Unauthorized))
                    return@flow
                }
                emit(Result.failure(IllegalStateException("找不到该歌曲信息，无法收藏")))
            }

            else -> emit(Result.failure(IllegalStateException("请先登录账号")))
        }
    }

    override fun syncLikedSongIds(ids: Set<Long>) {
        synchronized(stateLock) {
            // 仅在网易主平台下生效，防止在酷狗主平台时把酷狗显示的红心误回写进网易侧
            if (activePlatform != MusicPlatform.NETEASE) return
            val managedExternalIds = HashSet<Long>()
            managedExternalIds.addAll(kugouDerivedSongIdsLocked())
            neteaseExternalTracks.forEach { ext ->
                managedExternalIds.add(ext.queueSongId)
                addTrackSongIds(managedExternalIds, ext.toUnified().id)
            }
            neteaseExternalPendingAdds.forEach { (legacyId, tid) ->
                managedExternalIds.add(legacyId)
                tid?.let { addTrackSongIds(managedExternalIds, it) }
            }
            neteaseLikedIds = ids.filterTo(HashSet()) { it > 0L }
            manualNegativeIds = ids.filterTo(HashSet()) { it < 0L && it !in managedExternalIds }
            rebuildStatesLocked()
        }
    }

    override fun syncKugouLikedTracks(): Flow<Result<Set<TrackId>>> = flow {
        val service = kugouLikeService
        if (service == null) {
            emit(Result.success(emptySet()))
            return@flow
        }
        if (!isKugouEnabled() || !isKugouLoggedIn()) {
            kugouLikedPlaylistId.value = null
            synchronized(stateLock) {
                kugouLikedTracks = emptySet()
                kugouLegacyIdsByTrack.clear()
                kugouExternalTracks = emptyList()
                kugouExternalPendingAdds.clear()
                kugouExternalPendingRemoves.clear()
                rebuildStatesLocked()
            }
            emit(Result.success(emptySet()))
            return@flow
        }
        val result = service.fetchLikedTrackMap().map { map ->
            map.keys.mapTo(LinkedHashSet()) { TrackId.kugou(it) }
        }
        result.onSuccess { synced ->
            service.likeListId().getOrNull()?.let { listId ->
                kugouLikedPlaylistId.value = PlaylistId.kugou(listId.toString())
            }
            synchronized(stateLock) {
                kugouLikedTracks = synced
                rebuildStatesLocked()
            }
        }
        emit(result)
    }

    override fun syncQqLikedTracks(): Flow<Result<Set<TrackId>>> = flow {
        val service = qqLikeService
        if (service == null) {
            emit(Result.success(emptySet()))
            return@flow
        }
        if (!isQqEnabled() || !isQqLoggedIn()) {
            qqLikedPlaylistId.value = null
            synchronized(stateLock) {
                qqLikedTracks = emptySet()
                qqLegacyIdsByTrack.clear()
                qqLocalEdits.clear()
                qqPendingLikes.clear()
                qqPendingExternalLikes.clear()
                qqExternalTracks = emptyList()
                qqExternalPendingAdds.clear()
                qqExternalPendingRemoves.clear()
                rebuildStatesLocked()
            }
            emit(Result.success(emptySet()))
            return@flow
        }
        val startSeq = synchronized(stateLock) { qqEditSeq }
        val result = service.fetchLikedTracks().map { map ->
            map.keys.mapTo(LinkedHashSet()) { TrackId.qq(it) }
        }
        result.onSuccess { synced ->
            service.likedPlaylistTid().getOrNull()?.let { tid ->
                qqLikedPlaylistId.value = PlaylistId.of(MusicPlatform.QQ, tid.toString())
            }
            synchronized(stateLock) {
                val merged = LinkedHashSet(synced)
                qqLocalEdits.forEach { (id, edit) ->
                    val (seq, liked) = edit
                    if (seq > startSeq) {
                        if (liked) merged += id else merged -= id
                    }
                }
                qqLikedTracks = merged
                rebuildStatesLocked()
            }
        }
        emit(result)
    }

    override fun likeTrack(
        trackId: TrackId,
        like: Boolean,
        title: String,
        kugouMeta: KugouTrackMeta?,
        legacyExternalId: Long?,
        track: UnifiedTrack?
    ): Flow<Result<Unit>> = flow {
        when (resolvePrimaryPlatform()) {
            MusicPlatform.NETEASE -> {
                if (userPreferences != null && userPreferences.userProfile.first() == null) {
                    emit(Result.failure(IllegalStateException("请先登录账号")))
                    return@flow
                }
                if (trackId.platform == MusicPlatform.NETEASE) {
                    val neteaseId = trackId.neteaseIdOrNull()
                    if (neteaseId == null) {
                        emit(Result.failure(IllegalArgumentException("无效网易云曲目 ID: ${trackId.canonical}")))
                        return@flow
                    }
                    emit(performNeteaseLike(neteaseId, like, track))
                } else {
                    emit(performNeteaseExternalLike(trackId, like, title, kugouMeta, legacyExternalId, track))
                }
            }

            MusicPlatform.KUGOU -> {
                val kugouEnabled = isKugouEnabled()
                if (!kugouEnabled) {
                    emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
                    return@flow
                }
                if (kugouLikeService == null || !isKugouLoggedIn()) {
                    emit(Result.failure(IllegalStateException("请先登录酷狗账号")))
                    return@flow
                }
                if (trackId.platform == MusicPlatform.KUGOU) {
                    emit(performKugouLike(trackId, like, title, kugouMeta, legacyExternalId))
                } else {
                    emit(performKugouExternalLike(trackId, like, title, legacyExternalId, track))
                }
            }

            MusicPlatform.QQ -> {
                if (!isQqEnabled()) {
                    emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
                    return@flow
                }
                if (qqLikeService == null || !isQqLoggedIn()) {
                    emit(Result.failure(AppError.Unauthorized))
                    return@flow
                }
                if (trackId.platform == MusicPlatform.QQ) {
                    emit(performQqLike(trackId, like, legacyExternalId, track))
                } else {
                    emit(performQqExternalLike(trackId, like, title, legacyExternalId, track))
                }
            }

            else -> emit(Result.failure(IllegalStateException("请先登录账号")))
        }
    }

    private suspend fun resolvePrimaryPlatform(): MusicPlatform {
        val current = userPreferences?.currentPlatform?.first() ?: return activePlatform
        synchronized(stateLock) {
            if (activePlatform != current) {
                activePlatform = current
                rebuildStatesLocked()
            }
        }
        return current
    }

    private suspend fun findTrackByLegacyId(songId: Long): UnifiedTrack? {
        externalLikes?.find(songId)?.let { return it.toUnified() }
        externalLikes?.findUnified(legacySongId = songId)?.let { return it }
        synchronized(stateLock) {
            neteaseExternalTracks.firstOrNull {
                it.queueSongId == songId || matchesLegacyId(it.toUnified().id, songId)
            }?.let { return it.toUnified() }
            kugouExternalTracks.firstOrNull {
                matchesLegacyId(it.id, songId) || it.toLegacyExternalTrackOrNull()?.queueSongId == songId
            }?.let { return it }
            kugouLegacyIdsByTrack.entries.firstOrNull { songId in it.value }?.key
                ?.let { return UnifiedTrack(id = it, name = "") }
            kugouLikedTracks.firstOrNull { matchesLegacyId(it, songId) }
                ?.let { return UnifiedTrack(id = it, name = "") }
            qqExternalTracks.firstOrNull {
                matchesLegacyId(it.id, songId) || it.toLegacyExternalTrackOrNull()?.queueSongId == songId
            }?.let { return it }
            qqLegacyIdsByTrack.entries.firstOrNull { songId in it.value }?.key
                ?.let { return UnifiedTrack(id = it, name = "") }
            qqLikedTracks.firstOrNull { matchesLegacyId(it, songId) }
                ?.let { return UnifiedTrack(id = it, name = "") }
        }
        return resolveUnifiedTrack?.invoke(null, songId)
    }

    private suspend fun performNeteaseLike(
        songId: Long,
        like: Boolean,
        track: UnifiedTrack? = null
    ): Result<Unit> {
        val wasLikedBefore = synchronized(stateLock) {
            val prev = songId in neteaseLikedIds
            neteaseLikedIds = if (like) neteaseLikedIds + songId else neteaseLikedIds - songId
            rebuildStatesLocked()
            prev
        }
        val result = apiFlow(
            request = { apiService.likeSong(LikeSongRequest(trackId = songId, like = like)) },
            isSuccess = { it.isSuccess },
            code = { it.code },
            transform = { Unit }
        ).first()
        if (result.isSuccess) {
            playlistContentStoreProvider?.invoke()?.onNeteaseSongLikeChanged(
                songId = songId,
                like = like,
                track = track?.toDisplayTrack()
            )
        } else {
            synchronized(stateLock) {
                neteaseLikedIds = when {
                    like && !wasLikedBefore -> neteaseLikedIds - songId
                    !like && wasLikedBefore -> neteaseLikedIds + songId
                    else -> neteaseLikedIds
                }
                rebuildStatesLocked()
            }
        }
        return result
    }

    private suspend fun performNeteaseExternalLike(
        trackId: TrackId?,
        like: Boolean,
        title: String,
        kugouMeta: KugouTrackMeta?,
        legacyExternalId: Long?,
        track: UnifiedTrack?
    ): Result<Unit> {
        val likesStore = externalLikes ?: return Result.failure(IllegalStateException("该歌曲不支持收藏"))
        val rawFallback = track?.toLegacyExternalTrackOrNull() ?: run {
            if (trackId != null && trackId.platform != MusicPlatform.NETEASE && trackId.platform != MusicPlatform.LOCAL && title.isNotBlank()) {
                val hash = if (trackId.platform == MusicPlatform.KUGOU) {
                    kugouMeta?.hash?.trim()?.takeIf { it.isNotEmpty() } ?: trackId.rawId
                } else {
                    null
                }
                ExternalTrack(
                    id = hash ?: trackId.rawId,
                    name = title,
                    artists = "",
                    albumId = kugouMeta?.albumId.orEmpty(),
                    platform = trackId.platform,
                    hash = hash
                )
            } else {
                null
            }
        }
        val effectiveLegacyId = legacyExternalId?.takeIf { it < 0L }
            ?: rawFallback?.queueSongId
            ?: trackId?.toDeterministicLegacyId()
            ?: return Result.failure(IllegalStateException("该歌曲不支持收藏"))

        val resolvedFallback = if (like) {
            rawFallback?.takeIf { it.name.isNotBlank() }
                ?: likesStore.find(effectiveLegacyId)
                ?: likesStore.findUnified(trackId, effectiveLegacyId)?.toLegacyExternalTrackOrNull()
                ?: resolveUnifiedTrack?.invoke(trackId, effectiveLegacyId)?.toLegacyExternalTrackOrNull()
                ?: rawFallback
        } else {
            null
        }

        val (wasInTracks, wasManualBefore) = synchronized(stateLock) {
            val inTracks = neteaseExternalTracks.any {
                val unifiedId = it.toUnified().id
                it.queueSongId == effectiveLegacyId ||
                    (trackId != null && unifiedId == trackId) ||
                    matchesLegacyId(unifiedId, effectiveLegacyId)
            }
            val wasManual = effectiveLegacyId in manualNegativeIds
            if (like) {
                neteaseExternalPendingRemoves.remove(effectiveLegacyId)
                trackId?.let { neteaseExternalPendingRemoveTracks.remove(it) }
                neteaseExternalPendingAdds[effectiveLegacyId] = trackId
            } else {
                neteaseExternalPendingAdds.remove(effectiveLegacyId)
                if (trackId != null) {
                    neteaseExternalPendingAdds.entries.removeAll { it.value == trackId }
                    neteaseExternalPendingRemoveTracks.add(trackId)
                }
                neteaseExternalPendingRemoves.add(effectiveLegacyId)
                manualNegativeIds = manualNegativeIds - effectiveLegacyId
            }
            rebuildStatesLocked()
            inTracks to wasManual
        }

        val result = likesStore.setLiked(effectiveLegacyId, like, resolvedFallback, trackId)
        if (result.isSuccess) {
            synchronized(stateLock) {
                if (like) {
                    val stillPendingAdd = neteaseExternalPendingAdds.remove(effectiveLegacyId) != null
                    if (stillPendingAdd && resolvedFallback != null &&
                        neteaseExternalTracks.none { it.resolveKey == resolvedFallback.resolveKey }
                    ) {
                        neteaseExternalTracks = listOf(resolvedFallback) + neteaseExternalTracks
                    }
                } else {
                    neteaseExternalPendingRemoves.remove(effectiveLegacyId)
                    trackId?.let { neteaseExternalPendingRemoveTracks.remove(it) }
                    neteaseExternalTracks = neteaseExternalTracks.filterNot { ext ->
                        val unifiedId = ext.toUnified().id
                        ext.queueSongId == effectiveLegacyId ||
                            (trackId != null && unifiedId == trackId) ||
                            matchesLegacyId(unifiedId, effectiveLegacyId)
                    }
                }
                rebuildStatesLocked()
            }
        } else {
            synchronized(stateLock) {
                if (like) {
                    if (!wasInTracks && !wasManualBefore) {
                        neteaseExternalPendingAdds.remove(effectiveLegacyId)
                    }
                } else {
                    neteaseExternalPendingRemoves.remove(effectiveLegacyId)
                    trackId?.let { neteaseExternalPendingRemoveTracks.remove(it) }
                    if (wasManualBefore) {
                        manualNegativeIds = manualNegativeIds + effectiveLegacyId
                    }
                }
                rebuildStatesLocked()
            }
        }
        return result
    }

    private suspend fun performKugouExternalLike(
        trackId: TrackId,
        like: Boolean,
        title: String,
        legacyExternalId: Long?,
        track: UnifiedTrack?
    ): Result<Unit> {
        val likesStore = externalLikes ?: return Result.failure(IllegalStateException("该歌曲不支持收藏"))
        val service = kugouLikeService ?: return Result.failure(IllegalStateException("酷狗收藏服务未就绪"))
        val likedPlaylistId = kugouLikedPlaylistId.value ?: run {
            val listId = service.likeListId().getOrElse { return Result.failure(it) }
            PlaylistId.kugou(listId.toString()).also { kugouLikedPlaylistId.value = it }
        }

        val resolvedTrack = if (like) {
            track?.takeIf { it.name.isNotBlank() }
                ?: likesStore.findUnified(trackId, legacyExternalId)
                ?: resolveUnifiedTrack?.invoke(trackId, legacyExternalId)
                ?: track
                ?: title.trim().takeIf { it.isNotEmpty() }?.let { UnifiedTrack(id = trackId, name = it) }
                ?: return Result.failure(IllegalStateException("找不到该歌曲信息，无法收藏"))
        } else {
            null
        }

        val wasInTracks = synchronized(stateLock) {
            val inTracks = kugouExternalTracks.any { it.id == trackId }
            if (like) {
                kugouExternalPendingRemoves.remove(trackId)
                kugouExternalPendingAdds[trackId] = legacyExternalId
            } else {
                kugouExternalPendingAdds.remove(trackId)
                kugouExternalPendingRemoves.add(trackId)
            }
            rebuildStatesLocked()
            inTracks
        }

        val result = likesStore.setUnifiedLiked(likedPlaylistId, trackId, resolvedTrack, like)
        if (result.isSuccess) {
            synchronized(stateLock) {
                if (like) {
                    val stillPendingAdd = kugouExternalPendingAdds.remove(trackId) != null
                    if (stillPendingAdd && resolvedTrack != null && kugouExternalTracks.none { it.id == trackId }) {
                        kugouExternalTracks = listOf(resolvedTrack) + kugouExternalTracks
                    }
                } else {
                    kugouExternalPendingRemoves.remove(trackId)
                    kugouExternalTracks = kugouExternalTracks.filterNot { it.id == trackId }
                }
                rebuildStatesLocked()
            }
        } else {
            synchronized(stateLock) {
                if (like) {
                    if (!wasInTracks) {
                        kugouExternalPendingAdds.remove(trackId)
                    }
                } else {
                    kugouExternalPendingRemoves.remove(trackId)
                }
                rebuildStatesLocked()
            }
        }
        return result
    }

    private suspend fun performKugouLike(
        trackId: TrackId,
        like: Boolean,
        title: String,
        kugouMeta: KugouTrackMeta?,
        legacyExternalId: Long?
    ): Result<Unit> {
        val service = kugouLikeService ?: return Result.failure(IllegalStateException("酷狗收藏服务未就绪"))
        val effectiveHash = kugouMeta?.hash?.trim()?.takeIf { it.isNotEmpty() } ?: trackId.rawId
        val normalizedTrackId = TrackId.kugou(effectiveHash)

        val (wasLikedBefore, addedLegacyId) = synchronized(stateLock) {
            var addedLegacy = false
            if (legacyExternalId != null && legacyExternalId < 0L) {
                val legacySet = kugouLegacyIdsByTrack.computeIfAbsent(normalizedTrackId) {
                    ConcurrentHashMap.newKeySet()
                }
                addedLegacy = legacySet.add(legacyExternalId)
            }
            val wasLiked = normalizedTrackId in kugouLikedTracks
            kugouLikedTracks = if (like) {
                kugouLikedTracks + normalizedTrackId
            } else {
                kugouLikedTracks - normalizedTrackId
            }
            rebuildStatesLocked()
            wasLiked to addedLegacy
        }

        val result = if (like) {
            service.likeTrack(
                trackName = title,
                hash = normalizedTrackId.rawId,
                albumId = kugouMeta?.albumId,
                mixSongId = kugouMeta?.mixSongId
            )
        } else {
            service.unlikeTrack(normalizedTrackId.rawId)
        }

        if (result.isSuccess) {
            playlistContentStoreProvider?.invoke()?.onKugouSongLikeChanged(kugouLikedPlaylistId.value)
            onKugouTrackLikeChanged?.let { callback ->
                val reportedTrack = UnifiedTrack(
                    id = normalizedTrackId,
                    name = title,
                    kugouMeta = kugouMeta
                )
                scope.launch {
                    runCatching { callback(reportedTrack, like) }.onFailure { error ->
                        AppLogger.w(
                            "SongLikeRepository",
                            "酷狗私人FM喜欢上报失败 trackId=${normalizedTrackId.canonical}",
                            error
                        )
                    }
                }
            }
        } else {
            synchronized(stateLock) {
                if (like && !wasLikedBefore) {
                    kugouLikedTracks = kugouLikedTracks - normalizedTrackId
                    if (addedLegacyId && legacyExternalId != null) {
                        kugouLegacyIdsByTrack[normalizedTrackId]?.remove(legacyExternalId)
                        if (kugouLegacyIdsByTrack[normalizedTrackId]?.isEmpty() == true) {
                            kugouLegacyIdsByTrack.remove(normalizedTrackId)
                        }
                    }
                } else if (!like && wasLikedBefore) {
                    kugouLikedTracks = kugouLikedTracks + normalizedTrackId
                    if (legacyExternalId != null && legacyExternalId < 0L) {
                        kugouLegacyIdsByTrack.computeIfAbsent(normalizedTrackId) {
                            ConcurrentHashMap.newKeySet()
                        }.add(legacyExternalId)
                    }
                }
                rebuildStatesLocked()
            }
        }
        return result
    }

    private suspend fun performQqExternalLike(
        trackId: TrackId,
        like: Boolean,
        title: String,
        legacyExternalId: Long?,
        track: UnifiedTrack?
    ): Result<Unit> {
        val likesStore = externalLikes ?: return Result.failure(IllegalStateException("该歌曲不支持收藏"))
        val service = qqLikeService ?: return Result.failure(AppError.Unauthorized)
        val likedPlaylistId = qqLikedPlaylistId.value ?: run {
            val tid = service.likedPlaylistTid().getOrElse { return Result.failure(it) }
            PlaylistId.of(MusicPlatform.QQ, tid.toString()).also { qqLikedPlaylistId.value = it }
        }
        val resolvedTrack = if (like) {
            track?.takeIf { it.name.isNotBlank() }
                ?: likesStore.findUnified(trackId, legacyExternalId)
                ?: resolveUnifiedTrack?.invoke(trackId, legacyExternalId)
                ?: track
                ?: title.trim().takeIf { it.isNotEmpty() }?.let { UnifiedTrack(id = trackId, name = it) }
                ?: return Result.failure(IllegalStateException("找不到该歌曲信息，无法收藏"))
        } else {
            null
        }
        val op = synchronized(stateLock) {
            val op = QqExternalLikeOp(like, legacyExternalId)
            qqPendingExternalLikes.getOrPut(trackId) { mutableListOf() }.add(op)
            applyQqExternalOverlayLocked(trackId)
            rebuildStatesLocked()
            op
        }
        val result = likesStore.setUnifiedLiked(likedPlaylistId, trackId, resolvedTrack, like)
        synchronized(stateLock) {
            val ops = qqPendingExternalLikes[trackId] ?: return@synchronized
            val index = ops.indexOf(op)
            // 已被更晚的成功请求覆盖
            if (index < 0) return@synchronized
            if (result.isSuccess) {
                ops.subList(0, index + 1).clear()
                if (!like) {
                    qqExternalTracks = qqExternalTracks.filterNot { it.id == trackId }
                } else if (resolvedTrack != null && qqExternalTracks.none { it.id == trackId }) {
                    qqExternalTracks = listOf(resolvedTrack) + qqExternalTracks
                }
            } else {
                ops.removeAt(index)
            }
            if (ops.isEmpty()) qqPendingExternalLikes.remove(trackId)
            applyQqExternalOverlayLocked(trackId)
            rebuildStatesLocked()
        }
        return result
    }

    private fun applyQqExternalOverlayLocked(trackId: TrackId) {
        qqExternalPendingAdds.remove(trackId)
        qqExternalPendingRemoves.remove(trackId)
        val latest = qqPendingExternalLikes[trackId]?.lastOrNull() ?: return
        if (latest.like) {
            qqExternalPendingAdds[trackId] = latest.legacyId
        } else {
            qqExternalPendingRemoves.add(trackId)
        }
    }

    private suspend fun performQqLike(
        trackId: TrackId,
        like: Boolean,
        legacyExternalId: Long?,
        track: UnifiedTrack?
    ): Result<Unit> {
        val service = qqLikeService ?: return Result.failure(AppError.Unauthorized)
        val normalizedTrackId = TrackId.qq(trackId.rawId.trim())
        val op = synchronized(stateLock) {
            if (legacyExternalId != null && legacyExternalId < 0L) {
                qqLegacyIdsByTrack.computeIfAbsent(normalizedTrackId) { ConcurrentHashMap.newKeySet() }
                    .add(legacyExternalId)
            }
            val op = QqLikeOp(
                seq = ++qqEditSeq,
                like = like,
                previous = normalizedTrackId in qqLikedTracks,
                previousEdit = qqLocalEdits[normalizedTrackId]
            )
            qqPendingLikes.getOrPut(normalizedTrackId) { mutableListOf() }.add(op)
            setQqLikedLocked(normalizedTrackId, like)
            qqLocalEdits[normalizedTrackId] = op.seq to like
            rebuildStatesLocked()
            op
        }
        val songId = track?.qqSongId ?: 0L
        val result = if (like) {
            service.likeTrack(songMid = normalizedTrackId.rawId, songId = songId)
        } else {
            service.unlikeTrack(songMid = normalizedTrackId.rawId, songId = songId)
        }
        synchronized(stateLock) {
            val ops = qqPendingLikes[normalizedTrackId] ?: return@synchronized
            val index = ops.indexOf(op)
            // 已被更晚的成功请求覆盖
            if (index < 0) return@synchronized
            val next = ops.getOrNull(index + 1)
            if (result.isSuccess) {
                ops.subList(0, index + 1).clear()
                next?.previous = like
                // 请求期间开始的同步也可能读到旧数据，完成后刷新序号
                if (qqLocalEdits[normalizedTrackId]?.second == like) {
                    val edit = ++qqEditSeq to like
                    qqLocalEdits[normalizedTrackId] = edit
                    next?.previousEdit = edit
                }
            } else {
                ops.removeAt(index)
                if (next != null) {
                    next.previous = op.previous
                    next.previousEdit = op.previousEdit
                } else {
                    setQqLikedLocked(normalizedTrackId, op.previous)
                    val edit = op.previousEdit
                    if (edit != null) {
                        qqLocalEdits[normalizedTrackId] = edit
                    } else {
                        qqLocalEdits.remove(normalizedTrackId)
                    }
                    rebuildStatesLocked()
                }
            }
            if (ops.isEmpty()) qqPendingLikes.remove(normalizedTrackId)
        }
        if (result.isSuccess) {
            val delta = if (op.previous == like) 0 else if (like) 1 else -1
            notifyQqLikedPlaylistChanged(service, delta)
        }
        return result
    }

    private suspend fun notifyQqLikedPlaylistChanged(service: QqLikeService, trackCountDelta: Int) {
        val contentStore = playlistContentStoreProvider?.invoke() ?: return
        val playlistId = qqLikedPlaylistId.value
            ?: service.likedPlaylistTid().getOrNull()?.let { PlaylistId.of(MusicPlatform.QQ, it.toString()) }
            ?: return
        contentStore.onQqSongLikeChanged(playlistId, trackCountDelta)
    }

    private fun setQqLikedLocked(trackId: TrackId, liked: Boolean) {
        qqLikedTracks = if (liked) qqLikedTracks + trackId else qqLikedTracks - trackId
    }

    private suspend fun isKugouLoggedIn(): Boolean =
        userPreferences?.activeAccountOf(MusicPlatform.KUGOU)?.first() != null

    private suspend fun isQqLoggedIn(): Boolean =
        userPreferences?.activeAccountOf(MusicPlatform.QQ)?.first() != null

    private fun rebuildStatesLocked() {
        val songIds = HashSet<Long>()
        val trackIds = LinkedHashSet<TrackId>()
        when (activePlatform) {
            MusicPlatform.KUGOU -> {
                trackIds.addAll(kugouLikedTracks)
                songIds.addAll(kugouDerivedSongIdsLocked())
                kugouExternalTracks.forEach { extTrack ->
                    if (extTrack.id in kugouExternalPendingRemoves) return@forEach
                    trackIds.add(extTrack.id)
                    addTrackSongIds(songIds, extTrack.id)
                    extTrack.toLegacyExternalTrackOrNull()?.queueSongId?.let(songIds::add)
                }
                kugouExternalPendingAdds.forEach { (tid, legacyId) ->
                    if (tid in kugouExternalPendingRemoves) return@forEach
                    trackIds.add(tid)
                    addTrackSongIds(songIds, tid)
                    if (legacyId != null && legacyId < 0L) {
                        songIds.add(legacyId)
                    }
                }
            }

            MusicPlatform.QQ -> {
                trackIds.addAll(qqLikedTracks)
                songIds.addAll(qqDerivedSongIdsLocked())
                qqExternalTracks.forEach { extTrack ->
                    if (extTrack.id in qqExternalPendingRemoves) return@forEach
                    trackIds.add(extTrack.id)
                    addTrackSongIds(songIds, extTrack.id)
                    extTrack.toLegacyExternalTrackOrNull()?.queueSongId?.let(songIds::add)
                }
                qqExternalPendingAdds.forEach { (tid, legacyId) ->
                    if (tid in qqExternalPendingRemoves) return@forEach
                    trackIds.add(tid)
                    addTrackSongIds(songIds, tid)
                    if (legacyId != null && legacyId < 0L) {
                        songIds.add(legacyId)
                    }
                }
            }

            MusicPlatform.LOCAL -> Unit

            else -> {
                songIds.addAll(neteaseLikedIds)
                neteaseLikedIds.forEach { id -> trackIds.add(TrackId.netease(id)) }
                neteaseExternalTracks.forEach { ext ->
                    val queueSongId = ext.queueSongId
                    val tid = ext.toUnified().id
                    if (queueSongId in neteaseExternalPendingRemoves || tid in neteaseExternalPendingRemoveTracks) {
                        return@forEach
                    }
                    songIds.add(queueSongId)
                    addTrackSongIds(songIds, tid)
                    trackIds.add(tid)
                }
                neteaseExternalPendingAdds.forEach { (legacyId, tid) ->
                    if (legacyId in neteaseExternalPendingRemoves || (tid != null && tid in neteaseExternalPendingRemoveTracks)) {
                        return@forEach
                    }
                    songIds.add(legacyId)
                    if (tid != null) {
                        trackIds.add(tid)
                        addTrackSongIds(songIds, tid)
                    }
                }
                manualNegativeIds.forEach { id ->
                    if (id !in neteaseExternalPendingRemoves) {
                        songIds.add(id)
                    }
                }
            }
        }
        _likedSongIds.value = songIds
        _likedTrackIds.value = trackIds
    }

    private fun kugouDerivedSongIdsLocked(): Set<Long> {
        val ids = HashSet<Long>()
        kugouLikedTracks.forEach { trackId ->
            addTrackSongIds(ids, trackId)
            kugouLegacyIdsByTrack[trackId]?.let(ids::addAll)
        }
        return ids
    }

    private fun qqDerivedSongIdsLocked(): Set<Long> {
        val ids = HashSet<Long>()
        qqLikedTracks.forEach { trackId ->
            addTrackSongIds(ids, trackId)
            qqLegacyIdsByTrack[trackId]?.let(ids::addAll)
        }
        return ids
    }

    // 酷狗搜索外部条目保留大写 hash，统一模型则会小写化，需同时覆盖两种派生 legacyId
    private fun kugouUppercaseLegacyId(trackId: TrackId): Long? {
        if (trackId.platform != MusicPlatform.KUGOU) return null
        val upper = trackId.rawId.uppercase()
        if (upper == trackId.rawId) return null
        return -1L - "${trackId.platform.key}:$upper".hashCode().toLong().absoluteValue
    }

    private fun addTrackSongIds(target: MutableSet<Long>, trackId: TrackId) {
        target.add(trackId.toDeterministicLegacyId())
        kugouUppercaseLegacyId(trackId)?.let(target::add)
    }

    private fun matchesLegacyId(trackId: TrackId, legacyId: Long): Boolean =
        trackId.toDeterministicLegacyId() == legacyId || kugouUppercaseLegacyId(trackId) == legacyId

    private class QqLikeOp(
        val seq: Long,
        val like: Boolean,
        var previous: Boolean,
        var previousEdit: Pair<Long, Boolean>?
    )

    private class QqExternalLikeOp(val like: Boolean, val legacyId: Long?)
}
