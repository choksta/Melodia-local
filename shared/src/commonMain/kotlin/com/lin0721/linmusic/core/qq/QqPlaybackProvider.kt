package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.player.PlatformPlaybackProvider
import com.lin0721.linmusic.core.player.PlaybackTrackMeta
import com.lin0721.linmusic.core.player.data.QqLyricsClient
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.source.MusicPlatform
import java.util.Locale

// QQ 音乐平台播放提供者：vkey 播放直链、歌词复用 QqLyricsClient、详情尺寸推算可用音质
class QqPlaybackProvider(
    private val playbackService: QqPlaybackService,
    private val lyricsClient: QqLyricsClient = QqLyricsClient(),
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformPlaybackProvider {

    override val platform: MusicPlatform = MusicPlatform.QQ

    override suspend fun resolvePlayback(
        trackId: TrackId,
        preferredQuality: UnifiedAudioQuality,
        meta: PlaybackTrackMeta?
    ): Result<SongPlaybackInfo> {
        if (!isEnabled()) {
            return Result.failure(IllegalStateException("QQ 音乐平台已关闭"))
        }
        if (trackId.platform != MusicPlatform.QQ) {
            return Result.failure(IllegalArgumentException("不支持的平台: ${trackId.platform.key}"))
        }
        return playbackService.getSongUrl(
            songMid = trackId.rawId,
            quality = preferredQuality,
            allowEncrypted = meta?.allowEncrypted ?: true
        ).map { urlResult ->
            SongPlaybackInfo(
                url = urlResult.url,
                isFreeTrial = false,
                level = urlResult.unifiedQuality.neteaseCode,
                encrypted = urlResult.encrypted,
                ekey = urlResult.ekey,
                encryptedFileSize = urlResult.encryptedFileSize,
                audioLength = urlResult.audioLength
            )
        }
    }

    override suspend fun getLyrics(
        trackId: TrackId,
        meta: PlaybackTrackMeta?
    ): Result<List<LyricLine>> {
        if (!isEnabled()) {
            return Result.failure(IllegalStateException("QQ 音乐平台已关闭"))
        }
        if (trackId.platform != MusicPlatform.QQ) {
            return Result.failure(IllegalArgumentException("不支持的平台: ${trackId.platform.key}"))
        }
        val queryTrack = buildLyricsTrack(trackId.rawId, meta) ?: return Result.success(emptyList())
        return Result.success(lyricsClient.fetch(queryTrack))
    }

    override suspend fun getRawLyrics(
        trackId: TrackId,
        meta: PlaybackTrackMeta?
    ): Result<String> = getLyrics(trackId, meta).map { lines ->
        lines.joinToString("\n") { line ->
            "[${formatLrcTimestamp(line.timeMs)}]${line.text}"
        }
    }

    override suspend fun getQualityLevels(tracks: List<TrackId>): Result<Map<TrackId, UnifiedAudioQuality>> =
        runCatchingCancellable {
            if (!isEnabled()) return@runCatchingCancellable emptyMap()
            val qqTracks = tracks.filter { it.platform == MusicPlatform.QQ }.distinct()
            if (qqTracks.isEmpty()) return@runCatchingCancellable emptyMap()

            val result = LinkedHashMap<TrackId, UnifiedAudioQuality>(qqTracks.size)
            for (trackId in qqTracks) {
                val highest = playbackService.getSongDetail(trackId.rawId)
                    .getOrNull()
                    ?.highestQuality
                if (highest != null) {
                    result[trackId] = highest
                }
            }
            result
        }

    private suspend fun buildLyricsTrack(songMid: String, meta: PlaybackTrackMeta?): Track? {
        val title = meta?.title?.trim().orEmpty()
        val artists = meta?.artists?.trim().orEmpty()
        val albumName = meta?.albumName?.trim().orEmpty()
        val durationMs = meta?.durationMs ?: 0L
        if (title.isNotEmpty() && artists.isNotEmpty() && durationMs > 0L) {
            return Track(
                name = title,
                ar = artists.split("/", "、", ",")
                    .mapNotNull { it.trim().takeIf { name -> name.isNotEmpty() } }
                    .map { Artist(name = it) },
                al = Album(name = albumName),
                dt = durationMs
            )
        }
        val detail = playbackService.getSongDetail(songMid).getOrNull() ?: return null
        val resolvedTitle = title.ifBlank { detail.title }
        val resolvedArtists = detail.singers.ifEmpty {
            artists.split("/", "、", ",").mapNotNull { it.trim().takeIf { name -> name.isNotEmpty() } }
        }
        val resolvedDuration = if (durationMs > 0L) durationMs else detail.durationMs
        if (resolvedTitle.isBlank() || resolvedArtists.isEmpty() || resolvedDuration <= 0L) {
            return null
        }
        return Track(
            id = detail.songId,
            name = resolvedTitle,
            ar = resolvedArtists.map { Artist(name = it) },
            al = Album(name = albumName.ifBlank { detail.albumName }),
            dt = resolvedDuration
        )
    }
}

// 阿拉伯语、波斯语等系统默认输出本地数字，歌词解析无法识别
internal fun formatLrcTimestamp(timeMs: Long): String {
    val safeMs = timeMs.coerceAtLeast(0L)
    val minutes = safeMs / 60_000L
    val seconds = (safeMs % 60_000L) / 1_000L
    val centiseconds = (safeMs % 1_000L) / 10L
    return String.format(Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, centiseconds)
}
