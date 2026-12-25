package com.lin0721.linmusic.feature.player.data

import com.lin0721.linmusic.core.aiguide.AiGuideInfoSource
import com.lin0721.linmusic.core.aiguide.AiGuideTrackInfo
import com.lin0721.linmusic.core.aiguide.AiGuideTrackInfoProvider
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedAlbumDetail
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "AiGuideTrackInfo"
private const val FETCH_TIMEOUT_MS = 5_000L

class AiGuideTrackInfoProviderImpl(
    private val playerRepository: PlayerRepository,
    private val artistRepository: PlatformArtistRepository,
    private val albumRepository: PlatformAlbumRepository,
    private val timeoutMs: Long = FETCH_TIMEOUT_MS
) : AiGuideTrackInfoProvider {

    // 各项同时起步、各自限时，整体耗时不超过一个超时窗口
    override suspend fun fetch(source: AiGuideInfoSource): AiGuideTrackInfo = coroutineScope {
        val songId = source.trackId.takeIf { it.platform == MusicPlatform.NETEASE }?.neteaseIdOrNull()
        // 网易云队列项不带艺人与专辑 id，须先查歌曲详情
        val detail = async {
            songId?.let { id -> bounded("歌曲详情") { playerRepository.getSongDetail(id).first().getOrNull() } }
        }
        val wiki = async {
            songId?.let { id -> bounded("歌曲百科") { playerRepository.getSongWiki(id).first().getOrNull() } }
        }
        val album = async {
            bounded("专辑简介") {
                val albumId = source.albumId
                    ?: detail.await()?.al?.id?.takeIf { it > 0L }?.let(AlbumId::netease)
                albumId?.let { albumRepository.getAlbumDetail(it).first().getOrNull() }
            }
        }
        val artist = async {
            bounded("艺人简介") {
                val artistId = source.artistId
                    ?: detail.await()?.ar?.firstOrNull()?.id?.takeIf { it > 0L }?.let(ArtistId::netease)
                    ?: album.await()?.artistIdOf(source.trackId)
                artistId?.let { artistRepository.getArtistDetail(it).first().getOrNull() }
            }
        }

        val track = detail.await()
        val songWiki = wiki.await()
        val albumDetail = album.await()
        AiGuideTrackInfo(
            artistBio = artist.await()?.briefDesc.orEmpty(),
            albumDescription = albumDetail?.description.orEmpty(),
            creators = songWiki?.creatorRoles.orEmpty()
                .joinToString("；") { "${it.roleName}：${it.artistNames.joinToString("、")}" },
            style = songWiki?.style.orEmpty(),
            releaseDate = songWiki?.publishTime?.takeIf { it.isNotBlank() }
                ?: formatDate(albumDetail?.publishTimeMs ?: 0L),
            entertainment = songWiki?.entertainment.orEmpty(),
            awards = songWiki?.awards.orEmpty(),
            durationMs = track?.dt?.takeIf { it > 0L } ?: source.durationMs
        )
    }

    // QQ 队列项与酷狗搜索结果不带歌手 id；合辑的专辑歌手未必是本曲歌手，优先取曲目自身的
    private fun UnifiedAlbumDetail.artistIdOf(trackId: TrackId): ArtistId? =
        tracks.firstOrNull { it.id == trackId }?.artists?.firstNotNullOfOrNull { it.id }
            ?: artists.firstNotNullOfOrNull { it.id }

    private suspend fun <T> bounded(label: String, block: suspend () -> T?): T? = withTimeoutOrNull(timeoutMs) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "$label 获取失败", e)
            null
        }
    }

    private fun formatDate(timeMs: Long): String =
        if (timeMs > 0L) SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(timeMs)) else ""
}
