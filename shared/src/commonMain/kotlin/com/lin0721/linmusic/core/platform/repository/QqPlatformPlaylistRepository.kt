package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.qq.QQ_LIKED_DIRID
import com.lin0721.linmusic.core.qq.QqPlaybackService
import com.lin0721.linmusic.core.qq.QqPlaylistDetailDto
import com.lin0721.linmusic.core.qq.QqPlaylistService
import com.lin0721.linmusic.core.qq.QqPlaylistSongInput
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

internal sealed interface QqPlaylistTarget {
    data class DirId(val dirId: Int) : QqPlaylistTarget
    data class Tid(val tid: Long) : QqPlaylistTarget
    data class Unknown(val rawId: String) : QqPlaylistTarget
}

internal fun parseQqPlaylistTarget(rawId: String): QqPlaylistTarget {
    val trimmed = rawId.trim()
    if (trimmed.isEmpty()) return QqPlaylistTarget.Unknown(trimmed)
    if (trimmed.startsWith("dir:", ignoreCase = true)) {
        val dirId = trimmed.substring(4).trim().toIntOrNull()
        return if (dirId != null && dirId > 0) QqPlaylistTarget.DirId(dirId) else QqPlaylistTarget.Unknown(trimmed)
    }
    val numeric = trimmed.toLongOrNull()
    return if (numeric != null && numeric > 0L) QqPlaylistTarget.Tid(numeric) else QqPlaylistTarget.Unknown(trimmed)
}

// QQ 音乐歌单详情与增删改排序仓储
class QqPlatformPlaylistRepository(
    private val playlistService: QqPlaylistService,
    private val playbackService: QqPlaybackService? = null,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformPlaylistRepository {

    override fun getPlaylistDetail(playlistId: PlaylistId): Flow<Result<UnifiedPlaylist>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val detail = fetchFirstPage(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(Result.success(detail.toUnifiedPlaylist(playlistId)))
    }

    override fun loadMoreTracks(trackIds: List<TrackId>): Flow<Result<List<UnifiedTrack>>> =
        flowOf(Result.success(emptyList()))

    override fun loadTrackPage(playlistId: PlaylistId, cursor: String): Flow<Result<PlaylistTrackPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val target = parseQqPlaylistTarget(playlistId.rawId)
        if (target is QqPlaylistTarget.Unknown) {
            emit(Result.failure(IllegalArgumentException("无效 QQ 歌单 ID: ${playlistId.canonical}")))
            return@flow
        }
        emit(loadTrackPageInternal(target, cursor))
    }

    override fun loadAllTracks(detail: UnifiedPlaylist): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val target = parseQqPlaylistTarget(detail.id.rawId)
        if (target is QqPlaylistTarget.Unknown) {
            emit(Result.failure(IllegalArgumentException("无效 QQ 歌单 ID: ${detail.id.canonical}")))
            return@flow
        }
        emit(
            collectTracksByCursor(
                initialCursor = formatOffsetCursor(0),
                maxPages = MAX_TRACK_PAGES,
                logTag = "QqPlatformPlaylistRepository"
            ) { cursor -> loadTrackPageInternal(target, cursor) }
        )
    }

    private suspend fun loadTrackPageInternal(
        target: QqPlaylistTarget,
        cursor: String
    ): Result<PlaylistTrackPage> {
        val offset = parseOffsetCursor(cursor)
            ?: return Result.failure(IllegalArgumentException("无效 QQ 歌单分页游标: $cursor"))
        val res = when (target) {
            is QqPlaylistTarget.DirId -> if (target.dirId == QQ_LIKED_DIRID) {
                playlistService.getLikedPlaylist(offset = offset, limit = QQ_TRACK_PAGE_SIZE)
            } else {
                playlistService.getPlaylistDetail(
                    songlistId = 0L,
                    dirId = target.dirId,
                    offset = offset,
                    limit = QQ_TRACK_PAGE_SIZE
                )
            }
            is QqPlaylistTarget.Tid -> playlistService.getPlaylistDetail(
                songlistId = target.tid,
                dirId = 0,
                offset = offset,
                limit = QQ_TRACK_PAGE_SIZE
            )
            is QqPlaylistTarget.Unknown -> return Result.failure(IllegalArgumentException("无效 QQ 歌单目标"))
        }
        return res.map { pageData ->
            PlaylistTrackPage(
                tracks = pageData.tracks,
                totalCount = pageData.totalCount,
                nextPageCursor = pageData.nextCursorFrom(offset)
            )
        }
    }

    override fun createPlaylist(
        platform: MusicPlatform,
        name: String,
        isPrivate: Boolean
    ): Flow<Result<UnifiedPlaylist>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            playlistService.createPlaylist(name, isPrivate).map { created ->
                val rawId = if (created.tid > 0L) created.tid.toString() else "dir:${created.dirId}"
                UnifiedPlaylist(
                    id = PlaylistId.of(MusicPlatform.QQ, rawId),
                    name = created.name,
                    isPublic = !isPrivate
                )
            }
        )
    }

    override fun subscribePlaylist(playlistId: PlaylistId, subscribe: Boolean): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val target = parseQqPlaylistTarget(playlistId.rawId)
        val tid = when (target) {
            is QqPlaylistTarget.Tid -> target.tid
            is QqPlaylistTarget.DirId -> {
                emit(Result.failure(IllegalArgumentException("收藏/取消收藏 QQ 歌单需要 disstid: ${playlistId.rawId}")))
                return@flow
            }
            is QqPlaylistTarget.Unknown -> {
                emit(Result.failure(IllegalArgumentException("无效 QQ 歌单 ID: ${playlistId.rawId}")))
                return@flow
            }
        }
        emit(playlistService.setPlaylistFavorite(tid, subscribe))
    }

    override fun addTracksToPlaylist(playlistId: PlaylistId, tracks: List<UnifiedTrack>): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        if (tracks.isEmpty()) {
            emit(Result.success(Unit))
            return@flow
        }
        val (dirId, tid) = resolveWritableTarget(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val inputs = resolveSongInputs(tracks, emptyMap(), emptyMap()).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(playlistService.addSongs(dirId = dirId, songs = inputs, tid = tid))
    }

    override fun removeTracksFromPlaylist(playlistId: PlaylistId, tracks: List<UnifiedTrack>): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        if (tracks.isEmpty()) {
            emit(Result.success(Unit))
            return@flow
        }
        val (dirId, tid) = resolveWritableTarget(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val metadata = fetchSongMetadata(dirId, tid, tracks).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val inputs = resolveSongInputs(tracks, metadata.songIdsByMid, metadata.songTypesByMid).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(playlistService.removeSongs(dirId = dirId, songs = inputs, tid = tid))
    }

    override fun renamePlaylist(playlistId: PlaylistId, name: String): Flow<Result<Unit>> =
        editPlaylist(playlistId, name = name)

    override fun updateDescription(playlistId: PlaylistId, description: String): Flow<Result<Unit>> =
        editPlaylist(playlistId, description = description)

    override fun deletePlaylist(playlistId: PlaylistId): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val (dirId, _) = resolveWritableTarget(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(playlistService.deletePlaylist(dirId))
    }

    override fun updatePlaylistCover(playlistId: PlaylistId, imageBytes: ByteArray): Flow<Result<String>> =
        flowOf(Result.failure(UnsupportedOperationException("QQ 音乐暂不支持更换歌单封面")))

    override fun sortPlaylistTracks(
        playlistId: PlaylistId,
        orderedTracks: List<UnifiedTrack>,
        listVer: Long
    ): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        if (orderedTracks.isEmpty()) {
            emit(Result.failure(IllegalArgumentException("排序曲目列表不能为空")))
            return@flow
        }
        val (dirId, tid) = resolveWritableTarget(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        val metadata = fetchSongMetadata(dirId, tid, orderedTracks).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        // 只提交部分曲目时服务端仍返回成功，但会打乱其余曲目的顺序
        if (orderedTracks.size < metadata.totalCount) {
            emit(Result.failure(IllegalStateException("歌单曲目未完整加载，无法排序")))
            return@flow
        }
        val inputs = resolveSongInputs(orderedTracks, metadata.songIdsByMid, metadata.songTypesByMid).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(playlistService.reorderSongs(dirId = dirId, songs = inputs, tid = tid))
    }

    private fun editPlaylist(
        playlistId: PlaylistId,
        name: String? = null,
        description: String? = null
    ): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val (dirId, _) = resolveWritableTarget(playlistId.rawId).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(playlistService.editPlaylist(dirId = dirId, name = name, description = description))
    }

    private suspend fun fetchFirstPage(rawId: String): Result<QqPlaylistDetailDto> =
        when (val target = parseQqPlaylistTarget(rawId)) {
            is QqPlaylistTarget.DirId -> if (target.dirId == QQ_LIKED_DIRID) {
                playlistService.getLikedPlaylist(offset = 0, limit = QQ_TRACK_PAGE_SIZE)
            } else {
                playlistService.getPlaylistDetail(
                    songlistId = 0L,
                    dirId = target.dirId,
                    offset = 0,
                    limit = QQ_TRACK_PAGE_SIZE
                )
            }
            is QqPlaylistTarget.Tid -> playlistService.getPlaylistDetail(
                songlistId = target.tid,
                dirId = 0,
                offset = 0,
                limit = QQ_TRACK_PAGE_SIZE
            )
            is QqPlaylistTarget.Unknown -> Result.failure(IllegalArgumentException("无效 QQ 歌单 ID: $rawId"))
        }

    private suspend fun resolveWritableTarget(rawId: String): Result<Pair<Int, Long>> =
        when (val target = parseQqPlaylistTarget(rawId)) {
            is QqPlaylistTarget.DirId -> Result.success(target.dirId to 0L)
            is QqPlaylistTarget.Tid -> {
                val created = playlistService.getCreatedPlaylists().getOrElse { return Result.failure(it) }
                val matched = created.firstOrNull { it.tid == target.tid }
                if (matched != null && matched.dirId > 0) {
                    Result.success(matched.dirId to target.tid)
                } else {
                    Result.failure(IllegalArgumentException("未能定位 QQ 自建歌单 dirId: ${target.tid}"))
                }
            }
            is QqPlaylistTarget.Unknown -> Result.failure(IllegalArgumentException("无效 QQ 歌单 ID: $rawId"))
        }

    private class SongMetadata(
        val songIdsByMid: Map<String, Long>,
        val songTypesByMid: Map<String, Int>,
        val totalCount: Int
    )

    // 翻页直到目标曲目全部命中，拉取失败时不降级，避免以错误的 songType 写入
    private suspend fun fetchSongMetadata(
        dirId: Int,
        tid: Long,
        targets: List<UnifiedTrack>
    ): Result<SongMetadata> {
        val pendingMids = targets.mapTo(HashSet()) { it.id.rawId.trim() }
        val songIdsByMid = HashMap<String, Long>()
        val songTypesByMid = HashMap<String, Int>()
        var totalCount = 0
        var offset = 0
        var page = 0
        while (pendingMids.isNotEmpty() && page < MAX_TRACK_PAGES) {
            val detail = if (dirId == QQ_LIKED_DIRID) {
                playlistService.getLikedPlaylist(offset = offset, limit = QQ_TRACK_PAGE_SIZE)
            } else {
                playlistService.getPlaylistDetail(
                    songlistId = tid,
                    dirId = dirId,
                    offset = offset,
                    limit = QQ_TRACK_PAGE_SIZE
                )
            }.getOrElse { return Result.failure(it) }
            totalCount = detail.totalCount
            if (detail.rawCount <= 0) break
            detail.tracks.forEach { track ->
                pendingMids.remove(track.id.rawId)
                track.qqSongId?.takeIf { it > 0L }?.let { songIdsByMid[track.id.rawId] = it }
            }
            songTypesByMid.putAll(detail.songTypesByMid)
            offset += detail.rawCount
            if (!detail.hasMore || (detail.totalCount > 0 && offset >= detail.totalCount)) break
            page++
        }
        return Result.success(SongMetadata(songIdsByMid, songTypesByMid, totalCount))
    }

    private suspend fun resolveSongInputs(
        tracks: List<UnifiedTrack>,
        songIdsByMid: Map<String, Long>,
        songTypesByMid: Map<String, Int>
    ): Result<List<QqPlaylistSongInput>> {
        val inputs = ArrayList<QqPlaylistSongInput>(tracks.size)
        for (track in tracks) {
            val mid = track.id.rawId.trim()
            val songId = track.qqSongId?.takeIf { it > 0L }
                ?: songIdsByMid[mid]?.takeIf { it > 0L }
                ?: playbackService?.getSongDetail(mid)?.getOrNull()?.songId?.takeIf { it > 0L }
            if (songId == null || songId <= 0L) {
                return Result.failure(IllegalArgumentException("QQ 曲目缺少数字 songId（${track.name}）"))
            }
            val songType = songTypesByMid[mid] ?: 0
            inputs += QqPlaylistSongInput(songId = songId, songType = songType)
        }
        return Result.success(inputs)
    }

    private fun QqPlaylistDetailDto.nextCursorFrom(offset: Int): String? {
        if (rawCount <= 0) return null
        val nextOffset = offset + rawCount
        if (!hasMore || (totalCount > 0 && nextOffset >= totalCount)) return null
        return formatOffsetCursor(nextOffset)
    }

    private fun QqPlaylistDetailDto.toUnifiedPlaylist(requestedId: PlaylistId): UnifiedPlaylist =
        UnifiedPlaylist(
            id = if (tid > 0L) PlaylistId.of(MusicPlatform.QQ, tid.toString()) else requestedId,
            name = name,
            coverUrl = coverUrl,
            description = description.takeIf { it.isNotBlank() },
            playCount = playCount,
            creator = creator,
            tracks = tracks,
            trackCount = totalCount.takeIf { it > 0 } ?: tracks.size,
            trackIds = tracks.map { it.id },
            isPublic = !isPrivate,
            hasCustomCover = coverUrl.isNotBlank(),
            nextPageCursor = nextCursorFrom(offset = 0),
            pagingInitialized = true
        )

    private companion object {
        private const val QQ_TRACK_PAGE_SIZE = 100
        private const val MAX_TRACK_PAGES = 200
        private const val OFFSET_CURSOR_PREFIX = "offset:"

        private fun formatOffsetCursor(offset: Int): String = "$OFFSET_CURSOR_PREFIX$offset"

        private fun parseOffsetCursor(cursor: String): Int? {
            if (!cursor.startsWith(OFFSET_CURSOR_PREFIX)) return null
            return cursor.removePrefix(OFFSET_CURSOR_PREFIX).toIntOrNull()?.takeIf { it >= 0 }
        }
    }
}
