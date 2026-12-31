package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random

enum class QqSearchType(val code: Int) {
    SONG(0),
    SINGER(1),
    ALBUM(2),
    SONGLIST(3),
    LYRIC(7)
}

data class QqSearchArtistDto(
    val artist: UnifiedArtist,
    val songCount: Int = 0,
    val albumCount: Int = 0
)

data class QqSearchLyricDto(
    val track: UnifiedTrack,
    val lyricSnippet: String
)

data class QqSearchPageDto(
    val songs: List<UnifiedTrack> = emptyList(),
    val artists: List<QqSearchArtistDto> = emptyList(),
    val albums: List<UnifiedAlbum> = emptyList(),
    val playlists: List<UnifiedPlaylist> = emptyList(),
    val lyrics: List<QqSearchLyricDto> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val rawFetchedCount: Int = 0
)

data class QqHotkeyDto(
    val keyword: String,
    val title: String = "",
    val score: Int = 0,
    val description: String = "",
    val iconUrl: String? = null,
    val coverUrl: String? = null
)

data class QqHotSearchBoardsDto(
    val items: List<QqHotkeyDto>,
    val updatedAt: Long = 0L
)

data class QqSuggestionItemDto(
    val text: String,
    val rawHint: String = "",
    val type: Int = 0,
    val resType: String = "",
    val iconUrl: String = ""
)

// QQ 音乐搜索、联想与热搜服务（参数对照 L-1124/QQMusicApi search.py）
class QqSearchService(
    private val cgiClient: QqCgiClient,
    private val searchIdProvider: () -> String = ::generateQqSearchId
) {
    suspend fun search(
        keyword: String,
        type: QqSearchType = QqSearchType.SONG,
        page: Int = 1,
        pageSize: Int = 30
    ): Result<QqSearchPageDto> = runCatchingCancellable {
        val cleanKeyword = keyword.trim()
        require(cleanKeyword.isNotEmpty()) { "搜索关键词不能为空" }
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)

        val response = cgiClient.executeCgi(
            module = "music.search.SearchCgiService",
            method = "DoSearchForQQMusicMobile",
            param = buildJsonObject {
                put("searchid", searchIdProvider())
                put("query", cleanKeyword)
                put("search_type", type.code)
                put("num_per_page", safeSize)
                put("page_num", safePage)
                put("highlight", false)
                put("grp", true)
                put("selectors", buildJsonObject {})
                put("vec_selectors", buildJsonArray {})
            }
        )
        parseSearchPage(response.data, type, safePage, safeSize)
    }

    suspend fun getSuggestions(keyword: String): Result<List<QqSuggestionItemDto>> = runCatchingCancellable {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) return@runCatchingCancellable emptyList()

        val response = cgiClient.executeCgi(
            module = "music.smartboxCgi.SmartBoxCgi",
            method = "GetSmartBoxResult",
            param = buildJsonObject {
                put("search_id", searchIdProvider())
                put("query", cleanKeyword)
                put("num_per_page", 0)
                put("page_idx", 0)
            }
        )
        val items = (response.data["items"] as? JsonArray).orEmpty()
        items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val hint = QqTrackMapper.stripHighlightTags(
                obj.qqSafeString("hint").ifBlank { obj.qqSafeString("hint_hilight") }
            )
            if (hint.isEmpty()) return@mapNotNull null
            QqSuggestionItemDto(
                text = hint,
                rawHint = obj.qqSafeString("hint_hilight"),
                type = obj.qqSafeInt("type"),
                resType = obj.qqSafeString("res_type"),
                iconUrl = obj.qqSafeString("pic_url").ifBlank { obj.qqSafeString("icon") }
            )
        }
    }

    suspend fun getHotSearchBoards(): Result<QqHotSearchBoardsDto> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "music.musicsearch.HotkeyService",
            method = "GetHotkeyForQQMusicMobile",
            param = buildJsonObject {
                put("search_id", searchIdProvider())
            }
        )
        parseHotSearchBoards(response.data)
    }

    suspend fun getHotSearches(): Result<List<QqHotkeyDto>> =
        getHotSearchBoards().map { it.items }

    internal fun parseHotSearchBoards(data: JsonObject): QqHotSearchBoardsDto {
        val updatedAt = parseQqHotkeyTimeMillis(data.qqSafeString("hotkey_time"))
        val list = (data["vec_hotkey"] as? JsonArray).orEmpty()
        val items = list.mapIndexedNotNull { index, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val keyword = obj.qqSafeString("query").ifBlank { obj.qqSafeString("title") }
            if (keyword.isEmpty()) return@mapIndexedNotNull null
            val score = obj.qqSafeInt("score").takeIf { it > 0 } ?: (list.size - index).coerceAtLeast(0)
            val cover = obj.qqSafeString("cover_pic_url")
                .ifBlank { obj.qqSafeString("pic_url") }
                .takeIf { it.isNotBlank() }
            val rawDesc = obj.qqSafeString("description").trim()
            val description = if (rawDesc == "正在热搜") "" else rawDesc
            QqHotkeyDto(
                keyword = keyword,
                title = obj.qqSafeString("title").ifBlank { keyword },
                score = score,
                description = description,
                iconUrl = null,
                coverUrl = cover
            )
        }
        return QqHotSearchBoardsDto(items = items, updatedAt = updatedAt)
    }

    internal fun parseQqHotkeyTimeMillis(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.length != 12 || trimmed.any { !it.isDigit() }) return 0L
        return runCatching {
            val year = trimmed.substring(0, 4).toInt()
            val month = trimmed.substring(4, 6).toInt()
            val day = trimmed.substring(6, 8).toInt()
            val hour = trimmed.substring(8, 10).toInt()
            val minute = trimmed.substring(10, 12).toInt()
            java.time.LocalDateTime.of(year, month, day, hour, minute)
                .atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)
    }

    internal fun parseSearchPage(
        data: JsonObject,
        type: QqSearchType,
        page: Int,
        pageSize: Int
    ): QqSearchPageDto {
        val meta = data["meta"] as? JsonObject
        val body = data["body"] as? JsonObject
        val totalCount = meta?.qqSafeInt("sum")?.takeIf { it >= 0 }
            ?: meta?.qqSafeInt("estimate_sum")?.takeIf { it >= 0 }
            ?: 0
        val hasNextPageField = meta != null && meta["nextpage"] is JsonPrimitive
        val nextPage = meta?.qqSafeInt("nextpage", -1) ?: -1

        val songs = ArrayList<UnifiedTrack>()
        val artists = ArrayList<QqSearchArtistDto>()
        val albums = ArrayList<UnifiedAlbum>()
        val playlists = ArrayList<UnifiedPlaylist>()
        val lyrics = ArrayList<QqSearchLyricDto>()
        val rawFetchedCount: Int

        when (type) {
            QqSearchType.SONG -> {
                val arr = (body?.get("item_song") as? JsonArray).orEmpty()
                rawFetchedCount = arr.size
                arr.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    QqTrackMapper.toUnifiedTrack(obj)?.let(songs::add)
                }
            }

            QqSearchType.LYRIC -> {
                val arr = (body?.get("item_song") as? JsonArray).orEmpty()
                rawFetchedCount = arr.size
                arr.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    val track = QqTrackMapper.toUnifiedTrack(obj) ?: return@forEach
                    val snippet = QqTrackMapper.stripHighlightTags(obj.qqSafeString("content"))
                        .replace("\\n", "\n")
                    lyrics.add(QqSearchLyricDto(track = track, lyricSnippet = snippet))
                }
            }

            QqSearchType.SINGER -> {
                val arr = (body?.get("singer") as? JsonArray).orEmpty()
                rawFetchedCount = arr.size
                arr.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    val artist = QqTrackMapper.toUnifiedArtist(obj) ?: return@forEach
                    artists.add(
                        QqSearchArtistDto(
                            artist = artist,
                            songCount = obj.qqSafeInt("songNum").takeIf { it > 0 } ?: obj.qqSafeInt("song_num"),
                            albumCount = obj.qqSafeInt("albumNum").takeIf { it > 0 } ?: obj.qqSafeInt("album_num")
                        )
                    )
                }
            }

            QqSearchType.ALBUM -> {
                val arr = (body?.get("item_album") as? JsonArray).orEmpty()
                rawFetchedCount = arr.size
                arr.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    QqTrackMapper.toUnifiedAlbum(obj)?.let(albums::add)
                }
            }

            QqSearchType.SONGLIST -> {
                val arr = (body?.get("item_songlist") as? JsonArray).orEmpty()
                rawFetchedCount = arr.size
                arr.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    QqTrackMapper.toUnifiedPlaylist(obj)?.let(playlists::add)
                }
            }
        }

        val hasMore = when {
            rawFetchedCount == 0 -> false
            hasNextPageField -> nextPage != -1
            totalCount > 0 -> (page - 1) * pageSize + rawFetchedCount < totalCount
            else -> rawFetchedCount >= pageSize
        }

        return QqSearchPageDto(
            songs = songs,
            artists = artists,
            albums = albums,
            playlists = playlists,
            lyrics = lyrics,
            totalCount = totalCount.takeIf { it > 0 } ?: rawFetchedCount,
            hasMore = hasMore,
            rawFetchedCount = rawFetchedCount
        )
    }
}

private fun generateQqSearchId(): String {
    val e = Random.nextInt(1, 20)
    val t = Random.nextLong(100_000_000L, 999_999_999L)
    val r = System.currentTimeMillis() % 86_400_000L
    return ((e * 18014398509481984L) + (t * 4294967296L) + r).toString()
}
