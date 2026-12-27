package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// QQ 音乐公共模型转换与封面/音质推算，统一供播放、搜索、歌手、专辑与后续模块复用
object QqTrackMapper {

    private const val PLAY_SWITCH_MASK = 1L shl 1

    fun albumCoverUrl(albumMid: String, size: Int = 300): String {
        val mid = albumMid.trim()
        if (mid.isEmpty() || mid == "0") return ""
        return "https://y.gtimg.cn/music/photo_new/T002R${size}x${size}M000$mid.jpg"
    }

    fun singerCoverUrl(singerMid: String, size: Int = 300): String {
        val mid = singerMid.trim()
        if (mid.isEmpty() || mid == "0") return ""
        return "https://y.gtimg.cn/music/photo_new/T001R${size}x${size}M000$mid.jpg"
    }

    // 与 QqPlaybackService 音质判断保持同一口径，仅统计大于 0 的明文文件尺寸
    fun parseFileSizes(fileObj: JsonObject?): Map<UnifiedAudioQuality, Long> {
        val result = LinkedHashMap<UnifiedAudioQuality, Long>()
        if (fileObj == null) return result
        putPositiveSize(result, UnifiedAudioQuality.HIRES, fileObj.qqSafeLong("size_hires"))
        putPositiveSize(result, UnifiedAudioQuality.LOSSLESS, fileObj.qqSafeLong("size_flac"))
        putPositiveSize(
            result,
            UnifiedAudioQuality.EXHIGH,
            maxOf(fileObj.qqSafeLong("size_320mp3"), fileObj.qqSafeLong("size_192ogg"))
        )
        putPositiveSize(
            result,
            UnifiedAudioQuality.STANDARD,
            maxOf(fileObj.qqSafeLong("size_128mp3"), fileObj.qqSafeLong("size_96aac"))
        )
        return result
    }

    fun highestQuality(fileSizes: Map<UnifiedAudioQuality, Long>): UnifiedAudioQuality? =
        fileSizes.keys.maxByOrNull { it.rank }

    fun parseSongDetail(fallbackMid: String, trackInfo: JsonObject): QqSongDetailDto {
        val fileObj = trackInfo["file"] as? JsonObject
        val songMid = trackInfo.qqSafeString("mid")
            .ifBlank { trackInfo.qqSafeString("songmid") }
            .ifBlank { fallbackMid.trim() }
        val mediaMid = fileObj?.qqSafeString("media_mid").orEmpty()
            .ifBlank { songMid }
            .ifBlank { fallbackMid.trim() }
        val title = trackInfo.qqSafeString("title")
            .ifBlank { trackInfo.qqSafeString("name") }
            .ifBlank { trackInfo.qqSafeString("songname") }
        val artists = extractSingers(trackInfo)
        val singers = artists.map { it.name }.filter { it.isNotBlank() }
        val albumObj = trackInfo["album"] as? JsonObject
        val albumName = albumObj?.let {
            it.qqSafeString("title").ifBlank { it.qqSafeString("name") }
        }.orEmpty().ifBlank { trackInfo.qqSafeString("albumname") }
        val durationMs = trackInfo.qqSafeLong("interval").takeIf { it > 0L }?.times(1000L) ?: 0L
        val fileSizes = parseFileSizes(fileObj)
        return QqSongDetailDto(
            songMid = songMid,
            mediaMid = mediaMid,
            songId = trackInfo.qqSafeLong("id").takeIf { it > 0L } ?: trackInfo.qqSafeLong("songid"),
            title = title,
            singers = singers,
            artists = artists,
            albumId = extractAlbumId(trackInfo),
            albumName = albumName,
            durationMs = durationMs,
            fileSizes = fileSizes,
            highestQuality = highestQuality(fileSizes),
            vs = (trackInfo["vs"] as? JsonArray).orEmpty()
                .map { (it as? JsonPrimitive)?.contentOrNull?.trim().orEmpty() },
            rawFileSizes = parseRawFileSizes(fileObj)
        )
    }

    private fun parseRawFileSizes(fileObj: JsonObject?): Map<String, Long> {
        if (fileObj == null) return emptyMap()
        return fileObj.entries.mapNotNull { (key, value) ->
            if (!key.startsWith("size_")) return@mapNotNull null
            val primitive = value as? JsonPrimitive ?: return@mapNotNull null
            val size = primitive.longOrNull ?: primitive.contentOrNull?.trim()?.toLongOrNull() ?: return@mapNotNull null
            key to size
        }.toMap()
    }

    fun toUnifiedTrack(raw: JsonObject, fallbackMid: String = ""): UnifiedTrack? {
        val songMid = raw.qqSafeString("mid")
            .ifBlank { raw.qqSafeString("songmid") }
            .ifBlank { fallbackMid.trim() }
        if (songMid.isEmpty()) return null

        val name = raw.qqSafeString("name")
            .ifBlank { raw.qqSafeString("title") }
            .ifBlank { raw.qqSafeString("songname") }
        if (name.isEmpty()) return null

        val artists = extractSingers(raw)
        val albumObj = raw["album"] as? JsonObject
        val albumMid = extractAlbumMid(raw)
        val albumName = albumObj?.let {
            it.qqSafeString("name")
                .ifBlank { it.qqSafeString("title") }
                .ifBlank { it.qqSafeString("albumName") }
        }.orEmpty().ifBlank { raw.qqSafeString("albumname") }
        val albumCover = albumCoverUrl(albumMid)
        val firstSingerMid = artists.firstOrNull { it.id != null }?.id?.rawId.orEmpty()
        val coverUrl = albumCover.ifBlank { singerCoverUrl(firstSingerMid) }

        val album = if (albumMid.isNotBlank() || albumName.isNotBlank()) {
            UnifiedAlbum(
                id = extractAlbumId(raw),
                name = albumName,
                coverUrl = albumCover,
                publishTimeMs = parsePublishDateMs(
                    albumObj?.qqSafeString("time_public").orEmpty()
                        .ifBlank { raw.qqSafeString("time_public") }
                )
            )
        } else {
            null
        }

        val intervalSec = raw.qqSafeLong("interval")
        val durationMs = if (intervalSec > 0L) intervalSec * 1000L else 0L
        val fileObj = raw["file"] as? JsonObject
        val maxQuality = highestQuality(parseFileSizes(fileObj))
        val payObj = raw["pay"] as? JsonObject
        val fee = when {
            payObj == null -> 0
            payObj.qqSafeInt("pay_play") > 0 || payObj.qqSafeInt("pay_month") > 0 -> 1
            else -> 0
        }
        val qqSongId = raw.qqSafeLong("id").takeIf { it > 0L }
            ?: raw.qqSafeLong("songid").takeIf { it > 0L }
        val publishTimeMs = parsePublishDateMs(raw.qqSafeString("time_public"))

        return UnifiedTrack(
            id = TrackId.qq(songMid),
            name = name,
            artists = artists,
            artistNames = artists.joinToString(" / ") { it.name },
            album = album,
            durationMs = durationMs,
            coverUrl = coverUrl,
            publishTimeMs = publishTimeMs,
            maxQuality = maxQuality,
            fee = fee,
            playable = isPlayable(raw),
            qqSongId = qqSongId
        )
    }

    // status 与能否播放无关；付费歌曲的播放位通常为 0，需结合 pay_play 判断
    private fun isPlayable(raw: JsonObject): Boolean {
        if ((raw["pay"] as? JsonObject)?.qqSafeInt("pay_play") == 1) return true
        val switch = (raw["action"] as? JsonObject)?.qqSafeLong("switch", -1L) ?: -1L
        return switch < 0L || switch and PLAY_SWITCH_MASK != 0L
    }

    fun toUnifiedArtist(raw: JsonObject): UnifiedArtist? {
        val mid = raw.qqSafeString("mid")
            .ifBlank { raw.qqSafeString("singerMid") }
            .ifBlank { raw.qqSafeString("singerMID") }
            .ifBlank { raw.qqSafeString("singer_mid") }
            .ifBlank { raw.qqSafeString("SingerMid") }
        val name = raw.qqSafeString("name")
            .ifBlank { raw.qqSafeString("singerName") }
            .ifBlank { raw.qqSafeString("singer_name") }
            .ifBlank { raw.qqSafeString("title") }
        if (mid.isEmpty() && name.isEmpty()) return null

        val pmid = raw.qqSafeString("pmid")
            .ifBlank { raw.qqSafeString("singerPmid") }
            .ifBlank { raw.qqSafeString("singer_pmid") }
            .ifBlank { raw.qqSafeString("pic_mid") }
        val pic = raw.qqSafeString("singerPic")
            .ifBlank { raw.qqSafeString("singer_pic") }
            .ifBlank { raw.qqSafeString("pic") }
            .ifBlank { singerCoverUrl(mid.ifBlank { pmid }) }
        return UnifiedArtist(
            // 歌手接口只认 MID，专辑搜索结果仅有数字 ID 时留空
            id = mid.takeIf { it.isNotEmpty() }?.let { ArtistId.of(MusicPlatform.QQ, it) },
            name = name,
            avatarUrl = pic,
            picUrl = pic
        )
    }

    fun toUnifiedAlbum(raw: JsonObject): UnifiedAlbum? {
        val mid = raw.qqSafeString("mid")
            .ifBlank { raw.qqSafeString("albumMid") }
            .ifBlank { raw.qqSafeString("albumMID") }
            .ifBlank { raw.qqSafeString("albummid") }
        val numericId = raw.qqSafeLong("id").takeIf { it > 0L }
            ?: raw.qqSafeLong("albumID").takeIf { it > 0L }
            ?: raw.qqSafeLong("albumId").takeIf { it > 0L }
        val rawId = mid.ifBlank { numericId?.toString().orEmpty() }
        val name = raw.qqSafeString("name")
            .ifBlank { raw.qqSafeString("albumName") }
            .ifBlank { raw.qqSafeString("title") }
        if (rawId.isEmpty() && name.isEmpty()) return null

        val pmid = raw.qqSafeString("pmid").ifBlank { raw.qqSafeString("logo") }
        val cover = raw.qqSafeString("pic")
            .ifBlank { raw.qqSafeString("cover") }
            .ifBlank { albumCoverUrl(mid.ifBlank { pmid }) }

        val artists = extractAlbumArtists(raw)
        val publishDate = raw.qqSafeString("publishDate")
            .ifBlank { raw.qqSafeString("publish_date") }
            .ifBlank { raw.qqSafeString("time_public") }
            .ifBlank { raw.qqSafeString("release_time") }

        return UnifiedAlbum(
            id = rawId.takeIf { it.isNotEmpty() }?.let { AlbumId.of(MusicPlatform.QQ, it) },
            name = name,
            coverUrl = cover,
            artists = artists,
            publishTimeMs = parsePublishDateMs(publishDate)
        )
    }

    fun toUnifiedPlaylist(raw: JsonObject): UnifiedPlaylist? {
        val id = raw.qqSafeLong("dissid").takeIf { it > 0L }
            ?: raw.qqSafeLong("tid").takeIf { it > 0L }
            ?: raw.qqSafeLong("id").takeIf { it > 0L }
            ?: raw.qqSafeString("dissid").toLongOrNull()?.takeIf { it > 0L }
            ?: raw.qqSafeString("tid").toLongOrNull()?.takeIf { it > 0L }
            ?: return null
        val name = raw.qqSafeString("dissname")
            .ifBlank { raw.qqSafeString("title") }
            .ifBlank { raw.qqSafeString("name") }
            .ifBlank { raw.qqSafeString("dirName") }
            .let(::stripHighlightTags)
        val coverUrl = raw.qqSafeString("imgurl")
            .ifBlank { raw.qqSafeString("picurl") }
            .ifBlank { raw.qqSafeString("picUrl") }
            .ifBlank { raw.qqSafeString("logo") }
            .ifBlank { raw.qqSafeString("cover") }
        val description = raw.qqSafeString("introduction")
            .ifBlank { raw.qqSafeString("desc") }
            .ifBlank { raw.qqSafeString("description") }
            .let(::stripHighlightTags)
            .takeIf { it.isNotBlank() }
        val playCount = raw.qqSafeLong("listennum").takeIf { it > 0L }
            ?: raw.qqSafeLong("playCnt").takeIf { it > 0L }
            ?: raw.qqSafeLong("play_cnt")
        val songCount = raw.qqSafeInt("song_count").takeIf { it > 0 }
            ?: raw.qqSafeInt("songnum").takeIf { it > 0 }
            ?: raw.qqSafeInt("songNum").takeIf { it > 0 }
            ?: raw.qqSafeInt("song_cnt")

        val creatorObj = raw["creator"] as? JsonObject
        val creatorName = creatorObj?.qqSafeString("name").orEmpty()
            .ifBlank { creatorObj?.qqSafeString("nickname").orEmpty() }
            .ifBlank { raw.qqSafeString("nickname") }
            .ifBlank { raw.qqSafeString("nick") }
        val creatorUid = creatorObj?.qqSafeString("encrypt_uin").orEmpty()
            .ifBlank { creatorObj?.qqSafeString("qq").orEmpty() }
            .ifBlank { creatorObj?.qqSafeLong("uin")?.takeIf { it > 0L }?.toString().orEmpty() }
        val creatorAvatar = creatorObj?.qqSafeString("avatarUrl").orEmpty()
            .ifBlank { creatorObj?.qqSafeString("headurl").orEmpty() }
        val creator = if (creatorName.isNotBlank() || creatorUid.isNotBlank()) {
            UnifiedCreator(
                id = creatorUid.takeIf { it.isNotBlank() }?.let { AccountId.qq(it) },
                nickname = creatorName,
                avatarUrl = creatorAvatar
            )
        } else {
            null
        }

        return UnifiedPlaylist(
            id = PlaylistId.of(MusicPlatform.QQ, id.toString()),
            name = name,
            coverUrl = coverUrl,
            description = description,
            playCount = playCount,
            creator = creator,
            trackCount = songCount
        )
    }

    internal fun parsePublishDateMs(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty() || text == "0") return 0L
        return runCatching {
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT+8")
                isLenient = false
            }
            format.parse(text.take(10))?.time ?: 0L
        }.getOrDefault(0L)
    }

    private fun extractAlbumMid(raw: JsonObject): String =
        (raw["album"] as? JsonObject)?.let {
            it.qqSafeString("mid")
                .ifBlank { it.qqSafeString("albumMid") }
                .ifBlank { it.qqSafeString("albumMID") }
                .ifBlank { it.qqSafeString("albummid") }
        }.orEmpty().ifBlank { raw.qqSafeString("albummid") }

    private fun extractAlbumId(raw: JsonObject): AlbumId? {
        val rawId = extractAlbumMid(raw).takeIf { it.isNotBlank() && it != "0" }
            ?: (raw["album"] as? JsonObject)?.qqSafeLong("id")?.takeIf { it > 0L }?.toString()
        return rawId?.let { AlbumId.of(MusicPlatform.QQ, it) }
    }

    private fun extractSingers(raw: JsonObject): List<UnifiedArtist> {
        val arr = raw["singer"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            toUnifiedArtist(obj)
        }
    }

    private fun extractAlbumArtists(raw: JsonObject): List<UnifiedArtist> {
        val listCandidates = (raw["singer_list"] as? JsonArray)
            ?: (raw["singers"] as? JsonArray)
            ?: (raw["singer"] as? JsonArray)
        if (listCandidates != null) {
            val parsed = listCandidates.mapNotNull { elem ->
                (elem as? JsonObject)?.let { toUnifiedArtist(it) }
            }
            if (parsed.isNotEmpty()) return parsed
        }
        val flatName = raw.qqSafeString("singerName")
            .ifBlank { raw.qqSafeString("singer_name") }
            .ifBlank { raw.qqSafeString("singer") }
            .let(::stripHighlightTags)
        val flatMid = raw.qqSafeString("singerMid").ifBlank { raw.qqSafeString("singer_mid") }
        if (flatName.isBlank()) return emptyList()
        return listOf(
            UnifiedArtist(
                id = flatMid.takeIf { it.isNotBlank() }?.let { ArtistId.of(MusicPlatform.QQ, it) },
                name = flatName
            )
        )
    }

    internal fun stripHighlightTags(text: String): String =
        text.replace("<em>", "")
            .replace("</em>", "")
            .trim()

    private fun putPositiveSize(
        target: MutableMap<UnifiedAudioQuality, Long>,
        quality: UnifiedAudioQuality,
        size: Long
    ) {
        if (size > 0L) {
            target[quality] = size
        }
    }
}

internal fun JsonObject.qqSafeString(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

internal fun JsonObject.qqSafeInt(key: String, defaultValue: Int = 0): Int =
    (this[key] as? JsonPrimitive)?.let { p ->
        p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull()
    } ?: defaultValue

internal fun JsonObject.qqSafeLong(key: String, defaultValue: Long = 0L): Long =
    (this[key] as? JsonPrimitive)?.let { p ->
        p.longOrNull ?: p.contentOrNull?.trim()?.toLongOrNull()
    } ?: defaultValue

internal fun String.toHttpsUrl(): String {
    val trimmed = trim()
    return if (trimmed.startsWith("http://", ignoreCase = true)) {
        "https://" + trimmed.substring(7)
    } else {
        trimmed
    }
}
