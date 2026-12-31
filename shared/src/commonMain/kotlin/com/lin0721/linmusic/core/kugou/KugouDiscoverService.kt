package com.lin0721.linmusic.core.kugou

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioGroup
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.platform.repository.UnifiedSceneTag
import com.lin0721.linmusic.core.platform.repository.cleanRankIntro
import com.lin0721.linmusic.core.platform.repository.pickDistinctCovers
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

// 酷狗发现页、每日推荐、私人 FM、推荐歌单广场与排行榜原生服务
class KugouDiscoverService(
    private val config: KugouConfig,
    private val deviceStore: KugouDeviceStore,
    private val gatewayClient: KugouGatewayClient,
    private val userPreferences: UserPreferences,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    // module/everyday_recommend.js
    suspend fun getDailyRecommendSongs(
        platform: String = "ios"
    ): Result<KugouDailyRecommendResult> = runCatchingCancellable {
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/everyday_song_recommend",
                params = mapOf("platform" to platform),
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to "everydayrec.service.kugou.com")
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗每日推荐失败")

        val dataObj = response.bodyJson?.get("data")?.jsonObjectOrNull()
        val rawItems = extractArray(dataObj, response.bodyJson, "song_list", "songs", "info", "list")
        val tracks = rawItems.mapNotNull { elem ->
            elem.jsonObjectOrNull()?.let(::parseDailyRecommendTrackItem)
        }
        KugouDailyRecommendResult(
            date = dataObj?.string("date").orEmpty(),
            songCount = dataObj?.int("song_count", tracks.size)?.takeIf { it > 0 } ?: tracks.size,
            tracks = tracks
        )
    }

    // module/personal_fm.js
    suspend fun getPersonalFm(
        action: String = "play",
        mode: String = "normal",
        songPoolId: Long = 0L,
        remainSongCnt: Int = 0,
        isOverplay: Boolean = false,
        platform: String = "ios",
        hash: String? = null,
        songId: Long? = null,
        playTime: Long? = null,
        curMark: String? = null
    ): Result<KugouPersonalFmResult> = runCatchingCancellable {
        config.ensureModeSynced()
        val device = deviceStore.getOrCreateDeviceIdentity()
        val activeAccount = userPreferences.activeAccountOf(MusicPlatform.KUGOU).first()
        val session = optionalKugouSession(userPreferences)
        val vipType = activeAccount?.credentials?.get("vip_type")?.toIntOrNull() ?: 0
        val dateTimeMs = nowMs()

        val dataObj = buildJsonObject {
            put("appid", config.effectiveAppId())
            put("clienttime", dateTimeMs)
            put("mid", device.mid)
            put("action", action)
            put("recommend_source_locked", 0)
            put("song_pool_id", songPoolId)
            put("callerid", 0)
            put("m_type", 1)
            put("platform", platform)
            put("area_code", 1)
            put("remain_songcnt", remainSongCnt)
            put("clientver", config.effectiveClientVer())
            put("is_overplay", if (isOverplay) 1 else 0)
            put("mode", mode)
            put("fakem", "ca981cfc583a4c37f28d2d49000013c16a0a")
            put("key", KugouSigner.signParamsKey(dateTimeMs.toString(), mode = config.mode))
            if (session != null && session.userIdLong > 0L) {
                put("userid", session.userIdLong)
                put("kguid", session.userIdLong)
            }
            if (session != null && session.token.isNotBlank()) {
                put("token", session.token)
            }
            if (vipType > 0) {
                put("vip_type", vipType)
            }
            if (!hash.isNullOrBlank()) put("hash", hash.trim().lowercase())
            if (songId != null && songId > 0L) put("songid", songId)
            if (playTime != null && playTime >= 0L) put("playtime", playTime)
            if (!curMark.isNullOrBlank()) put("cur_mark", curMark)
        }

        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/v2/personal_recommend",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to "persnfm.service.kugou.com")
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗私人 FM 失败")

        val dataNode = response.bodyJson?.get("data")
        val dataObjResp = dataNode?.jsonObjectOrNull()
        val rawItems = when (dataNode) {
            is JsonArray -> dataNode
            is JsonObject -> extractArray(dataNode, response.bodyJson, "song_list", "list", "info", "songs")
            else -> extractArray(null, response.bodyJson, "song_list", "list", "info", "songs")
        }
        val tracks = rawItems.mapNotNull { elem ->
            elem.jsonObjectOrNull()?.let(::parseDiscoverTrackItem)
        }
        KugouPersonalFmResult(
            songPoolId = dataObjResp?.firstPositiveLong("song_pool_id", "songPoolId") ?: songPoolId,
            curMark = dataObjResp?.firstNonBlank("cur_mark", "curMark").orEmpty(),
            tracks = tracks
        )
    }

    // module/top_playlist.js
    suspend fun getRecommendedPlaylists(
        categoryId: Int = 0,
        moduleId: Int = 1,
        page: Int = 1,
        pageSize: Int = 30,
        sort: Int = 1,
        withTag: Int = 1,
        withSong: Int = 1
    ): Result<KugouRecommendedPlaylistsPage> = runCatchingCancellable {
        config.ensureModeSynced()
        val device = deviceStore.getOrCreateDeviceIdentity()
        val session = optionalKugouSession(userPreferences)
        val safePage = page.coerceAtLeast(1)
        val sec = nowMs() / 1000L

        val dataObj = buildJsonObject {
            put("appid", config.effectiveAppId())
            put("mid", device.mid)
            put("clientver", config.effectiveClientVer())
            put("platform", "android")
            put("clienttime", sec)
            put("userid", session?.userIdLong ?: 0L)
            put("module_id", moduleId)
            put("page", safePage)
            put("pagesize", pageSize)
            put("key", KugouSigner.signParamsKey(sec.toString(), mode = config.mode))
            put(
                "special_recommend",
                buildJsonObject {
                    put("withtag", withTag)
                    put("withsong", withSong)
                    put("sort", sort)
                    put("ugc", 1)
                    put("is_selected", 0)
                    put("withrecommend", 1)
                    put("area_code", 1)
                    put("categoryid", categoryId)
                }
            )
            put("req_multi", 1)
            put("retrun_min", 5)
            put("return_special_falg", 1)
        }

        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/v2/special_recommend",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to "specialrec.service.kugou.com")
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗推荐歌单广场失败")
        parseRecommendedPlaylistsPage(response.bodyJson, safePage)
    }

    // 没有批量接口，逐个分类取 3 张供去重
    suspend fun getCategoryCovers(categoryIds: List<Int>): Result<Map<Int, String>> = runCatchingCancellable {
        val semaphore = Semaphore(4)
        val candidates = coroutineScope {
            categoryIds.distinct().map { catId ->
                async {
                    semaphore.withPermit {
                        val covers = getRecommendedPlaylists(
                            categoryId = catId,
                            page = 1,
                            pageSize = 3,
                            sort = 3,
                            withTag = 0,
                            withSong = 0
                        ).getOrNull()?.playlists.orEmpty().map { it.coverUrl }.filter { it.isNotBlank() }
                        catId to covers
                    }
                }
            }.awaitAll().toMap()
        }
        pickDistinctCovers(candidates)
    }

    // module/playlist_tags.js
    suspend fun getPlaylistTags(): Result<List<KugouPlaylistTagDto>> = runCatchingCancellable {
        val bodyObj = buildJsonObject {
            put("tag_type", "collection")
            put("tag_id", 0)
            put("source", 3)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/pubsongs/v1/get_tags_by_type",
                data = bodyObj,
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗歌单分类失败")
        parsePlaylistTags(response.bodyJson)
    }

    // module/artist_follow_newsongs.js
    suspend fun getFollowNewAlbums(
        lastAlbumId: Long = 0L,
        pageSize: Int = 30
    ): Result<KugouFollowNewAlbumsPage> = runCatchingCancellable {
        requireActiveKugouSession(userPreferences)
        val safeLastAlbumId = lastAlbumId.coerceAtLeast(0L)
        val safePageSize = pageSize.coerceAtLeast(1)

        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/feed/v1/follow/newsong_album_list",
                params = mapOf(
                    "last_album_id" to safeLastAlbumId,
                    "page_size" to safePageSize,
                    "opt_sort" to 1
                ),
                data = buildJsonObject {
                    put("last_album_id", safeLastAlbumId)
                },
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗关注歌手新发失败")
        if (response.statusOrNull != 1) {
            val msg = response.bodyJson?.firstNonBlank("error", "errmsg", "msg").orEmpty()
            throw AppError.BizError(response.status, msg.ifBlank { "获取酷狗关注歌手新发失败" })
        }
        parseFollowNewAlbums(response.bodyJson, safePageSize)
    }

    // module/rank_list.js
    suspend fun getRankList(withSong: Int = 1): Result<List<KugouRankDto>> = runCatchingCancellable {
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "GET",
                url = "/ocean/v6/rank/list",
                params = mapOf(
                    "plat" to 2,
                    "withsong" to withSong,
                    "parentid" to 0
                ),
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗排行榜列表失败")
        parseRankList(response.bodyJson)
    }

    suspend fun getRankPeriods(rankId: Long): Result<List<UnifiedRankPeriod>> = runCatchingCancellable {
        require(rankId > 0L) { "无效酷狗排行榜 rankId: $rankId" }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "GET",
                url = "/ocean/v6/rank/vol",
                params = mapOf(
                    "rank_cid" to 0,
                    "rankid" to rankId,
                    "ranktype" to 1,
                    "type" to 0,
                    "plat" to 2
                ),
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗榜单往期失败")
        parseRankPeriods(response.bodyJson?.get("data")?.jsonObjectOrNull())
    }

    internal fun parseRankPeriods(dataObj: JsonObject?): List<UnifiedRankPeriod> {
        val infoArr = dataObj?.get("info")?.jsonArrayOrNull() ?: return emptyList()
        val periods = ArrayList<UnifiedRankPeriod>()
        for (yearElem in infoArr) {
            val yearObj = yearElem.jsonObjectOrNull() ?: continue
            val vols = yearObj["vols"]?.jsonArrayOrNull() ?: continue
            for (volElem in vols) {
                val vol = volElem.jsonObjectOrNull() ?: continue
                val volId = vol.long("volid").takeIf { it > 0L } ?: continue
                val volTime = vol.string("voltime").trim()
                val date = if (volTime.length >= 10 && volTime[4] == '-' && volTime[7] == '-') {
                    volTime.substring(0, 10)
                } else {
                    ""
                }
                val volName = vol.firstNonBlank("volname", "voltitle")
                val issue = Regex("""(\d+)\s*期""").find(volName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                periods.add(UnifiedRankPeriod(id = volId.toString(), date = date, issue = issue))
                if (periods.size >= 30) return periods
            }
        }
        return periods
    }

    suspend fun getRankInfo(rankId: Long, rankCid: Long = 0L): Result<KugouRankInfoDto> = runCatchingCancellable {
        require(rankId > 0L) { "无效酷狗排行榜 rankId: $rankId" }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "GET",
                url = "/ocean/v6/rank/info",
                params = mapOf(
                    "rank_cid" to rankCid.coerceAtLeast(0L),
                    "rankid" to rankId,
                    "with_album_img" to 1,
                    "zone" to ""
                ),
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗榜单信息失败")
        parseRankInfo(rankId, response.bodyJson?.get("data")?.jsonObjectOrNull())
    }

    internal fun parseRankInfo(rankId: Long, dataObj: JsonObject?): KugouRankInfoDto {
        val respObj = dataObj?.get("extra")?.jsonObjectOrNull()?.get("resp")?.jsonObjectOrNull()
        val updateNote = respObj?.get("rank_tag")?.jsonArrayOrNull()
            ?.firstOrNull()?.jsonObjectOrNull()?.string("desc").orEmpty().trim()
        return KugouRankInfoDto(
            rankId = rankId,
            name = dataObj?.string("rankname").orEmpty().trim(),
            intro = cleanRankIntro(dataObj?.string("intro").orEmpty()),
            coverUrl = normalizeKugouCoverUrl(dataObj?.string("album_img_9").orEmpty()),
            updateNote = updateNote,
            allTotal = respObj?.int("all_total", -1) ?: -1,
            recentYearTotal = respObj?.int("recent_year_total", -1) ?: -1,
            newTotal = respObj?.int("new_total", -1) ?: -1
        )
    }

    // module/rank_audio.js
    suspend fun getRankTracks(
        rankId: Long,
        rankCid: Long = 0L,
        page: Int = 1,
        pageSize: Int = 30,
        type: Int = 1
    ): Result<KugouRankTracksPage> = runCatchingCancellable {
        require(rankId > 0L) { "无效酷狗排行榜 rankId: $rankId" }
        val safePage = page.coerceAtLeast(1)
        val dataObj = buildJsonObject {
            put("show_portrait_mv", 1)
            put("show_type_total", 1)
            put("filter_original_remarks", 1)
            put("area_code", 1)
            put("pagesize", pageSize)
            put("rank_cid", rankCid)
            put("type", type)
            put("page", safePage)
            put("rank_id", rankId)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/openapi/kmr/v2/rank/audio",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("kg-tid" to "369")
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗排行榜曲目失败")
        parseRankTracksPage(rankId, rankCid, safePage, pageSize, response.bodyJson)
    }

    internal fun parseRankTracksPage(
        rankId: Long,
        rankCid: Long,
        safePage: Int,
        pageSize: Int,
        bodyJson: JsonObject?
    ): KugouRankTracksPage {
        val dataObjResp = bodyJson?.get("data")?.jsonObjectOrNull()
        val rawItems = extractArray(dataObjResp, bodyJson, "songlist", "info", "songs", "list")
        val tracks = ArrayList<KugouTrackItemDto>(rawItems.size)
        val entryMeta = LinkedHashMap<String, KugouRankEntryMeta>(rawItems.size)
        for (elem in rawItems) {
            val obj = elem.jsonObjectOrNull() ?: continue
            val track = parseDiscoverTrackItem(obj) ?: continue
            tracks.add(track)
            val business = obj["business"]?.jsonObjectOrNull()
            if (business != null) {
                entryMeta[track.hash] = KugouRankEntryMeta(
                    originalIndex = business.int("original_index"),
                    lastOriginalIndex = business.int("last_original_index"),
                    rankCount = business.int("rank_count")
                )
            }
        }
        val totalCount = dataObjResp?.int("total")
            ?.takeIf { it > 0 }
            ?: dataObjResp?.int("count")?.takeIf { it > 0 }
            ?: tracks.size
        val hasMore = rawItems.isNotEmpty() && (safePage * pageSize < totalCount || rawItems.size >= pageSize)

        return KugouRankTracksPage(
            rankId = rankId,
            rankCid = rankCid,
            tracks = tracks,
            totalCount = totalCount,
            page = safePage,
            hasMore = hasMore,
            entryMeta = entryMeta
        )
    }

    // KuGouMusicApi/module/top_song.js
    suspend fun getNewSongs(
        rankId: Long = 21608L,
        page: Int = 1,
        pageSize: Int = 30
    ): Result<List<KugouTrackItemDto>> = runCatchingCancellable {
        val session = optionalKugouSession(userPreferences)
        val dataObj = buildJsonObject {
            put("rank_id", rankId)
            put("userid", session?.userIdLong ?: 0L)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceAtLeast(1))
            put("tags", buildJsonArray {})
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/musicadservice/container/v1/newsong_publish",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗新歌速递失败")
        val rawItems = response.bodyJson?.get("data")?.jsonArrayOrNull() ?: emptyList()
        rawItems.mapNotNull { elem ->
            val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
            parseDiscoverTrackItem(obj)?.copy(
                publishDate = obj.firstNonBlank("publish_date", "publishtime").take(DATE_LENGTH)
            )
        }
    }

    // KuGouMusicApi/module/top_album.js
    suspend fun getNewAlbums(
        page: Int = 1,
        pageSize: Int = 30
    ): Result<List<KugouNewAlbumDto>> = runCatchingCancellable {
        val session = optionalKugouSession(userPreferences)
        val dataObj = buildJsonObject {
            put("apiver", KugouConfig.APIVER)
            put("token", session?.token.orEmpty())
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceAtLeast(1))
            put("withpriv", 1)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/musicadservice/v1/mobile_newalbum_sp",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗新碟上架失败")
        parseNewAlbums(response.bodyJson)
    }

    // KuGouMusicApi/module/everyday_style_recommend.js
    suspend fun getStyleRecommend(
        tagIds: String = ""
    ): Result<KugouStyleRecommendResult> = runCatchingCancellable {
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/everydayrec.service/everyday_style_recommend",
                params = mapOf("tagids" to tagIds),
                data = buildJsonObject {},
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗风格推荐失败")
        val dataObj = response.bodyJson?.get("data")?.jsonObjectOrNull()
        val rawItems = extractArray(dataObj, response.bodyJson, "song_list", "songs", "list")
        val tracks = rawItems.mapNotNull { elem ->
            elem.jsonObjectOrNull()?.let(::parseDiscoverTrackItem)
        }
        KugouStyleRecommendResult(
            title = dataObj?.string("title").orEmpty(),
            tagId = dataObj?.firstNonBlank("tagids", "tag_id").orEmpty(),
            tagGroups = parseStyleTagGroups(dataObj),
            tracks = tracks
        )
    }

    suspend fun getScenes(): Result<List<UnifiedScene>> = runCatchingCancellable {
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "GET",
                url = "/scene/v1/scene/list",
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗场景列表失败")
        parseScenes(response.bodyJson)
    }

    suspend fun getSceneTracks(
        sceneId: Long,
        moduleId: Long,
        tagId: Long,
        page: Int = 1,
        pageSize: Int = 30
    ): Result<List<KugouTrackItemDto>> = runCatchingCancellable {
        config.ensureModeSynced()
        val session = optionalKugouSession(userPreferences)
        val dataObj = buildJsonObject {
            put("appid", config.effectiveAppId())
            put("clientver", config.effectiveClientVer())
            put("token", session?.token.orEmpty())
            put("userid", session?.userIdLong ?: 0L)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/scene/v1/scene/audio_list",
                params = mapOf(
                    "scene_id" to sceneId,
                    "module_id" to moduleId,
                    "tag" to tagId,
                    "page" to page.coerceAtLeast(1),
                    "page_size" to pageSize.coerceAtLeast(1)
                ),
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗场景歌曲失败")
        val dataNode = response.bodyJson?.get("data")?.jsonObjectOrNull()
        val rawItems = extractArray(dataNode, response.bodyJson, "list", "song_list", "songs")
        rawItems.mapNotNull { elem -> elem.jsonObjectOrNull()?.let(::parseDiscoverTrackItem) }
    }

    suspend fun getRecommendedRadios(): Result<List<UnifiedRadioStation>> = runCatchingCancellable {
        config.ensureModeSynced()
        val device = deviceStore.getOrCreateDeviceIdentity()
        val session = optionalKugouSession(userPreferences)
        val clientTime = nowMs()
        val dataObj = buildJsonObject {
            put("appid", config.effectiveAppId())
            put("clientver", config.effectiveClientVer())
            put("clienttime", clientTime)
            put("mid", device.mid)
            put("key", KugouSigner.signParamsKey(clientTime.toString(), mode = config.mode))
            put("rcmdsongcount", 1)
            put("level", 0)
            put("area_code", 1)
            put("get_tracker", 1)
            put("uid", session?.userIdLong ?: 0L)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/v1/rcmd_list",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to FM_ROUTER)
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗推荐电台失败")
        parseRadioStations(response.bodyJson?.get("data")?.jsonArrayOrNull())
    }

    suspend fun getRadioCategories(): Result<List<UnifiedRadioGroup>> = runCatchingCancellable {
        config.ensureModeSynced()
        val device = deviceStore.getOrCreateDeviceIdentity()
        val session = optionalKugouSession(userPreferences)
        val clientTime = nowMs()
        val uid = session?.userIdLong ?: 0L
        val dataObj = buildJsonObject {
            put("kguid", uid)
            put("clienttime", clientTime)
            put("mid", device.mid)
            put("platform", "android")
            put("clientver", config.effectiveClientVer())
            put("uid", uid)
            put("get_tracker", 1)
            put("key", KugouSigner.signParamsKey(clientTime.toString(), mode = config.mode))
            put("appid", config.effectiveAppId())
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/v1/class_fm_song",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to FM_ROUTER)
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗分类电台失败")
        parseRadioCategories(response.bodyJson)
    }

    suspend fun getRadioTracks(
        fmId: Long,
        fmType: Int,
        offset: Int = -1,
        size: Int = 20
    ): Result<Pair<List<KugouTrackItemDto>, Int>> = runCatchingCancellable {
        config.ensureModeSynced()
        val device = deviceStore.getOrCreateDeviceIdentity()
        val session = optionalKugouSession(userPreferences)
        val clientTime = nowMs()
        val dataObj = buildJsonObject {
            put("appid", config.effectiveAppId())
            put("area_code", 1)
            put("clienttime", clientTime)
            put("clientver", config.effectiveClientVer())
            put(
                "data",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("fmid", fmId)
                            put("fmtype", fmType)
                            put("offset", offset)
                            put("size", size.coerceAtLeast(1))
                            put("singername", "")
                        }
                    )
                }
            )
            put("get_tracker", 1)
            put("key", KugouSigner.signParamsKey(clientTime.toString(), mode = config.mode))
            put("mid", device.mid)
            put("uid", session?.userIdLong ?: 0L)
        }
        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "POST",
                url = "/v1/app_song_list_offset",
                data = dataObj,
                encryptType = KugouEncryptType.ANDROID,
                headers = mapOf("x-router" to FM_ROUTER)
            )
        )
        ensureDiscoverBizSuccess(response, "获取酷狗电台歌曲失败")
        parseRadioTracks(response.bodyJson)
    }

    private fun ensureDiscoverBizSuccess(response: KugouRawResponse, fallbackMessage: String) {
        ensureKugouBizSuccess(response, fallbackMessage)
        val errCode = response.bodyJson?.int("errcode", 0) ?: 0
        if (errCode != 0) {
            val msg = response.bodyJson?.firstNonBlank("errmsg", "error", "error_msg", "msg").orEmpty()
            throw AppError.BizError(errCode, msg.ifBlank { fallbackMessage })
        }
    }

    private fun extractArray(primary: JsonObject?, root: JsonObject?, vararg keys: String): List<JsonElement> {
        for (key in keys) {
            primary?.get(key)?.jsonArrayOrNull()?.let { return it }
        }
        for (key in keys) {
            root?.get(key)?.jsonArrayOrNull()?.let { return it }
        }
        return emptyList()
    }

    companion object {
        private const val DATE_LENGTH = 10
        private const val FM_ROUTER = "fm.service.kugou.com"

        internal fun parseScenes(root: JsonObject?): List<UnifiedScene> {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: root
            val rawList = dataObj?.get("list")?.jsonArrayOrNull() ?: return emptyList()
            return rawList.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val sceneId = obj.firstPositiveLong("scene_id")
                val title = obj.firstNonBlank("title")
                if (sceneId <= 0L || title.isEmpty()) return@mapNotNull null
                val musicTag = obj["music_tag"]?.jsonObjectOrNull()
                val moduleId = musicTag?.firstPositiveLong("module_id") ?: 0L
                val tags = musicTag?.get("module_extra")?.jsonArrayOrNull().orEmpty().mapNotNull { tagElem ->
                    val tagObj = tagElem.jsonObjectOrNull() ?: return@mapNotNull null
                    val tagId = tagObj.firstPositiveLong("tag_id")
                    val tagName = tagObj.firstNonBlank("tag_name")
                    if (tagId <= 0L || tagName.isEmpty()) return@mapNotNull null
                    UnifiedSceneTag(
                        id = tagId,
                        name = tagName,
                        coverUrl = normalizeKugouCoverUrl(tagObj.firstNonBlank("pic"))
                    )
                }
                // 没有标签就取不到歌
                if (tags.isEmpty()) return@mapNotNull null
                // pic 是四周留白的图标，bg_pic 才是照片
                val coverUrl = normalizeKugouCoverUrl(
                    obj.firstNonBlank("bg_pic", "pic")
                )
                val extra = obj["extra"]?.jsonObjectOrNull()
                UnifiedScene(
                    platform = MusicPlatform.KUGOU,
                    id = sceneId,
                    moduleId = moduleId,
                    name = title,
                    subtitle = obj.firstNonBlank("label"),
                    coverUrl = coverUrl,
                    color = parseHexColorArgb(obj.firstNonBlank("color")),
                    songCount = extra?.int("song_count", 0) ?: 0,
                    tags = tags
                )
            }
        }

        private fun parseHexColorArgb(raw: String): Long? {
            val hex = raw.trim().removePrefix("#")
            return when (hex.length) {
                6 -> hex.toLongOrNull(16)?.or(0xFF000000L)
                8 -> hex.toLongOrNull(16)
                else -> null
            }
        }

        internal fun parseRadioStations(arr: JsonArray?): List<UnifiedRadioStation> {
            if (arr == null) return emptyList()
            return arr.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val id = obj.firstNonBlank("fmid")
                val name = obj.firstNonBlank("fmname")
                if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                UnifiedRadioStation(
                    platform = MusicPlatform.KUGOU,
                    id = id,
                    type = obj.int("fmtype", 0),
                    name = name,
                    coverUrl = normalizeKugouCoverUrl(obj.firstNonBlank("imgurl", "banner")),
                    description = obj.firstNonBlank("description")
                )
            }
        }

        internal fun parseRadioCategories(root: JsonObject?): List<UnifiedRadioGroup> {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: return emptyList()
            val classList = dataObj["class_list"]?.jsonArrayOrNull() ?: return emptyList()
            return classList.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val className = obj.firstNonBlank("classname")
                val stations = parseRadioStations(obj["fmlist"]?.jsonArrayOrNull())
                if (className.isEmpty() || stations.isEmpty()) return@mapNotNull null
                UnifiedRadioGroup(name = className, stations = stations)
            }
        }

        internal fun parseRadioTracks(root: JsonObject?): Pair<List<KugouTrackItemDto>, Int> {
            val firstGroup = root?.get("data")?.jsonArrayOrNull()?.firstOrNull()?.jsonObjectOrNull()
                ?: return emptyList<KugouTrackItemDto>() to -1
            val nextOffset = firstGroup.int("offset", -1)
            val tracks = firstGroup["songs"]?.jsonArrayOrNull().orEmpty().mapNotNull { elem ->
                elem.jsonObjectOrNull()?.let(::parseDiscoverTrackItem)
            }
            return tracks to nextOffset
        }

        // 解析推荐歌单广场响应（shared/src/desktopTest/resources/kugou/top_playlist.json）
        internal fun parseRecommendedPlaylistsPage(
            root: JsonObject?,
            page: Int = 1
        ): KugouRecommendedPlaylistsPage {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: root
            val rawList = dataObj?.get("special_list")?.jsonArrayOrNull()
                ?: dataObj?.get("info")?.jsonArrayOrNull()
                ?: dataObj?.get("list")?.jsonArrayOrNull()
                ?: emptyList()
            val playlists = rawList.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val specialId = obj.firstPositiveLong("specialid", "special_id", "listid")
                val gid = obj.firstNonBlank("global_collection_id", "globalCollectionId")
                val name = obj.firstNonBlank("specialname", "name")
                if (name.isBlank() && gid.isBlank() && specialId <= 0L) return@mapNotNull null
                val tags = obj["tags"]?.jsonArrayOrNull()?.mapNotNull { tagElem ->
                    tagElem.jsonObjectOrNull()?.firstNonBlank("tag_name", "name")?.takeIf { it.isNotBlank() }
                        ?: (tagElem as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                }.orEmpty()
                KugouSpecialPlaylistDto(
                    specialId = specialId,
                    globalCollectionId = gid,
                    name = name,
                    coverUrl = normalizeKugouCoverUrl(obj.firstNonBlank("imgurl", "flexible_cover", "pic", "cover")),
                    intro = obj.firstNonBlank("intro", "description"),
                    playCount = obj.firstPositiveLong("play_count", "playcount"),
                    collectCount = obj.firstPositiveLong("collectcount", "collect_count"),
                    creatorUid = obj.firstPositiveLong("suid", "userid", "uid"),
                    creatorNickname = obj.firstNonBlank("nickname", "username"),
                    creatorAvatarUrl = normalizeKugouCoverUrl(obj.firstNonBlank("pic", "user_avatar", "avatar")),
                    tags = tags
                )
            }
            val hasNextInt = dataObj?.int("has_next", -1) ?: -1
            val hasMore = when {
                hasNextInt >= 0 -> hasNextInt == 1
                else -> playlists.isNotEmpty()
            }
            return KugouRecommendedPlaylistsPage(
                playlists = playlists,
                page = page,
                hasMore = hasMore
            )
        }

        // 解析排行榜列表响应（shared/src/desktopTest/resources/kugou/rank_list.json）
        internal fun parseRankList(root: JsonObject?): List<KugouRankDto> {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: root
            val rawList = dataObj?.get("info")?.jsonArrayOrNull()
                ?: dataObj?.get("list")?.jsonArrayOrNull()
                ?: emptyList()
            return rawList.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val rankId = obj.firstPositiveLong("rankid", "rank_id", "id")
                val name = obj.firstNonBlank("rankname", "name")
                if (rankId <= 0L || name.isBlank()) return@mapNotNull null
                val topSongs = obj["songinfo"]?.jsonArrayOrNull()?.mapNotNull { songElem ->
                    val sObj = songElem.jsonObjectOrNull() ?: return@mapNotNull null
                    val rawSongName = sObj.firstNonBlank("songname", "name")
                    val rawAuthor = sObj.firstNonBlank("author", "singername")
                    when {
                        rawSongName.contains(" - ") -> rawSongName
                        rawSongName.isNotBlank() && rawAuthor.isNotBlank() -> "$rawSongName - $rawAuthor"
                        rawSongName.isNotBlank() -> rawSongName
                        else -> null
                    }
                }.orEmpty()
                val topTracks = obj["songinfo"]?.jsonArrayOrNull()?.mapNotNull { songElem ->
                    val sObj = songElem.jsonObjectOrNull() ?: return@mapNotNull null
                    val (name, artist) = resolveKugouTitleAndSinger(
                        title = sObj.firstNonBlank("songname", "name"),
                        singer = sObj.firstNonBlank("author", "singername"),
                        filename = ""
                    )
                    if (name.isBlank()) null else KugouRankSongDto(name = name, artist = artist)
                }.orEmpty()
                KugouRankDto(
                    rankId = rankId,
                    rankCid = obj.firstPositiveLong("rank_cid", "rankCid"),
                    name = name,
                    coverUrl = normalizeKugouCoverUrl(
                        obj.firstNonBlank("imgurl", "album_img_9", "img_cover", "img_9", "banner7url")
                    ),
                    intro = obj.firstNonBlank("intro", "description"),
                    updateFrequency = obj.firstNonBlank("update_frequency", "updateFrequency"),
                    playTimes = obj.firstPositiveLong("play_times", "playTimes"),
                    classify = obj.int("classify", 0),
                    topSongs = topSongs,
                    topTracks = topTracks
                )
            }
        }

        internal fun parseDailyRecommendTrackItem(rawObj: JsonObject): KugouTrackItemDto? {
            val base = parseDiscoverTrackItem(rawObj) ?: return null
            val rankLabel = rawObj.firstNonBlank("rank_label").takeIf { it.isNotEmpty() }
            val subCopy = rawObj.firstNonBlank("rec_sub_copy_write").takeIf { it.isNotEmpty() }
            val (reason, subReason) = when {
                rankLabel != null && subCopy != null -> rankLabel to subCopy
                rankLabel != null -> rankLabel to null
                subCopy != null -> subCopy to null
                else -> null to null
            }
            return base.copy(reason = reason, subReason = subReason)
        }

        internal fun parseStyleTagGroups(dataObj: JsonObject?): List<KugouStyleTagGroupDto> {
            val rawGroups = dataObj?.get("tag_info")?.jsonArrayOrNull() ?: return emptyList()
            return rawGroups.mapNotNull { groupElem ->
                val groupObj = groupElem.jsonObjectOrNull() ?: return@mapNotNull null
                val groupName = unescapeHtmlEntities(groupObj.firstNonBlank("name"))
                val tags = groupObj["child"]?.jsonArrayOrNull().orEmpty().mapNotNull { childElem ->
                    val childObj = childElem.jsonObjectOrNull() ?: return@mapNotNull null
                    val id = childObj.firstNonBlank("id")
                    val name = unescapeHtmlEntities(childObj.firstNonBlank("name"))
                    if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                    KugouStyleTagDto(id = id, name = name)
                }
                if (groupName.isEmpty() || tags.isEmpty()) return@mapNotNull null
                KugouStyleTagGroupDto(name = groupName, tags = tags)
            }
        }

        internal fun parseDiscoverTrackItem(rawObj: JsonObject): KugouTrackItemDto? {
            val obj = rawObj["song_info"]?.jsonObjectOrNull() ?: rawObj
            parseKugouTrackItem(obj)?.let { return it }

            val audioInfo = obj["audio_info"]?.jsonObjectOrNull()
            val transParam = obj["trans_param"]?.jsonObjectOrNull()
            val albumInfo = obj["album_info"]?.jsonObjectOrNull()

            // 首页刷歌与部分新接口返回 hash_128 / hash_320 / hash_flac
            val hash = listOf(
                obj.string("hash"),
                obj.string("hash_128"),
                obj.string("hash_320"),
                obj.string("hash_flac"),
                audioInfo?.string("hash").orEmpty(),
                audioInfo?.string("hash_128").orEmpty()
            ).firstOrNull { it.isNotBlank() }?.trim()?.lowercase() ?: return null

            val rawName = obj.firstNonBlank("songname", "song_name", "audio_name", "ori_audio_name", "name", "SongName", "filename")
            val rawSinger = obj.firstNonBlank("author_name", "singername", "author", "SingerName")
            val (resolvedName, resolvedSinger) = resolveKugouTitleAndSinger(
                title = stripKugouEmTags(rawName),
                singer = stripKugouEmTags(rawSinger),
                filename = stripKugouEmTags(obj.string("filename"))
            )

            val singers = buildList {
                val singersArr = obj["singers"]?.jsonArrayOrNull() ?: obj["authors"]?.jsonArrayOrNull()
                singersArr?.forEach { elem ->
                    val sObj = elem.jsonObjectOrNull() ?: return@forEach
                    val sName = stripKugouEmTags(sObj.firstNonBlank("name", "author_name"))
                    if (sName.isNotBlank()) {
                        add(
                            KugouTrackArtistDto(
                                id = sObj.firstNonBlank("id", "author_id"),
                                name = sName,
                                avatarUrl = normalizeKugouCoverUrl(sObj.firstNonBlank("avatar", "sizable_avatar"))
                            )
                        )
                    }
                }
                if (isEmpty() && resolvedSinger.isNotBlank()) {
                    resolvedSinger.split("、", "/", ",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        add(KugouTrackArtistDto(name = it))
                    }
                }
            }

            val albumId = obj.firstNonBlank("album_id", "ori_album_id", "AlbumID")
                .ifBlank { albumInfo?.firstNonBlank("album_id").orEmpty() }
            val albumName = stripKugouEmTags(
                obj.firstNonBlank("album_name", "albumname", "AlbumName")
                    .ifBlank { albumInfo?.firstNonBlank("album_name").orEmpty() }
            )
            val albumAudioId = obj.firstPositiveLong("album_audio_id", "AlbumAudioID")
                .takeIf { it > 0L } ?: audioInfo?.firstPositiveLong("album_audio_id") ?: 0L
            val mixSongId = obj.firstPositiveLong("mixsongid", "MixSongID", "audio_id", "songid", "id")
                .takeIf { it > 0L } ?: audioInfo?.firstPositiveLong("mixsongid", "audio_id") ?: 0L
            val rawDur = obj.firstPositiveLong(
                "timelen", "duration", "time_length", "timelength",
                "timelength_128", "timelength_320", "timelength_flac", "time"
            ).takeIf { it > 0L } ?: audioInfo?.firstPositiveLong("timelength", "duration", "duration_128", "duration_320", "duration_flac") ?: 0L

            val coverUrl = normalizeKugouCoverUrl(
                listOf(
                    transParam?.string("union_cover").orEmpty(),
                    obj.firstNonBlank("album_cover", "cover", "pic", "image", "img", "sizable_cover", "album_sizable_cover"),
                    albumInfo?.firstNonBlank("sizable_cover", "cover").orEmpty()
                ).firstOrNull { it.isNotBlank() }
            )

            // 榜单歌曲的各音质放在 audio_info 里
            val files = listOfNotNull(obj, audioInfo)
            val maxQuality = resolveKugouMaxQualityFromObj(obj) ?: listOfNotNull(
                UnifiedAudioQuality.EXHIGH.takeIf { files.any { it.string("hash_320").isNotBlank() || it.long("filesize_320") > 0L } },
                UnifiedAudioQuality.LOSSLESS.takeIf { files.any { it.string("hash_flac").isNotBlank() || it.long("filesize_flac") > 0L } },
                UnifiedAudioQuality.HIRES.takeIf { files.any { it.string("hash_high").isNotBlank() } },
                UnifiedAudioQuality.STANDARD.takeIf { hash.isNotBlank() }
            ).maxByOrNull { it.rank }

            val privilege = obj.int("privilege", -1)
            val fee = if (privilege != 0 && obj.int("pay_type", 0) > 0) 1 else 0
            val (climaxStartMs, climaxEndMs) = parseKugouClimaxRangeMs(obj)

            return KugouTrackItemDto(
                hash = hash,
                name = resolvedName.ifBlank { hash },
                artists = singers,
                albumId = albumId,
                albumName = albumName,
                albumAudioId = albumAudioId,
                mixSongId = mixSongId,
                durationMs = normalizeKugouDurationMs(rawDur),
                coverUrl = coverUrl,
                maxQuality = maxQuality,
                fee = fee,
                playable = obj.int("status", 1) != 0,
                climaxStartMs = climaxStartMs,
                climaxEndMs = climaxEndMs
            )
        }

        // 按华语、欧美、日、韩顺序合并新碟上架并按 albumId 去重，最多取 30 条
        internal fun parseNewAlbums(root: JsonObject?, limit: Int = 30): List<KugouNewAlbumDto> {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: return emptyList()
            val regions = listOf("chn", "eur", "jpn", "kor")
            val seen = HashSet<Long>()
            val result = mutableListOf<KugouNewAlbumDto>()
            for (region in regions) {
                val arr = dataObj[region]?.jsonArrayOrNull() ?: continue
                for (elem in arr) {
                    val obj = elem.jsonObjectOrNull() ?: continue
                    val albumId = obj.firstPositiveLong("albumid", "album_id")
                    val albumName = obj.firstNonBlank("albumname", "album_name")
                    if (albumId <= 0L || albumName.isBlank() || !seen.add(albumId)) continue
                    result += KugouNewAlbumDto(
                        albumId = albumId,
                        albumName = albumName,
                        singerName = obj.firstNonBlank("singername", "singer_name", "author_name"),
                        coverUrl = normalizeKugouCoverUrl(obj.firstNonBlank("imgurl", "img_url", "cover")),
                        publishTime = obj.firstNonBlank("publishtime", "publish_time"),
                        songCount = obj.int("songcount", 0)
                    )
                    if (result.size >= limit) return result
                }
            }
            return result
        }

        internal fun parsePlaylistTags(root: JsonObject?): List<KugouPlaylistTagDto> {
            val dataArr = root?.get("data")?.jsonArrayOrNull() ?: return emptyList()
            return dataArr.mapNotNull { elem ->
                elem.jsonObjectOrNull()?.let(::parsePlaylistTagItem)
            }.sortedBy { it.sort }
        }

        private fun parsePlaylistTagItem(obj: JsonObject): KugouPlaylistTagDto? {
            val tagId = obj.int("tag_id", 0)
            val tagName = obj.firstNonBlank("tag_name", "name")
            if (tagId <= 0 || tagName.isBlank()) return null
            val children = obj["son"]?.jsonArrayOrNull()
                ?.mapNotNull { it.jsonObjectOrNull()?.let(::parsePlaylistTagItem) }
                ?.sortedBy { it.sort }
                .orEmpty()
            return KugouPlaylistTagDto(
                tagId = tagId,
                tagName = tagName,
                sort = obj.int("sort", 0),
                children = children
            )
        }

        internal fun parseFollowNewAlbums(root: JsonObject?, pageSize: Int = 30): KugouFollowNewAlbumsPage {
            val dataObj = root?.get("data")?.jsonObjectOrNull() ?: return KugouFollowNewAlbumsPage()
            val rawList = dataObj["list"]?.jsonArrayOrNull() ?: emptyList()
            val albums = rawList.mapNotNull { elem ->
                val obj = elem.jsonObjectOrNull() ?: return@mapNotNull null
                val base = obj["base"]?.jsonObjectOrNull() ?: return@mapNotNull null
                val albumId = base.firstPositiveLong("album_id", "albumid")
                val albumName = base.firstNonBlank("album_name", "albumname")
                if (albumId <= 0L || albumName.isBlank()) return@mapNotNull null
                val authorNames = obj["authors"]?.jsonArrayOrNull().orEmpty().mapNotNull {
                    it.jsonObjectOrNull()?.get("base")?.jsonObjectOrNull()?.firstNonBlank("author_name")
                        ?.takeIf(String::isNotBlank)
                }
                val attached = obj["attached"]?.jsonObjectOrNull()
                val extra = obj["extra"]?.jsonObjectOrNull()
                KugouFollowNewAlbumDto(
                    albumId = albumId,
                    albumName = albumName,
                    authorName = base.firstNonBlank("author_name", "singername")
                        .ifBlank { authorNames.joinToString(" / ") },
                    coverUrl = normalizeKugouCoverUrl(base.firstNonBlank("cover", "imgurl")),
                    publishDate = base.firstNonBlank("publish_date", "publishtime"),
                    songCount = attached?.int("song_count", 0) ?: 0,
                    albumType = extra?.firstNonBlank("type").orEmpty()
                )
            }
            val nextLastAlbumId = dataObj.firstPositiveLong("last_album_id")
                .takeIf { it > 0L } ?: albums.lastOrNull()?.albumId ?: 0L
            return KugouFollowNewAlbumsPage(
                label = dataObj.firstNonBlank("label"),
                albums = albums,
                lastAlbumId = nextLastAlbumId,
                hasMore = rawList.size >= pageSize && nextLastAlbumId > 0L
            )
        }
    }
}
