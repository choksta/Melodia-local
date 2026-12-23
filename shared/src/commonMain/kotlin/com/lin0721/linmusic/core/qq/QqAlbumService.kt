package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class QqAlbumDetailDto(
    val id: Long = 0L,
    val mid: String,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val publishTimeMs: Long = 0L,
    val language: String = "",
    val artists: List<UnifiedArtist> = emptyList()
)

data class QqAlbumSongsPageDto(
    val albumMid: String,
    val totalCount: Int,
    val songs: List<UnifiedTrack>
)

// QQ 音乐专辑详情、歌曲列表与收藏服务（参数对照 L-1124/QQMusicApi album.py）
class QqAlbumService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences
) {
    suspend fun getAlbumDetail(albumIdOrMid: String): Result<QqAlbumDetailDto> = runCatchingCancellable {
        val clean = albumIdOrMid.trim()
        require(clean.isNotEmpty()) { "缺少 QQ 专辑标识" }

        val numericId = clean.toLongOrNull()?.takeIf { it > 0L }
        val param = buildJsonObject {
            if (numericId != null) {
                put("albumId", numericId)
            } else {
                // GetAlbumDetail 参数名为 albumMId（I 大写）
                put("albumMId", clean)
            }
        }
        val response = cgiClient.executeCgi(
            module = "music.musichallAlbum.AlbumInfoServer",
            method = "GetAlbumDetail",
            param = param
        )
        parseAlbumDetail(clean, response.data)
    }

    suspend fun getAlbumSongs(
        albumIdOrMid: String,
        offset: Int = 0,
        limit: Int = 30
    ): Result<QqAlbumSongsPageDto> = runCatchingCancellable {
        val clean = albumIdOrMid.trim()
        require(clean.isNotEmpty()) { "缺少 QQ 专辑标识" }
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 50)
        val numericId = clean.toLongOrNull()?.takeIf { it > 0L }

        val param = buildJsonObject {
            put("begin", safeOffset)
            put("num", safeLimit)
            // 缺省时返回倒序，2 为按曲目序号
            put("order", 2)
            if (numericId != null) {
                put("albumId", numericId)
            } else {
                // GetAlbumSongList 参数名为 albumMid（i 小写）
                put("albumMid", clean)
            }
        }
        val response = cgiClient.executeCgi(
            module = "music.musichallAlbum.AlbumSongList",
            method = "GetAlbumSongList",
            param = param
        )
        val albumMid = response.data.qqSafeString("albumMid").ifBlank { if (numericId == null) clean else "" }
        val total = response.data.qqSafeInt("totalNum")
        val rawList = (response.data["songList"] as? JsonArray).orEmpty()
        val songs = rawList.mapNotNull { elem ->
            val wrapper = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (wrapper["songInfo"] as? JsonObject) ?: wrapper
            QqTrackMapper.toUnifiedTrack(songObj)
        }
        QqAlbumSongsPageDto(
            albumMid = albumMid,
            totalCount = total.takeIf { it > 0 } ?: songs.size,
            songs = songs
        )
    }

    suspend fun setAlbumFavorite(albumIdOrMid: String, favorite: Boolean): Result<Unit> = runCatchingCancellable {
        val clean = albumIdOrMid.trim()
        require(clean.isNotEmpty()) { "缺少 QQ 专辑标识" }
        val credential = activeCredential() ?: throw AppError.Unauthorized

        val numericId = clean.toLongOrNull()?.takeIf { it > 0L }
            ?: getAlbumDetail(clean).getOrThrow().id.takeIf { it > 0L }
            ?: throw AppError.BizError(-1, "无法解析 QQ 专辑数字 ID")

        val method = if (favorite) "FavAlbum" else "CancelFavAlbum"
        val response = cgiClient.executeCgi(
            module = "music.musicasset.AlbumFavWrite",
            method = method,
            param = buildJsonObject {
                put("v_albumId", buildJsonArray { add(JsonPrimitive(numericId)) })
            },
            credentialOverride = credential
        )
        val result = response.data.qqSafeInt("result", 0)
        val failedIds = (response.data["v_failedAlbumId"] as? JsonArray).orEmpty()
        if (result != 0 || failedIds.isNotEmpty()) {
            throw AppError.BizError(result, if (favorite) "收藏专辑失败" else "取消收藏专辑失败")
        }
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    internal fun parseAlbumDetail(fallbackIdOrMid: String, data: JsonObject): QqAlbumDetailDto {
        val basic = data["basicInfo"] as? JsonObject ?: throw AppError.ParseError
        val mid = basic.qqSafeString("albumMid")
            .ifBlank { basic.qqSafeString("albumMID") }
            .ifBlank { if (fallbackIdOrMid.toLongOrNull() == null) fallbackIdOrMid else "" }
        val id = basic.qqSafeLong("albumID").takeIf { it > 0L } ?: basic.qqSafeLong("albumId")
        val singerList = ((data["singer"] as? JsonObject)?.get("singerList") as? JsonArray).orEmpty()
        val artists = singerList.mapNotNull { elem ->
            (elem as? JsonObject)?.let { QqTrackMapper.toUnifiedArtist(it) }
        }
        val publishDate = basic.qqSafeString("publishDate").ifBlank { basic.qqSafeString("time_public") }
        return QqAlbumDetailDto(
            id = id,
            mid = mid,
            name = basic.qqSafeString("albumName").ifBlank { basic.qqSafeString("name") },
            coverUrl = QqTrackMapper.albumCoverUrl(mid),
            description = basic.qqSafeString("desc"),
            publishTimeMs = QqTrackMapper.parsePublishDateMs(publishDate),
            language = basic.qqSafeString("language"),
            artists = artists
        )
    }
}
