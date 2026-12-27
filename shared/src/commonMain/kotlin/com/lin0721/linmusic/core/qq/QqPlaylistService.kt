package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val QQ_LIKED_DIRID = 201

// 名称、简介、封面、标签与可见性全部更新
private const val EDIT_MASK_ALL = 95
private const val DIR_SHOW_PRIVATE = 2

// QQ 音乐用户歌单摘要（自建 / 收藏）
data class QqUserPlaylistSummaryDto(
    val tid: Long,
    val dirId: Int = 0,
    val name: String,
    val coverUrl: String = "",
    val playCount: Long = 0L,
    val trackCount: Int = 0,
    val uin: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val description: String = "",
    val updateTimeMs: Long = 0L,
    val isLikedPlaylist: Boolean = false,
    val isCollected: Boolean = false,
    val isPrivate: Boolean = false
)

// QQ 音乐歌单详情与曲目分页结果
data class QqPlaylistDetailDto(
    val tid: Long,
    val dirId: Int = 0,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val playCount: Long = 0L,
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val creator: UnifiedCreator? = null,
    val tracks: List<UnifiedTrack> = emptyList(),
    val songTypesByMid: Map<String, Int> = emptyMap(),
    val isPrivate: Boolean = false,
    // 服务端原始条数，翻页偏移按它推进，避免过滤无效曲目后重复或漏歌
    val rawCount: Int = tracks.size
)

data class QqFavPlaylistsPageDto(
    val total: Int,
    val hasMore: Boolean,
    val playlists: List<QqUserPlaylistSummaryDto>
)

data class QqCollectedAlbumDto(
    val id: Long = 0L,
    val mid: String = "",
    val name: String,
    val coverUrl: String = "",
    val artists: List<UnifiedArtist> = emptyList(),
    val size: Int = 0,
    val subTimeMs: Long = 0L
)

data class QqFavAlbumsPageDto(
    val total: Int,
    val hasMore: Boolean,
    val albums: List<QqCollectedAlbumDto>
)

data class QqFollowSingersPageDto(
    val total: Int,
    val hasMore: Boolean,
    val singers: List<UnifiedArtist>
)

data class QqCreatePlaylistResultDto(
    val tid: Long,
    val dirId: Int,
    val name: String
)

data class QqPlaylistSongInput(
    val songId: Long,
    val songType: Int = 0
)

// QQ 音乐曲库、歌单与收藏服务（参数对照 L-1124/QQMusicApi user.py 与 songlist.py）
open class QqPlaylistService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences,
    private val renewSession: suspend (StoredAccount) -> StoredAccount? = { null }
) {
    // 续期后仍无写权限的凭据，不再反复续期
    @Volatile
    private var unrecoverableMusickey: String? = null

    // 获取用户自建歌单列表（含我喜欢 dirid=201）
    open suspend fun getCreatedPlaylists(uin: Long? = null): Result<List<QqUserPlaylistSummaryDto>> =
        runCatchingCancellable {
            val credential = activeCredential() ?: throw AppError.Unauthorized
            val targetUin = uin?.takeIf { it > 0L }?.toString() ?: credential.effectiveMusicId
            if (targetUin.isBlank()) throw AppError.Unauthorized

            val response = cgiClient.executeCgi(
                module = "music.musicasset.PlaylistBaseRead",
                method = "GetPlaylistByUin",
                param = buildJsonObject {
                    put("uin", targetUin)
                },
                credentialOverride = credential
            )
            val rawList = (response.data["v_playlist"] as? JsonArray).orEmpty()
            rawList.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                if (obj.qqSafeBool("invalid")) return@mapNotNull null
                val dirId = obj.qqSafeInt("dirId")
                val tid = obj.qqSafeLong("tid")
                if (tid <= 0L && dirId <= 0) return@mapNotNull null
                val cover = obj.qqSafeString("picUrl").ifBlank { obj.qqSafeString("albumPicUrl") }
                QqUserPlaylistSummaryDto(
                    tid = tid,
                    dirId = dirId,
                    name = obj.qqSafeString("dirName"),
                    coverUrl = cover,
                    playCount = obj.qqSafeLong("play_cnt"),
                    trackCount = obj.qqSafeInt("songNum"),
                    uin = obj.qqSafeString("uin").ifBlank { targetUin },
                    nickname = obj.qqSafeString("nick"),
                    avatarUrl = obj.qqSafeString("avatar"),
                    description = obj.qqSafeString("desc"),
                    updateTimeMs = obj.qqSafeLong("updateTime").toEpochMs(),
                    isLikedPlaylist = dirId == QQ_LIKED_DIRID,
                    isCollected = false,
                    isPrivate = obj.qqSafeInt("dirShow") == DIR_SHOW_PRIVATE
                )
            }
        }

    // 获取当前用户「我喜欢」歌单详情（dirid=201）
    open suspend fun getLikedPlaylist(
        offset: Int = 0,
        limit: Int = 50
    ): Result<QqPlaylistDetailDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        fetchPlaylistDetailInternal(
            songlistId = 0L,
            dirId = QQ_LIKED_DIRID,
            offset = offset,
            limit = limit,
            encHostUin = credential.encryptUin,
            credentialOverride = credential
        )
    }

    // 获取收藏的外部歌单分页列表
    open suspend fun getFavoritePlaylists(
        page: Int = 1,
        pageSize: Int = 20
    ): Result<QqFavPlaylistsPageDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safeSize

        val response = cgiClient.executeCgi(
            module = "music.musicasset.PlaylistFavRead",
            method = "CgiGetPlaylistFavInfo",
            param = buildJsonObject {
                put("uin", credential.encryptUin)
                put("offset", offset)
                put("size", safeSize)
            },
            credentialOverride = credential
        )
        val total = response.data.qqSafeInt("total")
        val rawList = (response.data["v_list"] as? JsonArray).orEmpty()
        val playlists = rawList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val tid = obj.qqSafeLong("tid")
            if (tid <= 0L) return@mapNotNull null
            val cover = obj.qqSafeString("logo").ifBlank { obj.qqSafeString("albumPicUrl") }
            QqUserPlaylistSummaryDto(
                tid = tid,
                dirId = obj.qqSafeInt("dirId"),
                name = obj.qqSafeString("name"),
                coverUrl = cover,
                playCount = obj.qqSafeLong("play_cnt"),
                trackCount = obj.qqSafeInt("songnum"),
                uin = obj.qqSafeString("uin"),
                nickname = obj.qqSafeString("nickname"),
                updateTimeMs = obj.qqSafeLong("updateTime").takeIf { it > 0L }?.toEpochMs()
                    ?: obj.qqSafeLong("orderTime").toEpochMs(),
                isLikedPlaylist = false,
                isCollected = true,
                isPrivate = false
            )
        }
        val hasMore = response.data.qqSafeInt("hasmore") != 0 ||
            (total > 0 && offset + rawList.size < total && rawList.isNotEmpty())
        QqFavPlaylistsPageDto(total = total, hasMore = hasMore, playlists = playlists)
    }

    // 获取收藏专辑分页列表
    open suspend fun getFavoriteAlbums(
        page: Int = 1,
        pageSize: Int = 20
    ): Result<QqFavAlbumsPageDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safeSize

        val response = cgiClient.executeCgi(
            module = "music.musicasset.AlbumFavRead",
            method = "CgiGetAlbumFavInfo",
            param = buildJsonObject {
                put("euin", credential.encryptUin)
                put("offset", offset)
                put("size", safeSize)
            },
            credentialOverride = credential
        )
        val total = response.data.qqSafeInt("total")
        val rawList = (response.data["v_list"] as? JsonArray).orEmpty()
        val albums = rawList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val mid = obj.qqSafeString("mid").ifBlank { obj.qqSafeString("albumMid") }
            val id = obj.qqSafeLong("id").takeIf { it > 0L } ?: obj.qqSafeLong("albumID")
            val name = obj.qqSafeString("name").ifBlank { obj.qqSafeString("albumName") }
            if (mid.isEmpty() && id <= 0L) return@mapNotNull null
            val pmid = obj.qqSafeString("pmid")
            val cover = QqTrackMapper.albumCoverUrl(mid.ifBlank { pmid })
            val singers = (obj["v_singer"] as? JsonArray).orEmpty().mapNotNull { singerElem ->
                (singerElem as? JsonObject)?.let { QqTrackMapper.toUnifiedArtist(it) }
            }
            QqCollectedAlbumDto(
                id = id,
                mid = mid,
                name = name,
                coverUrl = cover,
                artists = singers,
                size = obj.qqSafeInt("songnum"),
                subTimeMs = obj.qqSafeLong("ordertime").toEpochMs()
            )
        }
        val hasMore = response.data.qqSafeInt("hasmore") != 0 ||
            (total > 0 && offset + rawList.size < total && rawList.isNotEmpty())
        QqFavAlbumsPageDto(total = total, hasMore = hasMore, albums = albums)
    }

    // 获取关注歌手分页列表
    open suspend fun getFollowSingers(
        page: Int = 1,
        pageSize: Int = 20
    ): Result<QqFollowSingersPageDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safeSize

        val response = cgiClient.executeCgi(
            module = "music.concern.RelationList",
            method = "GetFollowSingerList",
            param = buildJsonObject {
                put("HostUin", credential.encryptUin)
                put("From", offset)
                put("Size", safeSize)
            },
            credentialOverride = credential
        )
        val total = response.data.qqSafeInt("Total")
        val rawList = (response.data["List"] as? JsonArray).orEmpty()
        val singers = rawList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val mid = obj.qqSafeString("MID")
            val name = obj.qqSafeString("Name")
            if (mid.isEmpty() && name.isEmpty()) return@mapNotNull null
            val avatar = obj.qqSafeString("AvatarUrl").ifBlank { QqTrackMapper.singerCoverUrl(mid) }
            UnifiedArtist(
                id = mid.takeIf { it.isNotEmpty() }?.let { com.lin0721.linmusic.core.platform.ArtistId.of(MusicPlatform.QQ, it) },
                name = name,
                avatarUrl = avatar,
                picUrl = avatar
            )
        }
        val hasMore = response.data.qqSafeBool("HasMore") ||
            (total > 0 && offset + rawList.size < total && rawList.isNotEmpty())
        QqFollowSingersPageDto(total = total, hasMore = hasMore, singers = singers)
    }

    // 获取歌单详情与分页歌曲列表
    open suspend fun getPlaylistDetail(
        songlistId: Long,
        dirId: Int = 0,
        offset: Int = 0,
        limit: Int = 50,
        encHostUin: String? = null
    ): Result<QqPlaylistDetailDto> = runCatchingCancellable {
        val credential = if (dirId == QQ_LIKED_DIRID || songlistId <= 0L) {
            activeCredential() ?: throw AppError.Unauthorized
        } else {
            activeCredential()
        }
        val effectiveEncUin = encHostUin?.takeIf { it.isNotBlank() }
            ?: if (dirId > 0 && songlistId <= 0L) credential?.encryptUin else null
        fetchPlaylistDetailInternal(
            songlistId = songlistId,
            dirId = dirId,
            offset = offset,
            limit = limit,
            encHostUin = effectiveEncUin,
            credentialOverride = credential
        )
    }

    // 创建自建歌单
    open suspend fun createPlaylist(name: String, isPrivate: Boolean = false): Result<QqCreatePlaylistResultDto> =
        runCatchingCancellable {
            val cleanName = name.trim()
            require(cleanName.isNotEmpty()) { "歌单名称不能为空" }
            val credential = activeCredential() ?: throw AppError.Unauthorized

            val response = cgiClient.executeCgi(
                module = "music.musicasset.PlaylistBaseWrite",
                method = "AddPlaylist",
                param = buildJsonObject {
                    put("dirName", cleanName)
                    if (isPrivate) put("dirShow", DIR_SHOW_PRIVATE)
                },
                credentialOverride = credential
            )
            ensureRetCodeZero(response.data, "创建歌单失败")
            val resultObj = response.data["result"] as? JsonObject
            QqCreatePlaylistResultDto(
                tid = resultObj?.qqSafeLong("tid") ?: response.data.qqSafeLong("tid"),
                dirId = resultObj?.qqSafeInt("dirId") ?: response.data.qqSafeInt("dirId"),
                // 响应里的 dirName 是 GBK，按 UTF-8 解码会乱码
                name = cleanName
            )
        }

    // 修改自建歌单名称或简介，传 null 的字段保持原值
    open suspend fun editPlaylist(
        dirId: Int,
        name: String? = null,
        description: String? = null
    ): Result<Unit> = runCatchingCancellable {
        require(dirId > 0) { "无效 QQ 歌单目录 ID: $dirId" }
        require(dirId != QQ_LIKED_DIRID) { "「我喜欢」歌单不支持编辑" }
        val cleanName = name?.trim()
        require(cleanName == null || cleanName.isNotEmpty()) { "歌单名称不能为空" }
        val credential = activeCredential() ?: throw AppError.Unauthorized

        // EditPlaylist 整体覆盖资料，读不到原值时必须中止
        val current = cgiClient.executeCgi(
            module = "music.srfDissInfo.aiDissInfo",
            method = "uniform_get_Dissinfo",
            param = buildJsonObject {
                put("dirid", dirId)
                put("optype", 3)
                put("tag", 1)
                put("userinfo", 0)
                put("pic_dpi", 300)
            },
            credentialOverride = credential
        ).data["dirinfo"] as? JsonObject
        val currentTitle = current?.qqSafeString("title").orEmpty()
        if (current == null || currentTitle.isBlank() || current.qqSafeInt("dirid", dirId) != dirId) {
            throw AppError.BizError(-1, "读取歌单原有资料失败，未做修改")
        }
        val tagIds = ((current["tag"] ?: current["tags"]) as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.qqSafeLong("id")?.takeIf { id -> id > 0L } }
        val dirShow = current.qqSafeInt("dir_show").takeIf { it > 0 }
            ?: current.qqSafeInt("dirShow").takeIf { it > 0 }
            ?: 1

        val response = cgiClient.executeCgi(
            module = "music.musicasset.PlaylistBaseWrite",
            method = "EditPlaylist",
            param = buildJsonObject {
                put("dirId", dirId)
                put("mask", EDIT_MASK_ALL)
                put("dirNewName", cleanName ?: currentTitle)
                put("dirNewDesc", description?.trim() ?: current.qqSafeString("desc"))
                put("dirNewPicUrl", current.qqSafeString("picurl"))
                put("dirNewPicUrl2", current.qqSafeString("picurl2"))
                put("dirNewtaglist", tagIds.joinToString(","))
                put("dirShow", dirShow)
            },
            credentialOverride = credential
        )
        ensureRetCodeZero(response.data, "修改歌单资料失败")
    }

    // 删除自建歌单
    open suspend fun deletePlaylist(dirId: Int): Result<Unit> = runCatchingCancellable {
        require(dirId > 0) { "无效 QQ 歌单目录 ID: $dirId" }
        val credential = activeCredential() ?: throw AppError.Unauthorized

        val response = cgiClient.executeCgi(
            module = "music.musicasset.PlaylistBaseWrite",
            method = "DelPlaylist",
            param = buildJsonObject {
                put("dirId", dirId)
            },
            credentialOverride = credential
        )
        ensureRetCodeZero(response.data, "删除歌单失败")
    }

    // 向歌单添加歌曲（dirId=201 即为红心收藏）
    open suspend fun addSongs(
        dirId: Int,
        songs: List<QqPlaylistSongInput>,
        tid: Long = 0L
    ): Result<Unit> = runCatchingCancellable {
        require(dirId > 0) { "无效 QQ 歌单目录 ID: $dirId" }
        val account = activeAccount() ?: throw AppError.Unauthorized
        if (songs.isEmpty()) return@runCatchingCancellable

        val response = writeSonglist(
            account = account,
            method = "AddSonglist",
            param = buildSonglistOperParam(dirId = dirId, songs = songs, tid = tid),
            preserveBool = true
        )
        ensureRetCodeZero(response.data, "添加歌曲到歌单失败")
    }

    // 从歌单移除歌曲（dirId=201 即为取消红心）
    open suspend fun removeSongs(
        dirId: Int,
        songs: List<QqPlaylistSongInput>,
        tid: Long = 0L
    ): Result<Unit> = runCatchingCancellable {
        require(dirId > 0) { "无效 QQ 歌单目录 ID: $dirId" }
        val account = activeAccount() ?: throw AppError.Unauthorized
        if (songs.isEmpty()) return@runCatchingCancellable

        val response = writeSonglist(
            account = account,
            method = "DelSonglist",
            param = buildSonglistOperParam(dirId = dirId, songs = songs, tid = tid)
        )
        ensureRetCodeZero(response.data, "从歌单移除歌曲失败")
    }

    // 重排歌单内歌曲顺序，songs 需包含歌单内全部曲目的新顺序
    open suspend fun reorderSongs(
        dirId: Int,
        songs: List<QqPlaylistSongInput>,
        tid: Long = 0L
    ): Result<Unit> = runCatchingCancellable {
        require(dirId > 0) { "无效 QQ 歌单目录 ID: $dirId" }
        val credential = activeCredential() ?: throw AppError.Unauthorized
        if (songs.isEmpty()) return@runCatchingCancellable

        val response = cgiClient.executeCgi(
            module = "music.musicasset.PlaylistDetailWrite",
            method = "SeqSonglist",
            param = buildJsonObject {
                put("dirId", dirId)
                put("tid", tid)
                put(
                    "v_songPair",
                    buildJsonArray {
                        songs.forEach { song ->
                            add(
                                buildJsonObject {
                                    put("songId", song.songId)
                                    put("songType", toSonglistWriteType(song.songType))
                                }
                            )
                        }
                    }
                )
            },
            credentialOverride = credential
        )
        ensureRetCodeZero(response.data, "歌单歌曲排序失败")
    }

    // 收藏或取消收藏外部公开歌单
    open suspend fun setPlaylistFavorite(songlistId: Long, favorite: Boolean): Result<Unit> =
        runCatchingCancellable {
            require(songlistId > 0L) { "无效 QQ 歌单 ID: $songlistId" }
            val credential = activeCredential() ?: throw AppError.Unauthorized

            val method = if (favorite) "FavPlaylist" else "CancelFavPlaylist"
            val response = cgiClient.executeCgi(
                module = "music.musicasset.PlaylistFavWrite",
                method = method,
                param = buildJsonObject {
                    put("uin", credential.encryptUin)
                    put("v_playlistId", buildJsonArray { add(JsonPrimitive(songlistId)) })
                },
                credentialOverride = credential
            )
            val resultCode = response.data.qqSafeInt("result", 0)
            val failedIds = (response.data["v_failedPlaylistId"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.content?.toLongOrNull() }
            if (resultCode != 0 || songlistId in failedIds) {
                throw AppError.BizError(
                    resultCode,
                    if (favorite) "收藏歌单失败" else "取消收藏歌单失败"
                )
            }
        }

    private suspend fun fetchPlaylistDetailInternal(
        songlistId: Long,
        dirId: Int,
        offset: Int,
        limit: Int,
        encHostUin: String?,
        credentialOverride: QqCredential?
    ): QqPlaylistDetailDto {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_DISST_PAGE_SIZE)
        val param = buildJsonObject {
            put("disstid", songlistId)
            put("dirid", dirId)
            put("tag", true)
            put("song_begin", safeOffset)
            put("song_num", safeLimit)
            put("userinfo", true)
            put("orderlist", true)
            put("onlysonglist", false)
            if (!encHostUin.isNullOrBlank()) {
                put("enc_host_uin", encHostUin)
            }
        }
        val response = cgiClient.executeCgi(
            module = "music.srfDissInfo.DissInfo",
            method = "CgiGetDiss",
            param = param,
            credentialOverride = credentialOverride
        )
        val dirInfo = response.data["dirinfo"] as? JsonObject
        val tid = dirInfo?.qqSafeLong("id")?.takeIf { it > 0L }
            ?: dirInfo?.qqSafeLong("tid")?.takeIf { it > 0L }
            ?: songlistId
        val resolvedDirId = dirInfo?.qqSafeInt("dirid")?.takeIf { it > 0 } ?: dirId
        val name = dirInfo?.qqSafeString("title").orEmpty()
            .ifBlank { dirInfo?.qqSafeString("dissname").orEmpty() }
            .ifBlank { dirInfo?.qqSafeString("dirName").orEmpty() }
        val coverUrl = dirInfo?.qqSafeString("picurl").orEmpty()
            .ifBlank { dirInfo?.qqSafeString("imgurl").orEmpty() }
            .ifBlank { dirInfo?.qqSafeString("logo").orEmpty() }
        val description = dirInfo?.qqSafeString("desc").orEmpty()
            .ifBlank { dirInfo?.qqSafeString("introduction").orEmpty() }
        val playCount = dirInfo?.qqSafeLong("listennum")?.takeIf { it > 0L }
            ?: dirInfo?.qqSafeLong("play_cnt")
            ?: 0L
        val creatorObj = dirInfo?.get("creator") as? JsonObject
        val creator = creatorObj?.let { obj ->
            val uid = obj.qqSafeString("encrypt_uin")
                .ifBlank { obj.qqSafeLong("musicid").takeIf { it > 0L }?.toString().orEmpty() }
            val nick = obj.qqSafeString("nick").ifBlank { obj.qqSafeString("name") }
            val avatar = obj.qqSafeString("headurl").ifBlank { obj.qqSafeString("avatarUrl") }
            if (uid.isNotBlank() || nick.isNotBlank()) {
                UnifiedCreator(
                    id = uid.takeIf { it.isNotBlank() }?.let { AccountId.qq(it) },
                    nickname = nick,
                    avatarUrl = avatar
                )
            } else {
                null
            }
        }

        val rawSongs = (response.data["songlist"] as? JsonArray).orEmpty()
        val tracks = ArrayList<UnifiedTrack>(rawSongs.size)
        val songTypes = LinkedHashMap<String, Int>(rawSongs.size)
        for (elem in rawSongs) {
            val songObj = elem as? JsonObject ?: continue
            val track = QqTrackMapper.toUnifiedTrack(songObj) ?: continue
            tracks += track
            songTypes[track.id.rawId] = songObj.qqSafeInt("type", 0)
        }
        val total = response.data.qqSafeInt("total_song_num")
            .takeIf { it > 0 }
            ?: dirInfo?.qqSafeInt("songnum")?.takeIf { it > 0 }
            ?: tracks.size
        val hasMore = response.data.qqSafeInt("hasmore") != 0 ||
            (safeOffset + rawSongs.size < total && rawSongs.isNotEmpty())

        return QqPlaylistDetailDto(
            tid = tid,
            dirId = resolvedDirId,
            name = name,
            coverUrl = coverUrl.ifBlank { tracks.firstOrNull()?.coverUrl.orEmpty() },
            description = description,
            playCount = playCount,
            totalCount = total,
            hasMore = hasMore,
            creator = creator,
            tracks = tracks,
            songTypesByMid = songTypes,
            isPrivate = dirInfo?.qqSafeInt("dir_show") == DIR_SHOW_PRIVATE,
            rawCount = rawSongs.size
        )
    }

    private suspend fun activeAccount(): StoredAccount? =
        userPreferences.activeAccountOf(MusicPlatform.QQ).first()?.takeIf { it.toCredential().isValid }

    private suspend fun activeCredential(): QqCredential? = activeAccount()?.toCredential()

    private fun StoredAccount.toCredential(): QqCredential =
        QqCredential.fromCredentialMap(credentials, fallbackUid = effectivePlatformUid)

    // 凭据没有歌单写权限时续期一次再重试
    private suspend fun writeSonglist(
        account: StoredAccount,
        method: String,
        param: JsonObject,
        preserveBool: Boolean = false
    ): QqCgiResponse {
        val credential = account.toCredential()
        return try {
            sendSonglistWrite(credential, method, param, preserveBool)
        } catch (denied: AppError.PlaylistWriteDenied) {
            if (!credential.usesAndroidClient || credential.musickey == unrecoverableMusickey) throw denied
            val renewed = renewSession(account)?.toCredential()?.takeIf { it.isValid } ?: throw denied
            try {
                sendSonglistWrite(renewed, method, param, preserveBool)
            } catch (stillDenied: AppError.PlaylistWriteDenied) {
                unrecoverableMusickey = renewed.musickey
                throw stillDenied
            }
        }
    }

    // 验证码登录和续期后的凭据只接受安卓端写入
    private suspend fun sendSonglistWrite(
        credential: QqCredential,
        method: String,
        param: JsonObject,
        preserveBool: Boolean
    ): QqCgiResponse = cgiClient.executeCgi(
        module = "music.musicasset.PlaylistDetailWrite",
        method = method,
        param = param,
        commReplacement = if (credential.usesAndroidClient) JsonObject(QqConfig.androidComm()) else null,
        userAgentOverride = if (credential.usesAndroidClient) QqConfig.ANDROID_USER_AGENT else null,
        credentialOverride = credential,
        preserveBool = preserveBool,
        signed = true
    )

    private fun buildSonglistOperParam(
        dirId: Int,
        songs: List<QqPlaylistSongInput>,
        tid: Long
    ) = buildJsonObject {
        put("dirId", dirId)
        put("tid", tid)
        put("bFmtUtf8", true)
        put(
            "v_songInfo",
            buildJsonArray {
                songs.forEach { song ->
                    add(
                        buildJsonObject {
                            put("songId", song.songId)
                            put("songType", toSonglistWriteType(song.songType))
                        }
                    )
                }
            }
        )
    }

    private fun ensureRetCodeZero(data: JsonObject, fallbackMessage: String) {
        val retCode = data.qqSafeInt("retCode", 0)
        if (retCode != 0) {
            AppLogger.w(TAG, "$fallbackMessage retCode=$retCode")
            throw AppError.BizError(retCode, fallbackMessage)
        }
    }

    private fun Long.toEpochMs(): Long = when {
        this <= 0L -> 0L
        this < 10_000_000_000L -> this * 1000L
        else -> this
    }

    private fun JsonObject.qqSafeBool(key: String): Boolean =
        when (val p = this[key] as? JsonPrimitive) {
            null -> false
            else -> p.booleanOrNull ?: (p.content == "1" || p.content.equals("true", ignoreCase = true))
        }

    companion object {
        private const val TAG = "QqPlaylistService"
        private const val MAX_DISST_PAGE_SIZE = 300

        // 对照 L-1124/QQMusicApi utils/common.py to_songlist_write_type
        internal fun toSonglistWriteType(songType: Int): Int = when (songType) {
            0, 1 -> 0
            5, 111, 112, 113 -> songType
            else -> 1
        }
    }
}
