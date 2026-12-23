package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.serialization.Serializable
import java.security.MessageDigest

data class AiGuideTrack(
    val songId: Long?,
    val title: String,
    val artist: String,
    val album: String,
    val infoSource: AiGuideInfoSource? = null
) {
    fun cacheKey(lang: ResolvedLanguage): String {
        val langSuffix = when (lang) {
            ResolvedLanguage.ZH_CN -> "zh"
            ResolvedLanguage.EN -> "en"
        }
        val idPart = if (songId != null && songId > 0L) {
            "ne_$songId"
        } else {
            "local_${sha256Hex16("$title|$artist|$album")}"
        }
        return "${idPart}_$langSuffix"
    }

    private fun sha256Hex16(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(16)
        for (i in 0 until 8) {
            val v = digest[i].toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }
}

@Serializable
data class AiGuideMessage(
    val role: String,
    val content: String
)

// 局域网同步的单篇导听，只含缓存键与正文
@Serializable
data class AiGuideSyncEntry(
    val key: String,
    val text: String,
    val updatedAtMs: Long
)

data class AiGuideSection(
    val title: String?,
    val body: String
)

sealed class AiGuideError : Exception() {
    data object InvalidKey : AiGuideError()
    data object NotFound : AiGuideError()
    data object RateLimited : AiGuideError()
    data class Server(val code: Int) : AiGuideError()
    data class Network(override val cause: Throwable?) : AiGuideError()
    data object Parse : AiGuideError()
    data object NotConfigured : AiGuideError()
    data object WebSearchUnsupported : AiGuideError()
    // 服务端在流中途返回错误，已收到的内容不完整
    data object Incomplete : AiGuideError()
}

sealed interface AiGuideState {
    data object Idle : AiGuideState
    data object NotConfigured : AiGuideState
    data class Streaming(val text: String) : AiGuideState
    data class Done(val text: String, val fromCache: Boolean) : AiGuideState
    data class Error(val error: AiGuideError) : AiGuideState
}

// 仅网易云曲目用 songId 作缓存键，本地与其他平台的 songId 不可靠，回落为元数据哈希
fun QueueItem.toAiGuideTrack(): AiGuideTrack = AiGuideTrack(
    songId = songId.takeIf {
        localUri.isNullOrBlank() && radioId == 0L && effectiveTrackId.platform == MusicPlatform.NETEASE
    },
    title = title,
    artist = artist,
    album = albumName,
    infoSource = toInfoSource()
)

private fun QueueItem.toInfoSource(): AiGuideInfoSource? {
    if (radioId != 0L) return null
    // 外部平台在线曲目的 localUri 存的是播放直链，按平台标识识别
    val identified = if (external != null) copy(localUri = null) else this
    val trackId = identified.effectiveTrackId
    if (trackId.platform == MusicPlatform.NETEASE || trackId.platform == MusicPlatform.LOCAL) {
        // 本地曲目匹配到网易云后 songId 为正数
        return songId.takeIf { it > 0L }?.let { AiGuideInfoSource(TrackId.netease(it), durationMs = durationMs) }
    }
    val unified = identified.toUnifiedTrack()
    return AiGuideInfoSource(
        trackId = trackId,
        albumId = unified.album?.id,
        artistId = unified.artists.firstOrNull()?.id
            ?: kugouSingerId?.takeIf { it.isNotBlank() && it != "0" }?.let(ArtistId::kugou),
        durationMs = durationMs.takeIf { it > 0L } ?: external?.durationMs ?: 0L
    )
}
