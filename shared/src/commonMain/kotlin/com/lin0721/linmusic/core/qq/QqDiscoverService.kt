package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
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

    suspend fun getRecommendedPlaylists(
        page: Int = 1,
        size: Int = 25,
        categoryId: Int = 0
    ): Result<QqRecommendedPlaylistsPageDto> = runCatchingCancellable {
        val safePage = page.coerceAtLeast(1)
        val safeSize = size.coerceIn(1, 60)
        if (categoryId > 0) {
            return@runCatchingCancellable getCategoryPlaylists(categoryId, safePage, safeSize)
        }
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

    private suspend fun getCategoryPlaylists(
        categoryId: Int,
        safePage: Int,
        safeSize: Int
    ): QqRecommendedPlaylistsPageDto {
        val response = cgiClient.executeCgi(
            module = "playlist.PlayListCategoryServer",
            method = "get_category_content",
            param = buildJsonObject {
                put("caller", "0")
                put("category_id", categoryId)
                put("size", safeSize)
                // 分类歌单接口页码从 0 开始
                put("page", safePage - 1)
                put("use_page", 1)
            }
        )
        val content = (response.data["content"] as? JsonObject) ?: return QqRecommendedPlaylistsPageDto(emptyList())
        val totalCnt = content.qqSafeInt("total_cnt")
        val rawItems = (content["v_item"] as? JsonArray).orEmpty()
        val playlists = rawItems.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val basic = (item["basic"] as? JsonObject) ?: return@mapNotNull null
            parseRecommendPlaylist(basic)
        }
        val consumed = (safePage - 1) * safeSize + rawItems.size
        return QqRecommendedPlaylistsPageDto(
            playlists = playlists,
            fromLimit = consumed,
            hasMore = rawItems.isNotEmpty() && consumed < totalCnt
        )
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
                ranks += parseRankInfo(rankObj, topId, title, topSongs)
            }
        }
        // 同一榜单可能出现在多个分组
        ranks.distinctBy { it.rawRankId }
    }

    suspend fun getRankTracks(
        rank: UnifiedRank,
        page: Int = 1,
        pageSize: Int = 30
    ): Result<UnifiedRankTracksPage> = runCatchingCancellable {
        val topId = rank.rawRankId.takeIf { it > 0L } ?: rank.id.toLongOrNull()
            ?: throw IllegalArgumentException("无效 QQ 排行榜 ID: ${rank.id}")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safeSize
        val response = cgiClient.executeCgi(
            module = "musicToplist.ToplistInfoServer",
            method = "GetDetail",
            param = buildJsonObject {
                put("topId", topId)
                put("offset", offset)
                put("num", safeSize)
                put("period", "")
            }
        )
        val infoObj = response.data["data"] as? JsonObject
        val totalNum = infoObj?.qqSafeInt("totalNum") ?: 0
        val rawSongList = (response.data["songInfoList"] as? JsonArray).orEmpty()
        val tracks = rawSongList.mapNotNull { elem ->
            (elem as? JsonObject)?.let(QqTrackMapper::toUnifiedTrack)
        }
        val resolvedRank = if (infoObj != null) {
            val infoTitle = infoObj.qqSafeString("title").ifBlank { rank.name }
            parseRankInfo(infoObj, topId, infoTitle, rank.topSongs).let { parsed ->
                parsed.copy(
                    coverUrl = parsed.coverUrl.ifBlank { rank.coverUrl },
                    updateFrequency = parsed.updateFrequency.ifBlank { rank.updateFrequency },
                    intro = parsed.intro.ifBlank { rank.intro }
                )
            }
        } else {
            rank
        }
        UnifiedRankTracksPage(
            rank = resolvedRank,
            tracks = tracks,
            totalCount = totalNum.takeIf { it > 0 } ?: (offset + rawSongList.size),
            page = safePage,
            hasMore = rawSongList.isNotEmpty() && offset + rawSongList.size < totalNum
        )
    }

    private fun parseRankInfo(
        obj: JsonObject,
        topId: Long,
        title: String,
        topSongs: List<String>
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
            intro = intro
        )
    }

    // type: 1=内地, 2=欧美, 3=日本, 4=韩国, 5=最新, 6=港台
    suspend fun getNewSongs(type: Int = DEFAULT_NEW_SONG_TYPE): Result<List<UnifiedTrack>> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "newsong.NewSongServer",
            method = "get_new_song_info",
            param = buildJsonObject {
                put("type", type)
            }
        )
        extractSongList(response.data)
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
            description = base?.description,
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
        private val HTML_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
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
