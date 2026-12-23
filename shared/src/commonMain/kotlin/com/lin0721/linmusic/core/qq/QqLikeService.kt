package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// QQ 音乐云端红心服务：作用于「我喜欢」歌单（dirid=201）
open class QqLikeService(
    private val playlistService: QqPlaylistService,
    private val userPreferences: UserPreferences,
    private val playbackService: QqPlaybackService? = null
) {
    private val stateMutex = Mutex()
    private val midToSongInfo = ConcurrentHashMap<String, QqPlaylistSongInput>()

    @Volatile
    private var cachedUid: String? = null

    @Volatile
    private var cachedTid: Long = 0L

    open fun clearCache() {
        midToSongInfo.clear()
        cachedUid = null
        cachedTid = 0L
    }

    // 「我喜欢」的 tid 随账号变化，dirid=201 则所有账号相同
    open suspend fun likedPlaylistTid(): Result<Long> = runCatchingCancellable {
        val uid = requireActiveUid()
        ensureCacheOwner(uid)
        cachedTid.takeIf { it > 0L } ?: run {
            val tid = playlistService.getLikedPlaylist(offset = 0, limit = 1).getOrThrow().tid
            if (tid <= 0L) throw AppError.BizError(-1, "无法获取 QQ「我喜欢」歌单 ID")
            stateMutex.withLock {
                if (cachedUid == uid) cachedTid = tid
            }
            tid
        }
    }

    // 分页拉取「我喜欢」歌单曲目，返回 songmid -> (songId, songType) 映射并刷新缓存
    open suspend fun fetchLikedTracks(): Result<Map<String, QqPlaylistSongInput>> =
        runCatchingCancellable {
            val uid = requireActiveUid()
            val collected = LinkedHashMap<String, QqPlaylistSongInput>()
            var tid = 0L
            var offset = 0
            var page = 0
            while (page < MAX_PAGES) {
                val detail = playlistService.getLikedPlaylist(offset = offset, limit = PAGE_SIZE).getOrThrow()
                if (detail.tid > 0L) tid = detail.tid
                if (detail.tracks.isEmpty()) break
                for (track in detail.tracks) {
                    val mid = track.id.rawId.trim()
                    if (mid.isEmpty()) continue
                    val songId = track.qqSongId ?: 0L
                    val songType = detail.songTypesByMid[mid] ?: 0
                    collected[mid] = QqPlaylistSongInput(songId = songId, songType = songType)
                }
                offset += detail.tracks.size
                if (!detail.hasMore || offset >= detail.totalCount) break
                page++
            }
            stateMutex.withLock {
                cachedUid = uid
                cachedTid = tid
                midToSongInfo.clear()
                midToSongInfo.putAll(collected)
            }
            collected.toMap()
        }

    // 收藏歌曲到「我喜欢」歌单（dirid=201）
    open suspend fun likeTrack(
        songMid: String,
        songId: Long = 0L,
        songType: Int = 0
    ): Result<Unit> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }
        val uid = requireActiveUid()
        ensureCacheOwner(uid)

        val resolvedSongId = songId.takeIf { it > 0L }
            ?: midToSongInfo[cleanMid]?.songId?.takeIf { it > 0L }
            ?: playbackService?.getSongDetail(cleanMid)?.getOrNull()?.songId?.takeIf { it > 0L }
            ?: throw AppError.BizError(-1, "无法获取 QQ 歌曲数字 ID")

        val input = QqPlaylistSongInput(songId = resolvedSongId, songType = songType)
        playlistService.addSongs(dirId = QQ_LIKED_DIRID, songs = listOf(input)).getOrThrow()
        midToSongInfo[cleanMid] = input
    }

    // 从「我喜欢」歌单取消收藏歌曲（dirid=201）
    open suspend fun unlikeTrack(
        songMid: String,
        songId: Long = 0L,
        songType: Int = 0
    ): Result<Unit> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }
        val uid = requireActiveUid()
        ensureCacheOwner(uid)

        val cached = midToSongInfo[cleanMid]
        var input = if (songId > 0L) {
            QqPlaylistSongInput(songId = songId, songType = songType.takeIf { it != 0 } ?: cached?.songType ?: 0)
        } else {
            cached
        }
        if (input == null || input.songId <= 0L) {
            fetchLikedTracks().getOrThrow()
            input = midToSongInfo[cleanMid]
        }
        if (input == null || input.songId <= 0L) {
            midToSongInfo.remove(cleanMid)
            return@runCatchingCancellable
        }

        playlistService.removeSongs(dirId = QQ_LIKED_DIRID, songs = listOf(input)).getOrThrow()
        midToSongInfo.remove(cleanMid)
    }

    private suspend fun requireActiveUid(): String {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first()
            ?: throw AppError.Unauthorized
        val credential = QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
        if (!credential.isValid) {
            throw AppError.Unauthorized
        }
        return credential.effectiveMusicId
    }

    private suspend fun ensureCacheOwner(uid: String) {
        stateMutex.withLock {
            if (cachedUid != uid) {
                midToSongInfo.clear()
                cachedUid = uid
                cachedTid = 0L
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 50
    }
}
