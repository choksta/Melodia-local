package com.lin0721.linmusic.feature.listendata.ui

import com.lin0721.linmusic.core.listentogether.TestController
import com.lin0721.linmusic.feature.listendata.data.ListenDataRepository
import com.lin0721.linmusic.feature.listendata.data.PERIOD_WEEK
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.SongRank
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.YearReport
import com.lin0721.linmusic.feature.listendata.domain.YearStat
import com.lin0721.linmusic.feature.listendata.domain.resolveListenPeriod
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListenDataViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val fixedToday = LocalDate.of(2026, 12, 21)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun reportOf(minutes: Int, listenDays: Int = 5, startTime: Long = 0L, endTime: Long = 0L) =
        ListenReport(
            startTime = startTime,
            endTime = endTime,
            playMinutes = minutes,
            beyondPercentText = "",
            achievementTitle = "",
            achievementSubtitle = "",
            listenDays = listenDays,
            wallpaperUrls = emptyList(),
            songCount = 10,
            highlights = emptyList(),
            dailyDurations = emptyList(),
            peakDayIndex = -1,
            timePeriods = emptyList(),
            topArtists = emptyList(),
            genreName = "",
            ageLabel = "",
            languageName = "",
            vipItems = emptyList(),
            podcastMinutes = 0,
            podcastEpisodes = 0,
            friendsListening = emptyList(),
            friendKeywords = emptyList()
        )

    private class FakeListenDataRepository : ListenDataRepository {
        val reportCalls = mutableListOf<Pair<String, Long?>>()
        val rankCalls = mutableListOf<Pair<String, Long?>>()
        var totalDuration: Result<Long> = Result.success(7200L)
        var todaySongs: Result<List<TodaySong>> = Result.success(emptyList())
        var yearReport: Result<YearReport> = Result.success(YearReport(0, emptyList()))
        var reportHandler: suspend (String, Long?) -> Result<ListenReport> = { _, _ ->
            Result.failure(IOException("missing report"))
        }
        var rankHandler: suspend (String, Long?) -> Result<SongRank> = { _, _ ->
            Result.success(SongRank(0, emptyList()))
        }

        override fun getTotalDuration(): Flow<Result<Long>> = flowOf(totalDuration)
        override fun getTodaySongs(): Flow<Result<List<TodaySong>>> = flowOf(todaySongs)
        override fun getSongRank(period: String, endTime: Long?): Flow<Result<SongRank>> = flow {
            rankCalls += period to endTime
            emit(rankHandler(period, endTime))
        }
        override fun getReport(period: String, endTime: Long?): Flow<Result<ListenReport>> = flow {
            reportCalls += period to endTime
            emit(reportHandler(period, endTime))
        }
        override fun getYearReport(): Flow<Result<YearReport>> = flowOf(yearReport)
    }

    @Test
    fun `初始加载计算日均和比上一期并支持翻页复用缓存`() = runTest(dispatcher) {
        val weekMinus1End = resolveListenPeriod(PERIOD_WEEK, -1, fixedToday).endTimeMillis
        val weekMinus2End = resolveListenPeriod(PERIOD_WEEK, -2, fixedToday).endTimeMillis
        val repo = FakeListenDataRepository().apply {
            reportHandler = { _, endTime ->
                when (endTime) {
                    null -> Result.success(reportOf(minutes = 300, listenDays = 6))
                    weekMinus1End -> Result.success(reportOf(minutes = 200, listenDays = 5))
                    weekMinus2End -> Result.success(reportOf(minutes = 100, listenDays = 4))
                    else -> Result.success(reportOf(minutes = 0, listenDays = 0))
                }
            }
        }

        val vm = ListenDataViewModel(repo, TestController(), testResourceProvider, todayProvider = { fixedToday })
        runCurrent()

        val initial = vm.uiState.value.content as ListenDataContent.Period
        assertEquals(0, initial.offset)
        assertEquals(50, initial.dailyAverageMinutes)
        assertEquals(50, initial.vsPreviousPercent)
        assertTrue(vm.uiState.value.canPrev)
        assertFalse(vm.uiState.value.canNext)

        // offset 0 向前越界（nextPeriod）应无动作
        val callsBefore = repo.reportCalls.size
        vm.nextPeriod()
        runCurrent()
        assertEquals(0, vm.uiState.value.currentOffset)
        assertEquals(callsBefore, repo.reportCalls.size)

        // 翻到 -1，本期报告命中之前已缓存的上一期，仅补请求 -2 报告与 -1 排行
        vm.prevPeriod()
        runCurrent()
        val prev = vm.uiState.value.content as ListenDataContent.Period
        assertEquals(-1, prev.offset)
        assertEquals(40, prev.dailyAverageMinutes)
        assertEquals(100, prev.vsPreviousPercent)
        assertEquals(listOf(null, weekMinus1End, weekMinus2End), repo.reportCalls.map { it.second })

        // 再翻回 0 直接命中页面缓存，不再打接口
        val callsBeforeBack = repo.reportCalls.size
        vm.nextPeriod()
        runCurrent()
        assertEquals(0, vm.uiState.value.currentOffset)
        assertEquals(callsBeforeBack, repo.reportCalls.size)
    }

    @Test
    fun `上一期失败只隐藏对比百分比而不影响本期展示`() = runTest(dispatcher) {
        val repo = FakeListenDataRepository().apply {
            reportHandler = { _, endTime ->
                if (endTime == null) Result.success(reportOf(minutes = 120, listenDays = 3))
                else Result.failure(IOException("prev failed"))
            }
        }

        val vm = ListenDataViewModel(repo, TestController(), testResourceProvider, todayProvider = { fixedToday })
        runCurrent()

        val content = vm.uiState.value.content as ListenDataContent.Period
        assertEquals(40, content.dailyAverageMinutes)
        assertNull(content.vsPreviousPercent)
    }

    @Test
    fun `报告与排行仅在全部失败时进入错误态且失败不入缓存`() = runTest(dispatcher) {
        val repo = FakeListenDataRepository().apply {
            reportHandler = { _, _ -> Result.failure(IOException("report down")) }
            rankHandler = { _, _ -> Result.failure(IOException("rank down")) }
        }

        val vm = ListenDataViewModel(repo, TestController(), testResourceProvider, todayProvider = { fixedToday })
        runCurrent()
        assertTrue(vm.uiState.value.content is ListenDataContent.Error)

        // 恢复后重试应重新请求
        repo.rankHandler = { _, _ -> Result.success(SongRank(3, emptyList())) }
        vm.retry()
        runCurrent()
        assertTrue(vm.uiState.value.content is ListenDataContent.Period)
    }

    @Test
    fun `年度汇总按 displayYear 对比前一年`() = runTest(dispatcher) {
        val repo = FakeListenDataRepository().apply {
            reportHandler = { _, _ -> Result.success(reportOf(100)) }
            yearReport = Result.success(
                YearReport(
                    displayYear = 2025,
                    stats = listOf(
                        YearStat(2025, playCount = 200, durationSeconds = 1500L),
                        YearStat(2024, playCount = 100, durationSeconds = 1000L)
                    )
                )
            )
        }

        val vm = ListenDataViewModel(repo, TestController(), testResourceProvider, todayProvider = { fixedToday })
        runCurrent()
        vm.selectTab(ListenTab.YEAR)
        runCurrent()

        val year = vm.uiState.value.content as ListenDataContent.Year
        assertEquals(2025, year.displayYear)
        assertEquals(1500L, year.currentYearStat?.durationSeconds)
        assertEquals(1000L, year.previousYearStat?.durationSeconds)
        assertEquals(50, year.vsPreviousPercent)
    }

    @Test
    fun `切走 Tab 后旧请求晚到不覆盖新状态`() = runTest(dispatcher) {
        val slowReport = CompletableDeferred<Result<ListenReport>>()
        val slowRank = CompletableDeferred<Result<SongRank>>()
        val repo = FakeListenDataRepository().apply {
            reportHandler = { _, endTime ->
                if (endTime == null) slowReport.await() else Result.success(reportOf(50))
            }
            rankHandler = { _, _ -> slowRank.await() }
            todaySongs = Result.success(listOf(TodaySong(1L, "今日歌", "歌手", "", 100L)))
        }

        val vm = ListenDataViewModel(repo, TestController(), testResourceProvider, todayProvider = { fixedToday })
        runCurrent()
        vm.selectTab(ListenTab.TODAY)
        runCurrent()

        slowReport.complete(Result.success(reportOf(999)))
        slowRank.complete(Result.success(SongRank(1, emptyList())))
        runCurrent()

        assertEquals(ListenTab.TODAY, vm.uiState.value.selectedTab)
        assertTrue(vm.uiState.value.content is ListenDataContent.Today)
    }
}
