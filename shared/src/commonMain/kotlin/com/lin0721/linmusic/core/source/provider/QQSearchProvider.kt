package com.lin0721.linmusic.core.source.provider

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.core.source.SourceHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

private const val TAG = "QQSearchProvider"

// QQ 音乐搜索，基于公开搜索端点
class QQSearchProvider(
    private val httpGet: suspend (String, Map<String, String>) -> String = { url, headers ->
        SourceHttpClient.get(url, headers)
    }
) : PlatformSearchProvider {

    override val platform: MusicPlatform = MusicPlatform.QQ

    override suspend fun search(
        keyword: String,
        offset: Int,
        limit: Int
    ): List<ExternalTrack> {
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val safeLimit = limit.coerceAtLeast(1)
        val pn = (offset.coerceAtLeast(0) / safeLimit) + 1
        val headers = mapOf("Referer" to "https://y.qq.com/")

        // 标准搜索接口带完整专辑 mid 与时长
        var primaryError: Exception? = null
        try {
            val searchUrl = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp?w=$encoded&format=json&p=$pn&n=$safeLimit"
            val resp = httpGet(searchUrl, headers)
            if (resp.isBlank()) throw IllegalStateException("QQ 音乐标准搜索返回空响应")
            val root = SourceHttpClient.json.parseToJsonElement(resp) as? JsonObject
                ?: throw IllegalStateException("QQ 音乐标准搜索响应格式无效")
            val code = root["code"]?.jsonPrimitive?.intOrNull
            if (code != null && code != 0) {
                throw IllegalStateException("QQ 音乐标准搜索返回异常状态: code=$code")
            }
            val dataObj = root["data"] as? JsonObject
                ?: throw IllegalStateException("QQ 音乐标准搜索响应缺少 data")
            val songObj = dataObj["song"] as? JsonObject
                ?: throw IllegalStateException("QQ 音乐标准搜索响应缺少 song")
            val songList = songObj["list"] as? JsonArray
                ?: throw IllegalStateException("QQ 音乐标准搜索响应缺少 list")
            if (songList.isNotEmpty()) {
                return parsePrimarySongs(songList)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            primaryError = e
            AppLogger.w(TAG, "QQ 音乐标准搜索异常 [keyword=$keyword]: ${e.message}")
        }

        // 标准接口无结果时用 smartbox 兜底，仅首页有效
        if (offset > 0) {
            if (primaryError != null) throw primaryError
            return emptyList()
        }
        return try {
            val url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=$encoded&format=json"
            val resp = httpGet(url, headers)
            if (resp.isBlank()) throw IllegalStateException("QQ 音乐 smartbox 返回空响应")

            val root = SourceHttpClient.json.parseToJsonElement(resp) as? JsonObject
                ?: throw IllegalStateException("QQ 音乐 smartbox 响应格式无效")
            val code = root["code"]?.jsonPrimitive?.intOrNull
            if (code != null && code != 0) {
                throw IllegalStateException("QQ 音乐 smartbox 返回异常状态: code=$code")
            }
            val dataObj = root["data"] as? JsonObject
                ?: throw IllegalStateException("QQ 音乐 smartbox 响应缺少 data")
            val songObj = dataObj["song"] as? JsonObject ?: return emptyList()
            val itemList = songObj["itemlist"] as? JsonArray ?: return emptyList()

            parseSmartboxSongs(itemList)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "QQ 音乐 smartbox 搜索异常 [keyword=$keyword]: ${e.message}")
            if (primaryError == null) emptyList() else throw e
        }
    }

    private fun parsePrimarySongs(songList: JsonArray): List<ExternalTrack> = songList.mapNotNull { itemElem ->
        val obj = itemElem as? JsonObject ?: return@mapNotNull null
        val mid = obj["songmid"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        val songName = obj["songname"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        val album = obj["albumname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val albumMid = obj["albummid"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val intervalSec = obj["interval"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        val singerArr = obj["singer"] as? JsonArray
        val singers = singerArr?.mapNotNull {
            (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
        }.orEmpty()
        val artist = singers.joinToString(" / ")
        val firstSingerMid = (singerArr?.firstOrNull() as? JsonObject)
            ?.get("mid")?.jsonPrimitive?.contentOrNull.orEmpty()
        val coverUrl = when {
            albumMid.isNotBlank() && albumMid != "0" -> "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
            firstSingerMid.isNotBlank() -> "https://y.gtimg.cn/music/photo_new/T001R300x300M000$firstSingerMid.jpg"
            else -> ""
        }

        ExternalTrack(
            id = mid,
            name = songName,
            artists = artist,
            artistList = singers,
            albumName = album,
            durationMs = intervalSec * 1000L,
            coverUrl = coverUrl,
            platform = platform,
            qqSongId = obj["songid"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        )
    }

    private fun parseSmartboxSongs(itemList: JsonArray): List<ExternalTrack> = itemList.mapNotNull { itemElem ->
        val obj = itemElem as? JsonObject ?: return@mapNotNull null
        val mid = obj["mid"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        val songName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        val artist = obj["singer"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""

        ExternalTrack(
            id = mid,
            name = songName,
            artists = artist,
            artistList = if (artist.isNotBlank()) artist.split("、", "/") else emptyList(),
            albumName = "",
            durationMs = 0L,
            coverUrl = "",
            platform = platform,
            qqSongId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        )
    }
}
