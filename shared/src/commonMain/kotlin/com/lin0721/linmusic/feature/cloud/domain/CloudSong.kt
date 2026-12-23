package com.lin0721.linmusic.feature.cloud.domain

import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.player.QueueItem
import kotlinx.serialization.Serializable

@Serializable
data class CloudSong(
    val songId: Long,
    val name: String,
    val artist: String,
    val album: String,
    val bitrate: Int,
    val fileSizeBytes: Long,
    val fileSizeText: String,
    val addedAtText: String,
    // 未识别歌曲的封面字段是网易云通用占位图而非真实封面，coverUrl 已在映射时置空
    val coverUrl: String?,
    val isUnmatched: Boolean,
    val durationMs: Long = 0,
    val addedAtMs: Long = 0,
    // 播放、评论、歌词、喜欢用的 id：已识别时为正版歌曲 id；删除与纠正匹配仍用云盘 songId
    val playSongId: Long = songId,
    val artistIds: List<Long> = emptyList(),
    val albumId: Long = 0
)

fun CloudSong.toQueueItem(): QueueItem = QueueItem(
    songId = playSongId,
    title = name,
    artist = artist,
    coverUrl = coverUrl.orEmpty(),
    durationMs = durationMs,
    cloudFileId = songId
)

fun CloudSong.toTrack(): Track {
    val artistNames = artist.split(" / ").filter { it.isNotBlank() }
    // 歌手名与 artistIds 数量一致时才按序绑定 id，避免缓存或手填分隔符导致错位
    val matchedIds = artistIds.takeIf { it.size == artistNames.size }
    val artists = artistNames.mapIndexed { index, artistName ->
        Artist(
            id = matchedIds?.get(index) ?: 0L,
            name = artistName
        )
    }
    return Track(
        id = playSongId,
        name = name,
        ar = artists,
        al = Album(
            id = albumId,
            name = album,
            picUrl = coverUrl.orEmpty()
        ),
        dt = durationMs
    )
}

@Serializable
data class CloudQuota(
    val usedBytes: Long,
    val maxBytes: Long,
    val totalCount: Int
) {
    val usedRatio: Float get() = if (maxBytes <= 0) 0f else (usedBytes.toFloat() / maxBytes).coerceIn(0f, 1f)
}
