package com.lin0721.linmusic.feature.player.domain

import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.player.data.PlayerRepository
import com.lin0721.linmusic.feature.playlist.data.AlbumWorkRepository
import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import com.lin0721.linmusic.feature.playlist.domain.findTrackWorkInfo
import com.lin0721.linmusic.feature.playlist.domain.hasWorkTitleSeparator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

private const val STOP_TIMEOUT_MS = 5_000L

// 当前曲目的作品信息，播放页与播放条共用
// 切歌后新结果返回前仍是上一首的值，界面须用 resolveTrackWork 核对
@OptIn(ExperimentalCoroutinesApi::class)
class CurrentTrackWorkSource(
    playbackController: PlaybackController,
    private val playerRepository: PlayerRepository,
    private val albumWorkRepository: AlbumWorkRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private data class Target(val songId: Long, val title: String)

    val current: StateFlow<TrackWorkInfo?> =
        combine(playbackController.nowPlaying, playbackController.currentQueueItem) { playing, item ->
            val songId = playing?.songId?.takeIf { it > 0L } ?: return@combine null
            val queueItem = item?.takeIf { it.songId == songId }
            if (queueItem != null && !queueItem.isNeteaseSong()) return@combine null
            Target(songId, playing.title.ifBlank { queueItem?.title.orEmpty() })
        }
            .distinctUntilChanged()
            .mapLatest { target -> target?.let { load(it) } }
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private suspend fun load(target: Target): TrackWorkInfo? {
        val works = albumWorkRepository.peekWorksOfSong(target.songId) ?: run {
            // 无冒号的曲名基本不属于作品集，省去请求
            if (!hasWorkTitleSeparator(target.title)) return null
            val albumId = playerRepository.getSongDetail(target.songId).firstOrNull()?.getOrNull()?.al?.id ?: return null
            albumWorkRepository.getAlbumWorks(albumId)
        }
        return findTrackWorkInfo(works, target.songId)
    }

    // 已下载的网易歌曲平台标识为本地
    private fun QueueItem.isNeteaseSong(): Boolean =
        external == null && radioId == 0L &&
            (effectivePlatform == MusicPlatform.NETEASE || effectivePlatform == MusicPlatform.LOCAL)
}
