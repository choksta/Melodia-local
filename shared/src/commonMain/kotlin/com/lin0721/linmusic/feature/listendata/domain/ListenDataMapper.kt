package com.lin0721.linmusic.feature.listendata.domain

import com.lin0721.linmusic.feature.listendata.data.ListenReportData
import com.lin0721.linmusic.feature.listendata.data.SongPlayRankData
import com.lin0721.linmusic.feature.listendata.data.TodayRankData
import com.lin0721.linmusic.feature.listendata.data.YearReportData

private const val MONTH_LABEL_STEP = 5

// 解析接口百分比字符串（如 "45" 或 "45%"）
internal fun parsePercentInt(raw: String): Int? {
    val cleaned = raw.trim().removeSuffix("%").trim()
    if (cleaned.isEmpty()) return null
    val value = cleaned.toIntOrNull() ?: return null
    return value.coerceIn(0, 100)
}

// DTO → 领域模型。isWeek 决定每日横轴标星期几还是日期
fun ListenReportData.toDomain(isWeek: Boolean): ListenReport {
    val timeBlock = listenTimeBlock
    val distribution = listenTimeDistributionBlock
    val dailyDurations = distribution?.durationDetails.orEmpty().mapIndexed { index, detail ->
        DayDuration(
            // 周视图七天逐个标星期；月视图三十天挤不下，每五天留一个刻度
            label = when {
                isWeek -> weekdayLabel(detail.period)
                index % MONTH_LABEL_STEP == 0 -> monthDayLabel(detail.period)
                else -> ""
            },
            fullLabel = if (isWeek) fullWeekdayLabel(detail.period)
            else fullMonthDayLabel(detail.period),
            minutes = detail.duration
        )
    }
    val peakMinutes = dailyDurations.maxOfOrNull { it.minutes } ?: 0
    val peakDayIndex = if (peakMinutes > 0) {
        dailyDurations.indexOfFirst { it.minutes == peakMinutes }
    } else {
        -1
    }

    val rawPeriods = timeBlock?.circleTimePeriodDurations.orEmpty()
    val totalPeriodMinutes = rawPeriods.sumOf { it.duration.coerceAtLeast(0) }
    val timePeriods = rawPeriods
        .sortedBy { periodSortIndex(it.period) }
        .map {
            val safeMinutes = it.duration.coerceAtLeast(0)
            TimePeriod(
                key = it.period,
                label = periodLabel(it.period),
                minutes = safeMinutes,
                sharePercent = if (totalPeriodMinutes > 0) safeMinutes * 100 / totalPeriodMinutes else 0
            )
        }

    val topStyle = topStyleBlock?.sections?.firstOrNull()
    val genreName = topStyle?.genreName?.takeIf { it.isNotBlank() }
        ?: topStyleBlock?.genreName.orEmpty()
    val genrePercent = topStyle?.percent?.let(::parsePercentInt)

    val topLanguage = topLanguageBlock?.sections?.firstOrNull()
    val languageName = topLanguage?.language.orEmpty()
    val languagePercent = topLanguage?.percent?.let(::parsePercentInt)

    return ListenReport(
        startTime = startTime,
        endTime = endTime,
        playMinutes = timeBlock?.playDuration ?: 0,
        beyondPercentText = cleanBeyondPercentText(timeBlock?.playDurationText.orEmpty()),
        achievementTitle = distribution?.achievementTitle?.mainTitle.orEmpty(),
        achievementSubtitle = distribution?.achievementTitle?.subTitle.orEmpty(),
        listenDays = distribution?.listenDays ?: 0,
        wallpaperUrls = wallpaperBlock?.picUrls.orEmpty().filter { it.isNotBlank() },
        songCount = wallpaperBlock?.songCount ?: 0,
        highlights = topSongBlock?.sections.orEmpty()
            .filter { it.songName.isNotBlank() }
            .map {
                Highlight(
                    songId = it.songId,
                    songName = it.songName,
                    coverUrl = it.picUrl,
                    label = it.field,
                    valueText = it.text,
                    type = it.type
                )
            },
        dailyDurations = dailyDurations,
        peakDayIndex = peakDayIndex,
        timePeriods = timePeriods,
        topArtists = topArtistBlock?.sections.orEmpty().map {
            TopArtist(
                id = it.artistId,
                name = it.artistName,
                coverUrl = it.picUrl,
                countText = it.text
            )
        },
        genreName = genreName,
        genrePercent = genrePercent,
        ageLabel = ageLabel(topAgeBlock?.sections?.firstOrNull()?.age.orEmpty()),
        languageName = languageName,
        languagePercent = languagePercent,
        vipItems = vipBlock?.sections.orEmpty().map {
            VipItem(field = it.field, mainText = it.mainText, subText = it.subText)
        },
        podcastMinutes = djListenDataBlock?.podcastPlayDuration ?: 0,
        podcastEpisodes = djListenDataBlock?.podcastEpNum ?: 0,
        friendsListening = friendsListenBlock?.items.orEmpty().map {
            FriendListening(
                userId = it.userId,
                username = it.username,
                avatarUrl = it.userAvatar,
                songName = it.songName,
                playCount = it.playCount
            )
        },
        friendKeywords = friendsKeywordBlock?.items.orEmpty()
            .map { it.title }
            .filter { it.isNotBlank() }
    )
}

fun SongPlayRankData.toDomain(): SongRank = SongRank(
    totalCount = songCount,
    songs = songItems.map {
        RankSong(
            id = it.songId,
            name = it.songName,
            artistName = it.artists.joinToString(" / ") { artist -> artist.artistName },
            coverUrl = it.picUrl,
            playCount = it.playCount
        )
    }
)

fun TodayRankData.toDomain(): List<TodaySong> = songDTOs.map {
    TodaySong(
        id = it.songId,
        name = it.songName,
        artistName = it.artists.joinToString(" / ") { artist -> artist.artistName },
        coverUrl = it.picUrl,
        lastPlayTime = it.lastPlayTime
    )
}

fun YearReportData.toYearReport(): YearReport {
    val stats = toDomain()
    val resolvedDisplayYear = if (displayYear > 0) displayYear else stats.maxOfOrNull { it.year } ?: 0
    return YearReport(displayYear = resolvedDisplayYear, stats = stats)
}

fun YearReportData.toDomain(): List<YearStat> = yearItems.map {
    YearStat(
        year = it.year,
        playCount = it.playNum,
        durationSeconds = it.playDuration
    )
}
