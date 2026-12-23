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
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

private const val TAG = "KuwoSearchProvider"

// 酷我音乐搜索，基于公开搜索端点
class KuwoSearchProvider(
    private val httpGet: suspend (String, Map<String, String>) -> String = { url, headers ->
        SourceHttpClient.get(url, headers)
    }
) : PlatformSearchProvider {

    override val platform: MusicPlatform = MusicPlatform.KUWO

    override suspend fun search(
        keyword: String,
        offset: Int,
        limit: Int
    ): List<ExternalTrack> {
        return try {
            val encoded = URLEncoder.encode(keyword, "UTF-8")
            val safeLimit = limit.coerceAtLeast(1)
            val pn = (offset.coerceAtLeast(0) / safeLimit) + 1
            // 酷我公开搜索端点仅支持 HTTP
            val url = "http://search.kuwo.cn/r.s?&correct=1&vipver=1&stype=comprehensive&encoding=utf8&rformat=json&mobi=1&show_copyright_off=1&searchapi=6&all=$encoded&pn=$pn&rn=$safeLimit"
            val resp = httpGet(url, emptyMap())
            if (resp.isBlank()) throw IllegalStateException("酷我搜索返回空响应")

            val root = SourceHttpClient.json.parseToJsonElement(resp) as? JsonObject
                ?: throw IllegalStateException("酷我搜索响应格式无效")
            val content = root["content"] as? JsonArray
                ?: throw IllegalStateException("酷我搜索响应缺少 content 字段")
            if (content.isEmpty()) return emptyList()

            var abslist = content.firstNotNullOfOrNull { elem ->
                ((elem as? JsonObject)?.get("musicpage") as? JsonObject)?.get("abslist") as? JsonArray
            }
            if (abslist == null && content.size > 1) {
                abslist = ((content[1] as? JsonObject)?.get("musicpage") as? JsonObject)?.get("abslist") as? JsonArray
            }
            if (abslist == null) return emptyList()

            abslist.mapNotNull { itemElem ->
                val obj = itemElem as? JsonObject ?: return@mapNotNull null
                val ridRaw = obj["MUSICRID"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val id = ridRaw.removePrefix("MUSIC_")
                val songName = obj["SONGNAME"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                val artist = obj["ARTIST"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
                val album = obj["ALBUM"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
                val durationSec = obj["DURATION"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val mvPic = obj["hts_MVPIC"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val albumPicShort = obj["web_albumpic_short"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val cover = when {
                    mvPic.isNotBlank() -> mvPic
                    albumPicShort.isNotBlank() -> "https://img4.kuwo.cn/star/albumcover/$albumPicShort"
                    else -> ""
                }

                ExternalTrack(
                    id = id,
                    name = songName,
                    artists = artist,
                    artistList = if (artist.isNotBlank()) artist.split("&", "、", "/") else emptyList(),
                    albumName = album,
                    durationMs = durationSec * 1000L,
                    coverUrl = cover,
                    platform = platform
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "酷我搜索异常 [keyword=$keyword]: ${e.message}")
            throw e
        }
    }
}
