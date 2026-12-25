package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality

// QQ 音乐音频文件类型；加密档位需要解密组件与 ekey
enum class QqFileType(
    val prefix: String,
    val ext: String,
    val unifiedQuality: UnifiedAudioQuality,
    val encrypted: Boolean = false,
    // 加密文件名使用歌曲详情 vs 数组中的专用 ID，按顺序取候选；空则用 media_mid
    val vsIndices: List<Int> = emptyList(),
    // 歌曲详情 file 中对应的尺寸字段；会员账号对不存在的文件也会下发链接，需靠它排除
    val sizeField: String? = null
) {
    MASTER("AI00", "flac", UnifiedAudioQuality.MASTER),
    HIRES("RS01", "flac", UnifiedAudioQuality.HIRES, sizeField = "size_hires"),
    FLAC("F000", "flac", UnifiedAudioQuality.LOSSLESS, sizeField = "size_flac"),
    MP3_320("M800", "mp3", UnifiedAudioQuality.EXHIGH, sizeField = "size_320mp3"),
    OGG_320("O800", "ogg", UnifiedAudioQuality.EXHIGH),
    MP3_128("M500", "mp3", UnifiedAudioQuality.STANDARD, sizeField = "size_128mp3"),
    AAC_96("C400", "m4a", UnifiedAudioQuality.STANDARD, sizeField = "size_96aac"),
    MASTER_ENCRYPTED("AIM0", "mflac", UnifiedAudioQuality.MASTER, true, listOf(3)),
    // 参考实现对全景声 ID 的下标记载不一致（29 与 4），两个都请求
    SURROUND_ENCRYPTED("Q0M0", "mflac", UnifiedAudioQuality.SURROUND, true, listOf(29, 4)),
    IMMERSIVE_ENCRYPTED("Q0M1", "mflac", UnifiedAudioQuality.IMMERSIVE, true),
    FLAC_ENCRYPTED("F0M0", "mflac", UnifiedAudioQuality.LOSSLESS, true),
    OGG_320_ENCRYPTED("O8M0", "mgg", UnifiedAudioQuality.EXHIGH, true),
    OGG_192_ENCRYPTED("O6M0", "mgg", UnifiedAudioQuality.STANDARD, true),
    OGG_96_ENCRYPTED("O4M0", "mgg", UnifiedAudioQuality.STANDARD, true);

    fun filename(mediaMid: String): String = "$prefix$mediaMid.$ext"

    companion object {
        private val STANDARD_CHAIN = listOf(MP3_128, AAC_96, OGG_192_ENCRYPTED, OGG_96_ENCRYPTED)
        private val EXHIGH_CHAIN = listOf(MP3_320, OGG_320, OGG_320_ENCRYPTED) + STANDARD_CHAIN
        private val LOSSLESS_CHAIN = listOf(FLAC, FLAC_ENCRYPTED) + EXHIGH_CHAIN
        private val HIRES_CHAIN = listOf(HIRES) + LOSSLESS_CHAIN

        // 按请求音质生成降级序列，同一档内明文在前
        fun fallbackChainFor(quality: UnifiedAudioQuality): List<QqFileType> = when (quality) {
            UnifiedAudioQuality.MASTER,
            UnifiedAudioQuality.DOLBY -> listOf(MASTER, MASTER_ENCRYPTED) + HIRES_CHAIN
            UnifiedAudioQuality.IMMERSIVE ->
                listOf(IMMERSIVE_ENCRYPTED, SURROUND_ENCRYPTED, MASTER, MASTER_ENCRYPTED) + HIRES_CHAIN
            UnifiedAudioQuality.SURROUND -> listOf(SURROUND_ENCRYPTED, MASTER, MASTER_ENCRYPTED) + HIRES_CHAIN
            UnifiedAudioQuality.HIRES -> HIRES_CHAIN
            UnifiedAudioQuality.LOSSLESS -> LOSSLESS_CHAIN
            UnifiedAudioQuality.EXHIGH -> EXHIGH_CHAIN
            UnifiedAudioQuality.STANDARD,
            UnifiedAudioQuality.HIGHER -> STANDARD_CHAIN
        }
    }
}

// QQ 音乐歌曲详情与各档位文件尺寸
data class QqSongDetailDto(
    val songMid: String,
    val mediaMid: String,
    val songId: Long = 0L,
    val title: String = "",
    val singers: List<String> = emptyList(),
    val artists: List<UnifiedArtist> = emptyList(),
    val albumId: AlbumId? = null,
    val albumName: String = "",
    val durationMs: Long = 0L,
    val fileSizes: Map<UnifiedAudioQuality, Long> = emptyMap(),
    val highestQuality: UnifiedAudioQuality? = null,
    // 下标有含义，缺项保留为空串
    val vs: List<String> = emptyList(),
    // 原样保留 file 中的数值 size_* 字段，用于区分“缺字段”与“尺寸为 0”
    val rawFileSizes: Map<String, Long> = emptyMap()
) {
    // 缺字段或无详情时无法判断，按可能存在处理
    fun mayHaveFile(fileType: QqFileType): Boolean {
        val field = fileType.sizeField ?: return true
        val size = rawFileSizes[field] ?: return true
        return size > 0L
    }
}

// QQ 音乐播放直链解析结果
data class QqSongUrlResult(
    val songMid: String,
    val mediaMid: String,
    val url: String,
    val fileType: QqFileType,
    val unifiedQuality: UnifiedAudioQuality = fileType.unifiedQuality,
    val encrypted: Boolean = fileType.encrypted,
    val ekey: String? = null,
    // 仅加密结果有值：文件总大小与去掉尾部附加数据后的音频长度
    val encryptedFileSize: Long? = null,
    val audioLength: Long? = null
) {
    override fun toString(): String =
        "QqSongUrlResult(songMid=$songMid, mediaMid=$mediaMid, url=$url, fileType=$fileType, " +
            "unifiedQuality=$unifiedQuality, encrypted=$encrypted, ekey=${ekey?.let { "***" }}, " +
            "encryptedFileSize=$encryptedFileSize, audioLength=$audioLength)"
}
