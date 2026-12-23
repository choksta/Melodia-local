package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val CONCERN_MODULE = "Concern.ConcernSystemServer"

// 关注接口使用的客户端参数
private val CONCERN_COMM = mapOf(
    "ct" to JsonPrimitive(20),
    "cv" to JsonPrimitive(2276),
    "platform" to JsonPrimitive("wk_v17"),
    "needNewCode" to JsonPrimitive(1)
)

data class QqArtistDetailDto(
    val mid: String,
    val id: Long = 0L,
    val name: String,
    val avatarUrl: String = "",
    val coverUrl: String = "",
    val briefDesc: String = "",
    val alias: List<String> = emptyList()
)

data class QqArtistSongsPageDto(
    val songs: List<UnifiedTrack>,
    val totalCount: Int,
    val hasMore: Boolean
)

data class QqArtistAlbumsPageDto(
    val albums: List<UnifiedAlbum>,
    val totalCount: Int,
    val hasMore: Boolean
)

// QQ 音乐歌手详情、歌曲、专辑、相似歌手与关注服务（参数对照 L-1124/QQMusicApi singer.py）
class QqArtistService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences
) {
    suspend fun getArtistDetail(singerMid: String): Result<QqArtistDetailDto> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }

        val response = cgiClient.executeCgi(
            module = "music.musichallSinger.SingerInfoInter",
            method = "GetSingerDetail",
            param = buildJsonObject {
                put("singer_mids", buildJsonArray { add(JsonPrimitive(cleanMid)) })
                put("group_singer", true)
                put("wiki_singer", true)
                put("ex_singer", true)
                put("pic", true)
                put("photos", true)
            }
        )
        val first = (response.data["singer_list"] as? JsonArray)
            ?.firstOrNull() as? JsonObject
            ?: throw AppError.ParseError
        parseArtistDetail(cleanMid, first)
    }

    suspend fun getArtistSongs(
        singerMid: String,
        offset: Int = 0,
        limit: Int = 30,
        order: String = "hot"
    ): Result<QqArtistSongsPageDto> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 50)
        val orderCode = if (order.equals("time", ignoreCase = true) || order.equals("latest", ignoreCase = true)) 0 else 1

        val response = cgiClient.executeCgi(
            module = "musichall.song_list_server",
            method = "GetSingerSongList",
            param = buildJsonObject {
                put("singerMid", cleanMid)
                put("order", orderCode)
                put("number", safeLimit)
                put("begin", safeOffset)
            }
        )
        val total = response.data.qqSafeInt("totalNum")
        val rawList = (response.data["songList"] as? JsonArray).orEmpty()
        val songs = rawList.mapNotNull { elem ->
            val wrapper = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (wrapper["songInfo"] as? JsonObject) ?: wrapper
            QqTrackMapper.toUnifiedTrack(songObj)
        }
        val hasMore = when {
            rawList.isEmpty() -> false
            total > 0 -> safeOffset + rawList.size < total
            else -> rawList.size >= safeLimit
        }
        QqArtistSongsPageDto(
            songs = songs,
            totalCount = total.takeIf { it > 0 } ?: songs.size,
            hasMore = hasMore
        )
    }

    suspend fun getArtistAlbums(
        singerMid: String,
        offset: Int = 0,
        limit: Int = 30,
        order: String = "hot"
    ): Result<QqArtistAlbumsPageDto> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 50)
        val orderCode = if (order.equals("time", ignoreCase = true) || order.equals("latest", ignoreCase = true)) 0 else 1

        val response = cgiClient.executeCgi(
            module = "music.musichallAlbum.AlbumListServer",
            method = "GetAlbumList",
            param = buildJsonObject {
                put("singerMid", cleanMid)
                put("order", orderCode)
                put("number", safeLimit)
                put("begin", safeOffset)
            }
        )
        val total = response.data.qqSafeInt("total")
        val rawList = (response.data["albumList"] as? JsonArray).orEmpty()
        val albums = rawList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            QqTrackMapper.toUnifiedAlbum(obj)
        }
        val hasMore = when {
            rawList.isEmpty() -> false
            total > 0 -> safeOffset + rawList.size < total
            else -> rawList.size >= safeLimit
        }
        QqArtistAlbumsPageDto(
            albums = albums,
            totalCount = total.takeIf { it > 0 } ?: albums.size,
            hasMore = hasMore
        )
    }

    suspend fun getSimilarArtists(
        singerMid: String,
        number: Int = 10
    ): Result<List<UnifiedArtist>> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }
        val safeNumber = number.coerceIn(1, 30)

        val response = cgiClient.executeCgi(
            module = "music.SimilarSingerSvr",
            method = "GetSimilarSingerList",
            param = buildJsonObject {
                put("singerMid", cleanMid)
                put("number", safeNumber)
            }
        )
        val list = (response.data["singerlist"] as? JsonArray).orEmpty()
        list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            QqTrackMapper.toUnifiedArtist(obj)
        }
    }

    // 匿名查询会返回凭证失效码，未登录直接视为未关注
    suspend fun isArtistFollowed(singerMid: String): Result<Boolean> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }
        val credential = activeCredential() ?: return@runCatchingCancellable false

        val response = cgiClient.executeCgi(
            module = CONCERN_MODULE,
            method = "cgi_qry_concern_status",
            param = buildJsonObject {
                put("vec_userinfo", buildJsonArray { add(concernUser(cleanMid)) })
                put("opertype", 5)
                put("encrypt_singerid", 1)
            },
            commOverrides = CONCERN_COMM,
            credentialOverride = credential
        )
        val status = response.data["map_singer_status"] as? JsonObject ?: throw AppError.ParseError
        status.qqSafeInt(cleanMid) == 1
    }

    suspend fun setArtistFollowed(singerMid: String, follow: Boolean): Result<Unit> = runCatchingCancellable {
        val cleanMid = singerMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌手 MID" }
        val credential = activeCredential() ?: throw AppError.Unauthorized

        val response = cgiClient.executeCgi(
            module = CONCERN_MODULE,
            method = "cgi_concern_user_v2",
            param = buildJsonObject {
                put("opertype", if (follow) 0 else 1)
                put("source", 0)
                put("encrypt_singerid", 1)
                put("userinfo", concernUser(cleanMid))
            },
            commOverrides = CONCERN_COMM,
            credentialOverride = credential
        )
        // 子请求成功时业务结果仍可能失败，缺少 code 同样按失败处理
        val code = (response.data["code"] as? JsonPrimitive)?.intOrNull
        if (code != 0) {
            throw AppError.BizError(code ?: -1, "QQ 音乐关注操作失败")
        }
    }

    private fun concernUser(singerMid: String): JsonObject = buildJsonObject {
        put("usertype", 1)
        put("userid", singerMid)
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    internal fun parseArtistDetail(fallbackMid: String, item: JsonObject): QqArtistDetailDto {
        val basic = item["basic_info"] as? JsonObject ?: throw AppError.ParseError
        val extra = item["ex_info"] as? JsonObject
        val pic = item["pic"] as? JsonObject
        val mid = basic.qqSafeString("singer_mid").ifBlank { fallbackMid }
        val pmid = basic.qqSafeString("singer_pmid")
        val avatar = pic?.qqSafeString("pic").orEmpty()
            .ifBlank { QqTrackMapper.singerCoverUrl(mid.ifBlank { pmid }) }
        val cover = pic?.qqSafeString("big_black").orEmpty()
            .ifBlank { pic?.qqSafeString("big_white").orEmpty() }
            .ifBlank { avatar }
        val desc = extra?.qqSafeString("desc").orEmpty()
            .ifBlank { stripXmlTags(item.qqSafeString("wiki")) }
        val foreignName = extra?.qqSafeString("foreign_name").orEmpty()
        val alias = if (foreignName.isNotBlank()) listOf(foreignName) else emptyList()

        return QqArtistDetailDto(
            mid = mid,
            id = basic.qqSafeLong("singer_id"),
            name = basic.qqSafeString("name"),
            avatarUrl = avatar,
            coverUrl = cover,
            briefDesc = desc,
            alias = alias
        )
    }

    private fun stripXmlTags(raw: String): String =
        raw.replace(Regex("<[^>]+>"), "").trim()
}
