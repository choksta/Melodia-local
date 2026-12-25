package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.decrypt.UnavailableAudioDecryptor
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.SourceHttpClient
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import kotlin.random.Random

private const val TAG = "QqPlaybackService"

// QQ 音乐播放直链（UrlGetVkey / CgiGetEVkey）与歌曲详情/可用音质服务
class QqPlaybackService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences,
    private val decryptor: EncryptedAudioDecryptor = UnavailableAudioDecryptor,
    private val guidProvider: () -> String = { Random.nextLong(1_000_000_000L, 9_999_999_999L).toString() },
    streamClient: OkHttpClient = SourceHttpClient.client
) {
    private val streamVerifier = QqEncryptedStreamVerifier(decryptor, streamClient)

    suspend fun hasActiveAccount(): Boolean = activeCredential() != null

    // 查询歌曲详情以获取 mediaMid 与各档文件尺寸
    suspend fun getSongDetail(songMid: String): Result<QqSongDetailDto> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }

        val response = cgiClient.executeCgi(
            module = "music.pf_song_detail_svr",
            method = "get_song_detail_yqq",
            param = buildJsonObject {
                put("song_mid", cleanMid)
            }
        )
        val trackInfo = response.data["track_info"] as? JsonObject ?: throw AppError.ParseError
        parseSongDetail(cleanMid, trackInfo)
    }

    // 按降级序列取播放直链：明文优先，解密组件可用时补取排在前面的加密档位
    suspend fun getSongUrl(
        songMid: String,
        quality: UnifiedAudioQuality = UnifiedAudioQuality.EXHIGH,
        mediaMid: String? = null,
        allowEncrypted: Boolean = true
    ): Result<QqSongUrlResult> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }

        val credential = activeCredential() ?: throw AppError.Unauthorized

        val givenMediaMid = mediaMid?.trim()?.takeIf { it.isNotEmpty() }
        val detail = if (givenMediaMid == null) getSongDetail(cleanMid).getOrNull() else null
        val resolvedMediaMid = givenMediaMid
            ?: detail?.mediaMid?.takeIf { it.isNotEmpty() }
            ?: cleanMid

        val chain = QqFileType.fallbackChainFor(quality)
        val plainCandidates = chain.filter { !it.encrypted && (detail?.mayHaveFile(it) ?: true) }
        val plain = requestPlainUrl(cleanMid, resolvedMediaMid, plainCandidates, credential)

        val preferredEncrypted = chain
            .takeWhile { it != plain?.fileType }
            .filter { it.encrypted }
        val encrypted = if (allowEncrypted && preferredEncrypted.isNotEmpty() && decryptor.isAvailable) {
            // 加密链路失败不影响已拿到的明文结果；只校验最高的一个加密档位，逐档重试会拖慢首播
            runCatchingCancellable {
                requestEncryptedUrl(cleanMid, resolvedMediaMid, preferredEncrypted, detail, credential)
                    ?.let { verifyEncrypted(it) }
            }.onFailure {
                // 其他异常的消息与堆栈可能带链接或 ekey，只记类型
                val reason = if (it is QqStreamCheckException || it is AppError) it.message else it.javaClass.simpleName
                AppLogger.w(TAG, "QQ 音乐加密直链不可用 songMid=$cleanMid reason=$reason")
            }.getOrNull()
        } else {
            null
        }

        if (encrypted != null) return@runCatchingCancellable encrypted

        plain ?: run {
            AppLogger.w(TAG, "QQ 音乐暂无可用直链 songMid=$cleanMid candidates=${chain.size}")
            throw AppError.BizError(-1, "QQ 音乐暂无可用播放直链")
        }
    }

    private suspend fun requestPlainUrl(
        songMid: String,
        mediaMid: String,
        candidates: List<QqFileType>,
        credential: QqCredential
    ): QqSongUrlResult? {
        if (candidates.isEmpty()) return null
        val filenames = candidates.map { it.filename(mediaMid) }

        val response = executeVkeyCgi(
            module = "music.vkey.GetVkey",
            method = "UrlGetVkey",
            param = buildJsonObject {
                put("uin", credential.effectiveMusicId)
                put("filename", filenames.toJsonArray())
                put("guid", guidProvider())
                put("songmid", List(candidates.size) { songMid }.toJsonArray())
                put("songtype", buildJsonArray { repeat(candidates.size) { add(JsonPrimitive(0)) } })
                put("ctx", 0)
            },
            credential = credential
        )

        val sipDomain = resolveSipDomain(response.data["sip"] as? JsonArray)
        val midUrlInfo = parseMidUrlInfo(response)
        val infoByFilename = indexByFilename(midUrlInfo)

        for ((index, fileType) in candidates.withIndex()) {
            val expectedName = filenames[index]
            // 服务端带回 filename 时只按文件名匹配，避免跳档后按下标错配音质
            val item = (if (infoByFilename.isNotEmpty()) infoByFilename[expectedName] else midUrlInfo.getOrNull(index))
                ?: continue
            val purl = item.qqSafeString("purl")
            if (purl.isNotEmpty()) {
                return QqSongUrlResult(
                    songMid = songMid,
                    mediaMid = mediaMid,
                    url = joinStreamUrl(sipDomain, purl),
                    fileType = fileType
                )
            }
        }
        return null
    }

    private suspend fun requestEncryptedUrl(
        songMid: String,
        mediaMid: String,
        candidates: List<QqFileType>,
        knownDetail: QqSongDetailDto?,
        credential: QqCredential
    ): QqSongUrlResult? {
        val vs = if (candidates.any { it.vsIndices.isNotEmpty() }) {
            (knownDetail ?: getSongDetail(songMid).getOrNull())?.vs.orEmpty()
        } else {
            emptyList()
        }
        val files = candidates.flatMap { fileType ->
            val ids = if (fileType.vsIndices.isEmpty()) {
                listOf(mediaMid)
            } else {
                fileType.vsIndices.mapNotNull { vs.getOrNull(it)?.takeIf(String::isNotEmpty) }.distinct()
            }
            ids.map { id -> fileType to fileType.filename(id) }
        }
        if (files.isEmpty()) return null

        val response = executeVkeyCgi(
            module = "music.vkey.GetEVkey",
            method = "CgiGetEVkey",
            param = buildJsonObject {
                put("uin", credential.effectiveMusicId)
                put("filename", files.map { it.second }.toJsonArray())
                // 专用 ID 的文件需靠 musicfile 中的 media_mid 关联歌曲
                put("musicfile", files.map { it.first.filename(mediaMid) }.toJsonArray())
                put("guid", guidProvider())
                put("songmid", List(files.size) { songMid }.toJsonArray())
                put("songtype", buildJsonArray { repeat(files.size) { add(JsonPrimitive(0)) } })
                put("ctx", 1)
                put("checklimit", 0)
                put("downloadfrom", 0)
                put("nettype", "")
                put("referer", "y.qq.com")
                put("scene", 0)
            },
            credential = credential
        )

        val sipDomain = resolveSipDomain(response.data["sip"] as? JsonArray)
        val infoByFilename = indexByFilename(parseMidUrlInfo(response))

        return files.firstNotNullOfOrNull { (fileType, filename) ->
            val item = infoByFilename[filename] ?: return@firstNotNullOfOrNull null
            val purl = item.qqSafeString("purl")
            val ekey = item.qqSafeString("ekey")
            if (item.qqSafeInt("result", -1) != 0 || purl.isEmpty() || ekey.isEmpty()) {
                return@firstNotNullOfOrNull null
            }
            QqSongUrlResult(
                songMid = songMid,
                mediaMid = mediaMid,
                url = joinStreamUrl(sipDomain, purl),
                fileType = fileType,
                ekey = ekey
            )
        }
    }

    private suspend fun verifyEncrypted(result: QqSongUrlResult): QqSongUrlResult {
        val info = streamVerifier.verify(result.url, result.ekey.orEmpty(), result.fileType)
        return result.copy(encryptedFileSize = info.fileSize, audioLength = info.audioLength)
    }

    private suspend fun executeVkeyCgi(
        module: String,
        method: String,
        param: JsonObject,
        credential: QqCredential
    ): QqCgiResponse = cgiClient.executeCgi(
        module = module,
        method = method,
        param = param,
        // Phase 0 实测：Web ct=24 免费曲目仅给 128/AAC，桌面 ct=19 可返回 320/OGG
        commOverrides = mapOf(
            "ct" to JsonPrimitive(QqConfig.DESKTOP_CT),
            "cv" to JsonPrimitive(QqConfig.DESKTOP_CV)
        ),
        credentialOverride = credential
    )

    private fun parseMidUrlInfo(response: QqCgiResponse): List<JsonObject> =
        (response.data["midurlinfo"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun indexByFilename(items: List<JsonObject>): Map<String, JsonObject> =
        items.associateBy { it.qqSafeString("filename") }.filterKeys { it.isNotEmpty() }

    private fun List<String>.toJsonArray(): JsonArray = JsonArray(map { JsonPrimitive(it) })

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    companion object {
        internal fun parseSongDetail(fallbackMid: String, trackInfo: JsonObject): QqSongDetailDto =
            QqTrackMapper.parseSongDetail(fallbackMid, trackInfo)

        internal fun resolveSipDomain(sipArray: JsonArray?): String {
            val first = sipArray.orEmpty()
                .firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            return first ?: QqConfig.DEFAULT_STREAM_DOMAIN
        }

        internal fun joinStreamUrl(sipDomain: String, purl: String): String {
            if (purl.startsWith("http://", ignoreCase = true) || purl.startsWith("https://", ignoreCase = true)) {
                return purl
            }
            val base = sipDomain.ifBlank { QqConfig.DEFAULT_STREAM_DOMAIN }.trimEnd('/')
            val path = purl.trimStart('/')
            return "$base/$path"
        }
    }
}
