package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRouter
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import kotlinx.coroutines.flow.first

data class LoadedPlaylistQueue(
    val items: List<QueueItem>,
    val source: PlaySource,
    val partialError: Throwable? = null
)

// 跨平台歌单取歌并转换为播放队列（网易云自动补全 >1000 首，平台歌单走分页补全）
class PlaylistQueueLoader(
    private val playlistRepository: PlaylistRepository,
    private val platformPlaylistRouter: PlatformPlaylistRouter? = null
) {
    suspend fun load(playlistId: PlaylistId, allowPartial: Boolean = true): Result<LoadedPlaylistQueue> =
        runCatchingCancellable {
            if (playlistId.platform.usesPlatformRepository) {
                val router = platformPlaylistRouter
                    ?: throw IllegalStateException("歌单服务不可用")
                val detail = router.getPlaylistDetail(playlistId).first().getOrThrow()
                var partialError: Throwable? = null
                val tracks = if (detail.nextPageCursor != null) {
                    router.loadAllTracks(detail).first().getOrElse { err ->
                        partialError = err
                        if (!allowPartial) throw err
                        detail.tracks
                    }
                } else {
                    detail.tracks
                }
                if (tracks.isEmpty()) {
                    throw IllegalStateException(AppI18n.current.library.toastNoPlayablePlaylistTracks)
                }
                LoadedPlaylistQueue(
                    items = tracks.map(QueueItem::fromUnified),
                    source = PlaySource(
                        kind = PlaySource.Kind.PLAYLIST,
                        id = playlistId.toDeterministicLegacyId(),
                        name = detail.name,
                        coverUrl = detail.coverUrl,
                        platform = playlistId.platform,
                        rawId = playlistId.rawId
                    ),
                    partialError = partialError
                )
            } else {
                val id = playlistId.neteaseIdOrNull()
                    ?: throw IllegalStateException(AppI18n.current.library.toastIncompletePlayInfo)
                val detail = playlistRepository.getPlaylistDetail(id).first().getOrThrow()
                val tracks = if (detail.trackIds.size > detail.tracks.size) {
                    playlistRepository.loadAllTracks(detail).first().getOrElse { detail.tracks }
                } else {
                    detail.tracks
                }
                if (tracks.isEmpty()) {
                    throw IllegalStateException(AppI18n.current.library.toastNoPlayablePlaylistTracks)
                }
                val queueItems = tracks.map { track ->
                    QueueItem(track.id, track.name, track.ar.joinToString("/") { it.name }, track.al.picUrl)
                }
                LoadedPlaylistQueue(
                    items = queueItems,
                    source = PlaySource(PlaySource.Kind.PLAYLIST, detail.id, detail.name, detail.coverImgUrl)
                )
            }
        }
}
