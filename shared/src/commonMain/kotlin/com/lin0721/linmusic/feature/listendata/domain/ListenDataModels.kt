package com.lin0721.linmusic.feature.listendata.domain

// 周/月收听报告，各块缺失时对应集合为空、文本为空串，由 UI 决定是否隐藏
data class ListenReport(
    // 周期起止毫秒（来自接口顶层字段）
    val startTime: Long = 0,
    val endTime: Long = 0,
    // 分钟，不含播客
    val playMinutes: Int,
    // 清洗后的百分比文案，服务端原文不可用时为空
    val beyondPercentText: String,
    val achievementTitle: String,
    val achievementSubtitle: String,
    val listenDays: Int,
    // 本周期听过的歌曲封面，用作概览区背景墙
    val wallpaperUrls: List<String>,
    val songCount: Int,
    val highlights: List<Highlight>,
    val dailyDurations: List<DayDuration>,
    // 峰值日在 dailyDurations 中的下标，无收听或无数据时为 -1
    val peakDayIndex: Int = -1,
    val timePeriods: List<TimePeriod>,
    val topArtists: List<TopArtist>,
    val genreName: String,
    val genrePercent: Int? = null,
    val ageLabel: String,
    val languageName: String,
    val languagePercent: Int? = null,
    val vipItems: List<VipItem>,
    val podcastMinutes: Int,
    val podcastEpisodes: Int,
    val friendsListening: List<FriendListening>,
    val friendKeywords: List<String>
) {
    // 空周期：接口只返回起止范围，没有任何收听块
    val isEmpty: Boolean
        get() = playMinutes <= 0 &&
            songCount <= 0 &&
            listenDays <= 0 &&
            highlights.isEmpty() &&
            dailyDurations.isEmpty() &&
            timePeriods.isEmpty() &&
            topArtists.isEmpty() &&
            wallpaperUrls.isEmpty()
}

// 服务端编排好的亮点，label 与 valueText 均为其现成文案（「最多收听」「12次」）
data class Highlight(
    val songId: Long,
    val songName: String,
    val coverUrl: String,
    val label: String,
    val valueText: String,
    // 服务端亮点类型（favoriteSong / firstLike / leastCollect 等，不固定）
    val type: String = ""
)

data class DayDuration(
    // 横轴刻度文案。月视图柱子密集，只在间隔位置给值，其余为空串
    val label: String,
    // 选中该柱时展示的完整日期，横轴留空的日子也有
    val fullLabel: String,
    val minutes: Int
)

data class TimePeriod(
    // 服务端原值（morning / deep_night 等），UI 据此选图标
    val key: String,
    val label: String,
    val minutes: Int,
    // 占全部时段时长的百分比（0..100）
    val sharePercent: Int = 0
)

data class TopArtist(
    val id: Long,
    val name: String,
    val coverUrl: String,
    // 形如「26次」，服务端已组装好
    val countText: String
)

data class VipItem(
    val field: String,
    val mainText: String,
    val subText: String
)

data class FriendListening(
    val userId: Long,
    val username: String,
    val avatarUrl: String,
    val songName: String,
    val playCount: Int
)

// 周/月播放排行
data class SongRank(
    val totalCount: Int,
    val songs: List<RankSong>
)

data class RankSong(
    val id: Long,
    val name: String,
    val artistName: String,
    val coverUrl: String,
    val playCount: Int
)

// 今日播放
data class TodaySong(
    val id: Long,
    val name: String,
    val artistName: String,
    val coverUrl: String,
    val lastPlayTime: Long = 0
)

// 历年收听汇总，含服务端指定的最新展示年份（不含未结束的当年）
data class YearReport(
    val displayYear: Int,
    val stats: List<YearStat>
)

// 历年收听
data class YearStat(
    val year: Int,
    val playCount: Int,
    val durationSeconds: Long
)
