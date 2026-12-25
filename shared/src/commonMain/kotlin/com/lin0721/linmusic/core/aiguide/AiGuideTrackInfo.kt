package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.TrackId

// 查询扩展资料所需的平台标识，本地未匹配曲目与播客不带
data class AiGuideInfoSource(
    val trackId: TrackId,
    val albumId: AlbumId? = null,
    val artistId: ArtistId? = null,
    val durationMs: Long = 0L
)

data class AiGuideTrackInfo(
    val artistBio: String = "",
    val albumDescription: String = "",
    val creators: String = "",
    val style: String = "",
    val releaseDate: String = "",
    val entertainment: String = "",
    val awards: List<String> = emptyList(),
    val durationMs: Long = 0L
)

fun interface AiGuideTrackInfoProvider {
    suspend fun fetch(source: AiGuideInfoSource): AiGuideTrackInfo
}
