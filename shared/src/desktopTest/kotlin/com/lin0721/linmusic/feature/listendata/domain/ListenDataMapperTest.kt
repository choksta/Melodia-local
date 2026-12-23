package com.lin0721.linmusic.feature.listendata.domain

import com.lin0721.linmusic.feature.listendata.data.DayDurationDto
import com.lin0721.linmusic.feature.listendata.data.ListenDistributionBlockDto
import com.lin0721.linmusic.feature.listendata.data.ListenPeriodRequest
import com.lin0721.linmusic.feature.listendata.data.ListenReportData
import com.lin0721.linmusic.feature.listendata.data.ListenTimeBlockDto
import com.lin0721.linmusic.feature.listendata.data.TimePeriodDto
import com.lin0721.linmusic.feature.listendata.data.TodayRankData
import com.lin0721.linmusic.feature.listendata.data.TodaySongDto
import com.lin0721.linmusic.feature.listendata.data.TopLanguageBlockDto
import com.lin0721.linmusic.feature.listendata.data.TopLanguageSectionDto
import com.lin0721.linmusic.feature.listendata.data.TopSongBlockDto
import com.lin0721.linmusic.feature.listendata.data.TopSongSectionDto
import com.lin0721.linmusic.feature.listendata.data.TopStyleBlockDto
import com.lin0721.linmusic.feature.listendata.data.TopStyleSectionDto
import com.lin0721.linmusic.feature.listendata.data.YearItemDto
import com.lin0721.linmusic.feature.listendata.data.YearReportData
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenDataMapperTest {

    @Test
    fun `空周期报告正常映射并标记为空`() {
        val dto = ListenReportData(
            type = "week",
            startTime = 1000L,
            endTime = 2000L
        )
        val report = dto.toDomain(isWeek = true)

        assertTrue(report.isEmpty)
        assertEquals(1000L, report.startTime)
        assertEquals(2000L, report.endTime)
        assertEquals(0, report.playMinutes)
        assertEquals(-1, report.peakDayIndex)
        assertTrue(report.timePeriods.isEmpty())
        assertEquals("", report.genreName)
        assertNull(report.genrePercent)
        assertEquals(0, report.podcastMinutes)
    }

    @Test
    fun `报告字段映射包含峰值日时段占比曲风语种百分比和亮点类型`() {
        val dto = ListenReportData(
            type = "week",
            startTime = 10L,
            endTime = 20L,
            listenTimeBlock = ListenTimeBlockDto(
                playDuration = 100,
                playDurationText = "超越了85%的乐迷",
                circleTimePeriodDurations = listOf(
                    TimePeriodDto("night", 75),
                    TimePeriodDto("morning", 25)
                )
            ),
            listenTimeDistributionBlock = ListenDistributionBlockDto(
                listenDays = 3,
                durationDetails = listOf(
                    DayDurationDto("2026-12-13", 10),
                    DayDurationDto("2026-12-14", 60),
                    DayDurationDto("2026-12-15", 30)
                )
            ),
            topSongBlock = TopSongBlockDto(
                sections = listOf(
                    TopSongSectionDto(
                        type = "leastCollect",
                        songId = 1L,
                        songName = "宝藏歌",
                        picUrl = "https://example.com/1.jpg",
                        field = "宝藏挖掘",
                        text = "只有10人收藏"
                    )
                )
            ),
            topStyleBlock = TopStyleBlockDto(
                sections = listOf(TopStyleSectionDto(genreId = 9L, genreName = "流行", percent = "45"))
            ),
            topLanguageBlock = TopLanguageBlockDto(
                sections = listOf(TopLanguageSectionDto(language = "华语", playSongNum = 12, percent = "60%"))
            ),
            djListenDataBlock = null
        )

        val report = dto.toDomain(isWeek = true)

        assertFalse(report.isEmpty)
        assertEquals(1, report.peakDayIndex)
        assertEquals(25, report.timePeriods.first { it.key == "morning" }.sharePercent)
        assertEquals(75, report.timePeriods.first { it.key == "night" }.sharePercent)
        assertEquals("流行", report.genreName)
        assertEquals(45, report.genrePercent)
        assertEquals("华语", report.languageName)
        assertEquals(60, report.languagePercent)
        assertEquals("leastCollect", report.highlights.first().type)
        assertEquals(0, report.podcastMinutes)
        assertEquals(0, report.podcastEpisodes)
    }

    @Test
    fun `旧式曲风名与非法百分比容错处理`() {
        val dto = ListenReportData(
            topStyleBlock = TopStyleBlockDto(genreName = "摇滚"),
            topLanguageBlock = TopLanguageBlockDto(
                sections = listOf(TopLanguageSectionDto(language = "日语", percent = "invalid"))
            ),
            listenTimeBlock = ListenTimeBlockDto(
                circleTimePeriodDurations = listOf(TimePeriodDto("morning", 0))
            )
        )
        val report = dto.toDomain(isWeek = false)
        assertEquals("摇滚", report.genreName)
        assertNull(report.genrePercent)
        assertNull(report.languagePercent)
        assertEquals(0, report.timePeriods.first().sharePercent)

        assertEquals(100, parsePercentInt("120"))
        assertEquals(0, parsePercentInt("-5"))
        assertNull(parsePercentInt(" "))
    }

    @Test
    fun `今日歌曲保留最后播放时间且年度报告保留展示年份`() {
        val today = TodayRankData(
            songDTOs = listOf(TodaySongDto(songId = 7L, songName = "A", lastPlayTime = 1700000000000L))
        ).toDomain()
        assertEquals(1700000000000L, today.first().lastPlayTime)

        val yearReport = YearReportData(
            displayYear = 2025,
            yearItems = listOf(
                YearItemDto(year = 2025, playNum = 100, playDuration = 36000L),
                YearItemDto(year = 2024, playNum = 80, playDuration = 18000L)
            )
        ).toYearReport()
        assertEquals(2025, yearReport.displayYear)
        assertEquals(2, yearReport.stats.size)
    }

    @Test
    fun `请求体在启用 encodeDefaults 时仍省略 null 的 endTime`() {
        val json = Json { encodeDefaults = true }
        val withoutEndTime = json.encodeToString(ListenPeriodRequest("week"))
        assertFalse(withoutEndTime.contains("endTime"))

        val withEndTime = json.encodeToString(ListenPeriodRequest("week", 123456L))
        assertTrue(withEndTime.contains("\"endTime\":123456"))
    }
}
