package com.lin0721.linmusic.core.player.data

import com.lin0721.linmusic.core.model.PlaybackSourceKind
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.TrackLoudness
import com.lin0721.linmusic.core.player.domain.LyricLine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.flowOf

// 播放直链信息（包含直链地址、是否为 VIP 试听片段、实际音质档位；换源等取不到档位时 level 为空）
data class SongPlaybackInfo(
    val url: String,
    val isFreeTrial: Boolean = false,
    val level: String? = null,
    // 官方只有试听且换源全部未命中，只能退回播放官方试听片段
    val trialFallback: Boolean = false,
    // 换算后的网易响度与峰值，换源或拿不到有效值时为空
    val loudness: TrackLoudness? = null,
    // 播放来源类别与社区音源插件名，来源未知时为空
    val source: PlaybackSourceKind? = null,
    val sourceName: String? = null,
    // 直链指向加密文件时须用 ekey 解密；ekey 不得写日志或持久化
    val encrypted: Boolean = false,
    val ekey: String? = null,
    // 仅加密结果有值：文件总大小与去掉尾部附加数据后的音频长度
    val encryptedFileSize: Long? = null,
    val audioLength: Long? = null
) {
    override fun toString(): String =
        "SongPlaybackInfo(url=$url, isFreeTrial=$isFreeTrial, level=$level, trialFallback=$trialFallback, " +
            "loudness=$loudness, source=$source, sourceName=$sourceName, encrypted=$encrypted, " +
            "ekey=${ekey?.let { "***" }}, encryptedFileSize=$encryptedFileSize, audioLength=$audioLength)"
}

// 播放引擎数据仓储（core 共享能力，服务于 PlayerManager/FloatingLyricService 及多个域的推荐入口）
interface PlaybackRepository {

    // 获取歌曲播放链接
    fun getSongUrl(songId: Long): Flow<Result<String>>

    // 获取歌曲播放链接详情（包含是否为试听片段）
    fun getSongPlaybackInfo(songId: Long): Flow<Result<SongPlaybackInfo>>

    // 获取歌曲播放链接详情（支持指定音质档位覆盖与期望时长，默认回退到默认音质）
    fun getSongPlaybackInfo(
        songId: Long,
        qualityOverride: String?,
        expectedDurationMs: Long = 0L
    ): Flow<Result<SongPlaybackInfo>> = getSongPlaybackInfo(songId)

    // 获取云盘原文件的播放链接，不区分音质
    fun getCloudPlaybackInfo(songId: Long, cloudFileId: Long): Flow<Result<SongPlaybackInfo>> =
        flowOf(Result.failure(UnsupportedOperationException()))

    // 获取歌曲歌词（已解析 LRC 格式）
    fun getLyrics(songId: Long): Flow<Result<List<LyricLine>>>

    // 获取歌曲原始歌词文本（优先原生 YRC 逐字，无 YRC 则回退常规 LRC）
    fun getRawLyrics(songId: Long): Flow<Result<String>>

    // 获取单曲详情
    fun getSongDetail(songId: Long): Flow<Result<Track>>

    fun getSimilarSongs(songId: Long): Flow<Result<List<Track>>>

    fun getIntelligenceSongs(songId: Long, playlistId: Long): Flow<Result<List<Track>>>

    // 获取当前登录用户的红心歌单 ID（带缓存）
    suspend fun getLikedPlaylistId(): Result<Long> = Result.failure(UnsupportedOperationException())

    fun getPersonalFmSongs(mode: PersonalFmMode = PersonalFmMode.DEFAULT): Flow<Result<List<Track>>>

    fun trashFmSong(songId: Long, playedSeconds: Long = 25L): Flow<Result<Unit>>

    // 打卡上报：开始播放时报，进「最近播放」；来源为歌单时以歌单 id 作容器，否则退回 songId
    fun reportStartPlay(songId: Long, source: PlaySource?): Flow<Result<Unit>>

    // 打卡上报：离开歌曲时报实际播放时长，涨「听歌排行」计数
    fun reportPlayEnd(songId: Long, playedSeconds: Long, source: PlaySource?): Flow<Result<Unit>>

    // 歌单播放记录写入本地后发出，供首页即时刷新最近播放
    val playlistRecorded: SharedFlow<Long>
}

// 云盘歌曲只取云盘原文件，其余网易歌曲走播放链接接口
fun PlaybackRepository.getPlaybackInfo(
    item: QueueItem,
    qualityOverride: String? = null
): Flow<Result<SongPlaybackInfo>> {
    val cloudFileId = item.cloudFileId
    return if (cloudFileId != null) {
        getCloudPlaybackInfo(item.songId, cloudFileId)
    } else {
        getSongPlaybackInfo(item.songId, qualityOverride, item.durationMs)
    }
}
