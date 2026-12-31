package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilterOption
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilters
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSong
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioGroup
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedRankSong
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTrend
import com.lin0721.linmusic.core.platform.repository.cleanPlaylistBlurb
import com.lin0721.linmusic.core.platform.repository.cleanRankIntro
import com.lin0721.linmusic.core.platform.repository.pickDistinctCovers
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

data class QqRecommendedPlaylistsPageDto(
    val playlists: List<UnifiedPlaylist>,
    val fromLimit: Int = 0,
    val hasMore: Boolean = false
)

data class QqNewAlbumsPageDto(
    val total: Int,
    val albums: List<UnifiedAlbum>
)

data class QqRecommendShelfDto(
    val id: Long,
    val title: String,
    val cardCount: Int
)

data class QqHomeFeedDto(
    val shelves: List<QqRecommendShelfDto> = emptyList(),
    val playlists: List<UnifiedPlaylist> = emptyList()
)

// QQ 音乐发现页服务（参数对照 L-1124/QQMusicApi recommend.py/album.py 与 QQMusicApi-rs recommend.rs）
class QqDiscoverService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences
) {
    // 日推固定 dirid=202，需登录态
    suspend fun getDailyRecommendSongs(): Result<List<UnifiedTrack>> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val response = cgiClient.executeCgi(
            module = "music.srfDissInfo.aiDissInfo",
            method = "uniform_get_Dissinfo",
            param = buildJsonObject {
                put("dirid", DAILY_RECOMMEND_DIRID)
                put("optype", 3)
                put("tag", 1)
                put("userinfo", 0)
                put("pic_dpi", 300)
            },
            credentialOverride = credential
        )
        extractSongList(response.data)
    }

    suspend fun getRadioTracks(
        radioId: Int = DEFAULT_RADIO_ID,
        num: Int = 5,
        songIds: List<Long> = emptyList()
    ): Result<List<UnifiedTrack>> = runCatchingCancellable {
        val credential = activeCredential()
        val response = cgiClient.executeCgi(
            module = "music.radioProxy.MbTrackRadioSvr",
            method = "get_radio_track",
            param = buildJsonObject {
                put("id", radioId)
                put("num", num.coerceIn(1, 30))
                put("from", 0)
                put("scene", 0)
                put("song_ids", buildJsonArray {
                    songIds.forEach { add(JsonPrimitive(it)) }
                })
            },
            credentialOverride = credential
        )
        val rawTracks = (response.data["tracks"] as? JsonArray)
            ?: (response.data["songlist"] as? JsonArray)
            ?: emptyList<JsonElement>()
        rawTracks.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (obj["songInfo"] as? JsonObject) ?: obj
            QqTrackMapper.toUnifiedTrack(songObj)
        }
    }

    suspend fun getRadioGroups(): Result<List<UnifiedRadioGroup>> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "pf.radiosvr",
            method = "GetRadiolist",
            param = buildJsonObject {
                put("ct", "24")
            }
        )
        val rawGroups = (response.data["radio_list"] as? JsonArray).orEmpty()
        rawGroups.mapNotNull { groupElem ->
            val groupObj = groupElem as? JsonObject ?: return@mapNotNull null
            val title = groupObj.qqSafeString("title")
            val stations = (groupObj["list"] as? JsonArray).orEmpty().mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.qqSafeLong("id")
                // id=99 是猜你喜欢，已有私人 FM 入口
                if (id <= 0L || id == DEFAULT_RADIO_ID.toLong()) return@mapNotNull null
                val name = obj.qqSafeString("title")
                if (name.isBlank()) return@mapNotNull null
                UnifiedRadioStation(
                    platform = MusicPlatform.QQ,
                    id = id.toString(),
                    name = name,
                    coverUrl = obj.qqSafeString("pic_url").toHttpsUrl(),
                    listenCount = obj.qqSafeLong("listenNum")
                )
            }
            if (title.isBlank() || stations.isEmpty()) return@mapNotNull null
            UnifiedRadioGroup(name = title, stations = stations)
        }
    }

    // 电台续歌固定传空 song_ids，否则服务端会返回空；首选为空时退回旧模块
    suspend fun getStationTracks(radioId: Int, num: Int = 10): Result<List<UnifiedTrack>> = runCatchingCancellable {
        val primary = getRadioTracks(radioId = radioId, num = num, songIds = emptyList()).getOrDefault(emptyList())
        if (primary.isNotEmpty()) return@runCatchingCancellable primary
        val credential = activeCredential()
        val fallbackResp = cgiClient.executeCgi(
            module = "mb_track_radio_svr",
            method = "get_radio_track",
            param = buildJsonObject {
                put("id", radioId)
                put("firstplay", 1)
                put("num", num.coerceIn(1, 30))
            },
            credentialOverride = credential
        )
        val rawTracks = (fallbackResp.data["tracks"] as? JsonArray)
            ?: (fallbackResp.data["songlist"] as? JsonArray)
            ?: emptyList<JsonElement>()
        rawTracks.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (obj["songInfo"] as? JsonObject) ?: obj
            QqTrackMapper.toUnifiedTrack(songObj)
        }
    }

    suspend fun getArtistLibrary(
        query: UnifiedArtistQuery = UnifiedArtistQuery(),
        page: Int = 1
    ): Result<UnifiedArtistsPage> = runCatchingCancellable {
        val safePage = page.coerceAtLeast(1)
        val sin = (safePage - 1) * ARTIST_PAGE_SIZE
        val response = cgiClient.executeCgi(
            module = "Music.SingerListServer",
            method = "get_singer_list",
            param = buildJsonObject {
                put("area", query.area)
                put("sex", query.gender)
                put("genre", query.genre)
                put("index", query.initial)
                put("sin", sin)
                put("cur_page", safePage)
            }
        )
        val rawList = (response.data["singerlist"] as? JsonArray).orEmpty()
        val artists = rawList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val pic = obj.qqSafeString("singer_pic").toHttpsUrl()
            QqTrackMapper.toUnifiedArtist(obj)?.copy(avatarUrl = pic, picUrl = pic)
        }
        val tagsObj = response.data["tags"] as? JsonObject
        val filters = UnifiedArtistFilters(
            areas = parseFilterOptions(tagsObj?.get("area") as? JsonArray),
            genders = parseFilterOptions(tagsObj?.get("sex") as? JsonArray),
            genres = parseFilterOptions(tagsObj?.get("genre") as? JsonArray),
            initials = parseFilterOptions(tagsObj?.get("index") as? JsonArray)
        )
        val total = response.data.qqSafeInt("total")
        UnifiedArtistsPage(
            artists = artists,
            filters = filters,
            total = total,
            page = safePage,
            hasMore = rawList.isNotEmpty() && sin + rawList.size < total
        )
    }

    private fun parseFilterOptions(arr: JsonArray?): List<UnifiedArtistFilterOption> =
        arr.orEmpty().mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj.qqSafeString("name")
            if (name.isBlank()) return@mapNotNull null
            UnifiedArtistFilterOption(id = obj.qqSafeInt("id"), name = name)
        }

    suspend fun getRecommendedPlaylists(
        page: Int = 1,
        size: Int = 25
    ): Result<QqRecommendedPlaylistsPageDto> = runCatchingCancellable {
        val safePage = page.coerceAtLeast(1)
        val safeSize = size.coerceIn(1, 60)
        val response = cgiClient.executeCgi(
            module = "music.playlist.PlaylistSquare",
            method = "GetRecommendFeed",
            param = buildJsonObject {
                put("From", (safePage - 1) * safeSize)
                put("Size", safeSize)
            }
        )
        val hasMore = response.data.qqSafeBoolean("HasMore")
        val fromLimit = response.data.qqSafeInt("FromLimit", (safePage - 1) * safeSize + safeSize)
        val rawList = (response.data["List"] as? JsonArray).orEmpty()
        val playlists = rawList.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val playlistObj = item["Playlist"] as? JsonObject
            val basic = (playlistObj?.get("basic") as? JsonObject) ?: playlistObj ?: item
            parseRecommendPlaylist(basic)
        }
        QqRecommendedPlaylistsPageDto(
            playlists = playlists,
            fromLimit = fromLimit,
            hasMore = hasMore
        )
    }

    suspend fun getCategoryPlaylists(
        categoryId: Int,
        page: Int,
        size: Int
    ): Result<QqRecommendedPlaylistsPageDto> = runCatchingCancellable {
        val safePage = page.coerceAtLeast(1)
        val response = cgiClient.executeCgi(
            module = "playlist.PlayListCategoryServer",
            method = "get_category_content",
            param = categoryContentParam(categoryId, safePage, size)
        )
        val content = response.data["content"] as? JsonObject
            ?: return@runCatchingCancellable QqRecommendedPlaylistsPageDto(emptyList())
        val totalCnt = content.qqSafeInt("total_cnt")
        val rawItems = (content["v_item"] as? JsonArray).orEmpty()
        val playlists = rawItems.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val basic = (item["basic"] as? JsonObject) ?: return@mapNotNull null
            parseRecommendPlaylist(basic)
        }
        val consumed = (safePage - 1) * size + rawItems.size
        QqRecommendedPlaylistsPageDto(
            playlists = playlists,
            fromLimit = consumed,
            hasMore = rawItems.isNotEmpty() && consumed < totalCnt
        )
    }

    // 分类歌单接口页码从 0 开始
    private fun categoryContentParam(categoryId: Int, page: Int, size: Int): JsonObject = buildJsonObject {
        put("caller", "0")
        put("category_id", categoryId)
        put("size", size)
        put("page", page - 1)
        put("use_page", 1)
    }

    // 每批最多 20 个分类，每个取 3 张供去重
    suspend fun getCategoryCovers(categoryIds: List<Int>): Result<Map<Int, String>> = runCatchingCancellable {
        val candidates = LinkedHashMap<Int, List<String>>()
        for (chunk in categoryIds.distinct().chunked(20)) {
            val responses = cgiClient.executeCgiBatch(
                module = "playlist.PlayListCategoryServer",
                method = "get_category_content",
                params = chunk.map { categoryContentParam(it, page = 1, size = 3) }
            )
            chunk.forEachIndexed { index, catId ->
                val resp = responses.getOrNull(index) ?: return@forEachIndexed
                val content = resp.data["content"] as? JsonObject ?: return@forEachIndexed
                val rawItems = (content["v_item"] as? JsonArray).orEmpty()
                val covers = rawItems.mapNotNull { elem ->
                    val basic = (elem as? JsonObject)?.get("basic") as? JsonObject ?: return@mapNotNull null
                    parseRecommendPlaylist(basic)?.coverUrl?.takeIf { it.isNotBlank() }
                }
                if (covers.isNotEmpty()) candidates[catId] = covers
            }
        }
        pickDistinctCovers(candidates)
    }

    suspend fun getPlaylistTags(): Result<List<UnifiedPlaylistTag>> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "music.playlist.PlaylistSquare",
            method = "GetAllTag",
            param = buildJsonObject {}
        )
        val groups = (response.data["v_group"] as? JsonArray).orEmpty()
        groups.mapNotNull { groupElem ->
            val groupObj = groupElem as? JsonObject ?: return@mapNotNull null
            val groupId = groupObj.qqSafeInt("group_id")
            val groupName = groupObj.qqSafeString("group_name")
            if (groupName.isBlank()) return@mapNotNull null
            val children = (groupObj["v_item"] as? JsonArray).orEmpty().mapNotNull { itemElem ->
                val itemObj = itemElem as? JsonObject ?: return@mapNotNull null
                val itemId = itemObj.qqSafeInt("id")
                val itemName = itemObj.qqSafeString("name")
                if (itemId <= 0 || itemName.isBlank()) return@mapNotNull null
                UnifiedPlaylistTag(id = itemId, name = itemName)
            }
            if (children.isEmpty()) return@mapNotNull null
            UnifiedPlaylistTag(id = groupId, name = groupName, children = children)
        }
    }

    suspend fun getRankList(): Result<List<UnifiedRank>> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "musicToplist.ToplistInfoServer",
            method = "GetAll",
            param = buildJsonObject {}
        )
        val groups = (response.data["group"] as? JsonArray).orEmpty()
        val ranks = mutableListOf<UnifiedRank>()
        for (groupElem in groups) {
            val groupObj = groupElem as? JsonObject ?: continue
            val groupId = groupObj.qqSafeInt("groupId")
            val groupName = groupObj.qqSafeString("groupName")
            val toplists = (groupObj["toplist"] as? JsonArray).orEmpty()
            for (rankElem in toplists) {
                val rankObj = rankElem as? JsonObject ?: continue
                val topId = rankObj.qqSafeLong("topId")
                // MV 榜（topId=201）无音频 songInfoList，需过滤
                if (topId <= 0L || topId == MV_TOPLIST_ID) continue
                val title = rankObj.qqSafeString("title")
                if (title.isBlank()) continue
                val topSongs = (rankObj["song"] as? JsonArray).orEmpty().mapNotNull { songElem ->
                    val sObj = songElem as? JsonObject ?: return@mapNotNull null
                    val songTitle = sObj.qqSafeString("title")
                    if (songTitle.isBlank()) return@mapNotNull null
                    val singer = sObj.qqSafeString("singerName")
                    if (singer.isNotBlank()) "$songTitle - $singer" else songTitle
                }
                val topTracks = (rankObj["song"] as? JsonArray).orEmpty().mapNotNull { songElem ->
                    val sObj = songElem as? JsonObject ?: return@mapNotNull null
                    val name = sObj.qqSafeString("title")
                    if (name.isBlank()) null else UnifiedRankSong(name = name, artist = sObj.qqSafeString("singerName"))
                }
                ranks += parseRankInfo(rankObj, topId, title, topSongs, groupId = groupId, groupName = groupName)
                    .copy(topTracks = topTracks)
            }
        }
        // 同一榜单可能出现在多个分组
        ranks.distinctBy { it.rawRankId }
    }

    suspend fun getRankPeriods(rank: UnifiedRank): Result<List<UnifiedRankPeriod>> = runCatchingCancellable {
        val topId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
            ?: throw IllegalArgumentException("无效 QQ 排行榜 ID: ${rank.id}")
        val response = cgiClient.executeCgi(
            module = "musicToplist.ToplistInfoServer",
            method = "GetDetail",
            param = buildJsonObject {
                put("topId", topId)
                put("offset", 0)
                put("num", 1)
                put("period", "")
            }
        )
        val latest = (response.data["data"] as? JsonObject)?.qqSafeString("period").orEmpty().trim()
        buildQqRankPeriods(latest)
    }

    private fun formatWeekPeriodId(year: Int, week: Int): String =
        "${year.toString().padStart(4, '0')}_${week.toString().padStart(2, '0')}"

    internal fun parseQqRankPeriod(raw: String): UnifiedRankPeriod? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (QQ_DAILY_PERIOD_REGEX.matches(trimmed)) {
            return runCatching {
                LocalDate.parse(trimmed)
                UnifiedRankPeriod(id = trimmed, date = trimmed)
            }.getOrNull()
        }
        val weekMatch = QQ_WEEKLY_PERIOD_REGEX.matchEntire(trimmed)
        if (weekMatch != null) {
            val year = weekMatch.groupValues[1].toIntOrNull() ?: return null
            val week = weekMatch.groupValues[2].toIntOrNull() ?: return null
            if (week !in 1..53) return null
            return UnifiedRankPeriod(id = formatWeekPeriodId(year, week), week = week)
        }
        return null
    }

    internal fun buildQqRankPeriods(latestPeriod: String): List<UnifiedRankPeriod> {
        val parsed = parseQqRankPeriod(latestPeriod) ?: return emptyList()
        if (parsed.date.isNotEmpty()) {
            val start = runCatching { LocalDate.parse(parsed.date) }.getOrNull() ?: return emptyList()
            return (0 until 30).map { delta ->
                val date = start.minusDays(delta.toLong()).toString()
                UnifiedRankPeriod(id = date, date = date)
            }
        }
        if (parsed.week > 0) {
            val year = parsed.id.substringBefore('_').toIntOrNull() ?: return emptyList()
            val wf = WeekFields.ISO
            val anchor = runCatching {
                LocalDate.of(year, 1, 4)
                    .with(wf.weekOfWeekBasedYear(), parsed.week.toLong())
                    .with(DayOfWeek.MONDAY)
            }.getOrNull() ?: return emptyList()
            return (0 until 20).map { delta ->
                val d = anchor.minusWeeks(delta.toLong())
                val wy = d.get(wf.weekBasedYear())
                val ww = d.get(wf.weekOfWeekBasedYear())
                UnifiedRankPeriod(id = formatWeekPeriodId(wy, ww), date = d.toString(), week = ww)
            }
        }
        return emptyList()
    }

    suspend fun getRankTracks(
        rank: UnifiedRank,
        page: Int = 1,
        pageSize: Int = 30,
        query: UnifiedRankQuery = UnifiedRankQuery()
    ): Result<UnifiedRankTracksPage> = runCatchingCancellable {
        val topId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
            ?: throw IllegalArgumentException("无效 QQ 排行榜 ID: ${rank.id}")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safeSize
        val requestedRaw = query.periodId.trim()
        val response = cgiClient.executeCgi(
            module = "musicToplist.ToplistInfoServer",
            method = "GetDetail",
            param = buildJsonObject {
                put("topId", topId)
                put("offset", offset)
                put("num", safeSize)
                put("period", requestedRaw)
            }
        )
        val infoObj = response.data["data"] as? JsonObject
        val returnedRaw = infoObj?.qqSafeString("period").orEmpty().trim()
        val requestedPeriod = parseQqRankPeriod(requestedRaw)
        val returnedPeriod = parseQqRankPeriod(returnedRaw)
        if (requestedRaw.isNotEmpty()) {
            val matches = if (requestedPeriod != null && returnedPeriod != null) {
                requestedPeriod.id == returnedPeriod.id
            } else {
                requestedRaw == returnedRaw
            }
            if (!matches) {
                throw IllegalStateException(AppI18n.current.playlist.rankPeriodEmptyError)
            }
        }
        val totalNum = infoObj?.qqSafeInt("totalNum") ?: 0
        val rawSongList = (response.data["songInfoList"] as? JsonArray).orEmpty()
        val tracks = rawSongList.mapNotNull { elem ->
            (elem as? JsonObject)?.let(QqTrackMapper::toUnifiedTrack)
        }
        val (trends, positions) = parseRankMeta(infoObj, tracks)
        val updateNote = infoObj?.qqSafeString("updateTips").orEmpty().trim()
        val resolvedRank = if (infoObj != null) {
            val infoTitle = infoObj.qqSafeString("title").ifBlank { rank.name }
            parseRankInfo(
                obj = infoObj,
                topId = topId,
                title = infoTitle,
                topSongs = rank.topSongs,
                groupId = rank.groupId,
                groupName = rank.groupName
            ).let { parsed ->
                parsed.copy(
                    coverUrl = parsed.coverUrl.ifBlank { rank.coverUrl },
                    updateFrequency = parsed.updateFrequency.ifBlank { rank.updateFrequency },
                    intro = cleanRankIntro(parsed.intro.ifBlank { rank.intro }),
                    topTracks = rank.topTracks,
                    playCount = parsed.playCount.takeIf { it > 0L } ?: rank.playCount
                )
            }
        } else {
            rank.copy(intro = cleanRankIntro(rank.intro))
        }
        UnifiedRankTracksPage(
            rank = resolvedRank,
            tracks = tracks,
            totalCount = totalNum.takeIf { it > 0 } ?: (offset + rawSongList.size),
            page = safePage,
            hasMore = rawSongList.isNotEmpty() && offset + rawSongList.size < totalNum,
            trends = trends,
            positions = positions,
            updateNote = updateNote,
            period = returnedPeriod
        )
    }

    private fun parseRankMeta(
        infoObj: JsonObject?,
        tracks: List<UnifiedTrack>
    ): Pair<Map<TrackId, UnifiedRankTrend>, Map<TrackId, Int>> {
        val songItems = (infoObj?.get("song") as? JsonArray).orEmpty()
        if (songItems.isEmpty() || tracks.isEmpty()) return emptyMap<TrackId, UnifiedRankTrend>() to emptyMap()
        val trackIdByQqSongId = HashMap<Long, TrackId>(tracks.size)
        for (track in tracks) {
            val qqSongId = track.qqSongId ?: continue
            trackIdByQqSongId[qqSongId] = track.id
        }
        val trends = LinkedHashMap<TrackId, UnifiedRankTrend>()
        val positions = LinkedHashMap<TrackId, Int>()
        for (elem in songItems) {
            val obj = elem as? JsonObject ?: continue
            val songId = obj.qqSafeLong("songId")
            val trackId = trackIdByQqSongId[songId] ?: continue
            val rankPos = obj.qqSafeInt("rank")
            if (rankPos > 0) positions[trackId] = rankPos
            val trend = when (obj.qqSafeInt("rankType")) {
                1 -> RankTrend.UP
                2 -> RankTrend.DOWN
                3 -> RankTrend.SAME
                4 -> RankTrend.NEW
                6 -> RankTrend.SURGE
                else -> continue
            }
            trends[trackId] = UnifiedRankTrend(trend = trend, value = obj.qqSafeString("rankValue"))
        }
        return trends to positions
    }

    private fun parseRankInfo(
        obj: JsonObject,
        topId: Long,
        title: String,
        topSongs: List<String>,
        groupId: Int = 0,
        groupName: String = ""
    ): UnifiedRank {
        val cover = obj.qqSafeString("frontPicUrl")
            .ifBlank { obj.qqSafeString("headPicUrl") }
            .ifBlank { obj.qqSafeString("musichallPicUrl") }
            .toHttpsUrl()
        val intro = obj.qqSafeString("intro")
            .replace(HTML_BR_REGEX, "\n")
            .trim()
        val updateFrequency = obj.qqSafeString("updateTips")
            .ifBlank { obj.qqSafeString("updateTime") }
        return UnifiedRank(
            platform = MusicPlatform.QQ,
            id = topId.toString(),
            rawRankId = topId,
            rankCid = 0L,
            name = title,
            coverUrl = cover,
            updateFrequency = updateFrequency,
            topSongs = topSongs,
            intro = intro,
            groupId = groupId,
            groupName = groupName,
            playCount = obj.qqSafeLong("listenNum")
        )
    }

    // type: 1=内地, 2=欧美, 3=日本, 4=韩国, 5=最新, 6=港台
    suspend fun getNewSongs(type: Int = DEFAULT_NEW_SONG_TYPE): Result<List<UnifiedTrack>> =
        getNewSongItems(type).map { items -> items.map { it.track } }

    suspend fun getNewSongItems(type: Int = DEFAULT_NEW_SONG_TYPE): Result<List<UnifiedNewSong>> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "newsong.NewSongServer",
            method = "get_new_song_info",
            param = buildJsonObject {
                put("type", type)
            }
        )
        val tagBySongId = HashMap<Long, String>()
        (response.data["songTagInfoList"] as? JsonArray).orEmpty().forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val id = obj.qqSafeLong("id")
            val tag = obj.qqSafeString("tag")
            if (id > 0L && tag.isNotEmpty()) {
                tagBySongId.putIfAbsent(id, tag)
            }
        }
        val directList = (response.data["songlist"] as? JsonArray).orEmpty()
        directList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (obj["songInfo"] as? JsonObject) ?: (obj["Track"] as? JsonObject) ?: obj
            val track = QqTrackMapper.toUnifiedTrack(songObj) ?: return@mapNotNull null
            val publishDate = songObj.qqSafeString("time_public")
            val tag = track.qqSongId?.let { tagBySongId[it] }.orEmpty()
            UnifiedNewSong(track = track, publishDate = publishDate, tag = tag)
        }
    }

    // area: 1=内地, 2=港台, 3=欧美, 4=韩国, 5=日本, 6=其他
    suspend fun getNewAlbums(
        area: Int = DEFAULT_NEW_ALBUM_AREA,
        page: Int = 1,
        num: Int = 20
    ): Result<QqNewAlbumsPageDto> = runCatchingCancellable {
        val safePage = page.coerceAtLeast(1)
        val safeNum = num.coerceIn(1, 50)
        val response = cgiClient.executeCgi(
            module = "newalbum.NewAlbumServer",
            method = "get_new_album_info",
            param = buildJsonObject {
                put("area", area)
                put("num", safeNum)
                put("start", (safePage - 1) * safeNum)
            }
        )
        val total = response.data.qqSafeInt("total")
        val rawAlbums = (response.data["albums"] as? JsonArray).orEmpty()
        val albums = rawAlbums.mapNotNull { elem ->
            (elem as? JsonObject)?.let { QqTrackMapper.toUnifiedAlbum(it) }
        }
        QqNewAlbumsPageDto(
            total = total.takeIf { it > 0 } ?: albums.size,
            albums = albums
        )
    }

    suspend fun getHomeFeed(
        page: Int = 1,
        direction: Int = 0,
        sNum: Int = 0,
        vCache: List<String> = emptyList()
    ): Result<QqHomeFeedDto> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "music.recommend.RecommendFeed",
            method = "get_recommend_feed",
            param = buildJsonObject {
                put("direction", direction)
                put("page", page.coerceAtLeast(1))
                put("s_num", sNum.coerceAtLeast(0))
                put("v_cache", buildJsonArray {
                    vCache.forEach { add(JsonPrimitive(it)) }
                })
            }
        )
        val shelvesJson = (response.data["v_shelf"] as? JsonArray).orEmpty()
        val shelves = mutableListOf<QqRecommendShelfDto>()
        val playlists = mutableListOf<UnifiedPlaylist>()

        for (shelfElem in shelvesJson) {
            val shelfObj = shelfElem as? JsonObject ?: continue
            val niches = (shelfObj["v_niche"] as? JsonArray).orEmpty()
            var cardCount = 0
            for (nicheElem in niches) {
                val nicheObj = nicheElem as? JsonObject ?: continue
                val cards = (nicheObj["v_card"] as? JsonArray).orEmpty()
                cardCount += cards.size
                for (cardElem in cards) {
                    val cardObj = cardElem as? JsonObject ?: continue
                    // 视频、网页等卡片无法播放，只取歌单
                    if (cardObj.qqSafeInt("type", Int.MIN_VALUE) != FEED_CARD_TYPE_PLAYLIST) continue
                    val rawId = cardObj.qqSafeString("id")
                    if (rawId.isBlank() || rawId == "0") continue
                    val title = cardObj.qqSafeString("title")
                    if (title.isBlank()) continue
                    playlists += UnifiedPlaylist(
                        id = PlaylistId.of(MusicPlatform.QQ, rawId),
                        name = title,
                        coverUrl = cardObj.qqSafeString("cover").toHttpsUrl(),
                        description = cardObj.qqSafeString("subtitle").takeIf { it.isNotBlank() },
                        playCount = cardObj.qqSafeLong("cnt")
                    )
                }
            }
            shelves += QqRecommendShelfDto(
                id = shelfObj.qqSafeLong("id"),
                title = shelfObj.qqSafeString("title_content")
                    .ifBlank { shelfObj.qqSafeString("title_template") },
                cardCount = cardCount
            )
        }
        QqHomeFeedDto(
            shelves = shelves,
            playlists = playlists.distinctBy { it.id }
        )
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    private fun extractSongList(data: JsonObject): List<UnifiedTrack> {
        val directList = (data["songlist"] as? JsonArray)
            ?: (data["cdlist"] as? JsonArray)?.firstOrNull()?.let { first ->
                (first as? JsonObject)?.get("songlist") as? JsonArray
            }
            ?: return emptyList()
        return directList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val songObj = (obj["songInfo"] as? JsonObject) ?: (obj["Track"] as? JsonObject) ?: obj
            QqTrackMapper.toUnifiedTrack(songObj)
        }
    }

    private fun parseRecommendPlaylist(basic: JsonObject): UnifiedPlaylist? {
        val base = QqTrackMapper.toUnifiedPlaylist(basic)
        val id = base?.id ?: run {
            val rawId = basic.qqSafeLong("tid").takeIf { it > 0L }
                ?: basic.qqSafeLong("dissid").takeIf { it > 0L }
                ?: basic.qqSafeLong("id").takeIf { it > 0L }
                ?: return null
            PlaylistId.of(MusicPlatform.QQ, rawId.toString())
        }
        val coverFromNested = (basic["cover"] as? JsonObject)?.let { cover ->
            cover.qqSafeString("big_url")
                .ifBlank { cover.qqSafeString("medium_url") }
                .ifBlank { cover.qqSafeString("default_url") }
                .ifBlank { cover.qqSafeString("small_url") }
        }.orEmpty()
        val creatorObj = basic["creator"] as? JsonObject
        val creatorNick = creatorObj?.qqSafeString("nick").orEmpty()
            .ifBlank { creatorObj?.qqSafeString("name").orEmpty() }
        val creatorAvatar = creatorObj?.qqSafeString("avatarUrl").orEmpty()
            .ifBlank { creatorObj?.qqSafeString("avatar").orEmpty() }
            .toHttpsUrl()
        val creator = when {
            base?.creator != null && base.creator.nickname.isNotBlank() -> base.creator.copy(
                avatarUrl = base.creator.avatarUrl.toHttpsUrl().ifBlank { creatorAvatar }
            )
            creatorNick.isNotBlank() -> {
                val uid = creatorObj?.qqSafeString("encrypt_uin").orEmpty()
                    .ifBlank { creatorObj?.qqSafeLong("uin")?.takeIf { u -> u > 0L }?.toString().orEmpty() }
                UnifiedCreator(
                    id = base?.creator?.id ?: uid.takeIf { it.isNotBlank() }?.let { AccountId.qq(it) },
                    nickname = creatorNick,
                    avatarUrl = base?.creator?.avatarUrl.orEmpty().toHttpsUrl().ifBlank { creatorAvatar }
                )
            }
            else -> base?.creator
        }
        return UnifiedPlaylist(
            id = id,
            name = base?.name.orEmpty().ifBlank { basic.qqSafeString("title") },
            coverUrl = base?.coverUrl.orEmpty().ifBlank { coverFromNested }.toHttpsUrl(),
            description = cleanPlaylistBlurb(basic.qqSafeString("desc").ifBlank { base?.description.orEmpty() }).ifEmpty { null },
            playCount = base?.playCount ?: basic.qqSafeLong("play_cnt"),
            creator = creator,
            trackCount = base?.trackCount ?: basic.qqSafeInt("song_cnt")
        )
    }

    companion object {
        const val DAILY_RECOMMEND_DIRID = 202
        const val DEFAULT_RADIO_ID = 99
        const val DEFAULT_NEW_SONG_TYPE = 5
        const val DEFAULT_NEW_ALBUM_AREA = 1
        const val MV_TOPLIST_ID = 201L
        const val FEED_CARD_TYPE_PLAYLIST = 500
        const val ARTIST_PAGE_SIZE = 80
        private val HTML_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val QQ_DAILY_PERIOD_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
        private val QQ_WEEKLY_PERIOD_REGEX = Regex("""^(\d{4})_(\d{1,2})$""")
    }
}

private fun JsonObject.qqSafeBoolean(key: String, defaultValue: Boolean = false): Boolean =
    (this[key] as? JsonPrimitive)?.let { p ->
        p.booleanOrNull
            ?: p.intOrNull?.let { it != 0 }
            ?: when (p.contentOrNull?.trim()?.lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
    } ?: defaultValue
