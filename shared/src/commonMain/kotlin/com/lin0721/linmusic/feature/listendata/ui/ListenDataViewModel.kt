package com.lin0721.linmusic.feature.listendata.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.songquality.SongQualityCache
import com.lin0721.linmusic.feature.listendata.data.ListenDataRepository
import com.lin0721.linmusic.feature.listendata.data.PERIOD_MONTH
import com.lin0721.linmusic.feature.listendata.data.PERIOD_WEEK
import com.lin0721.linmusic.feature.listendata.domain.LISTEN_DATA_ZONE
import com.lin0721.linmusic.feature.listendata.domain.ListenPeriodRange
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.clampListenPeriodOffset
import com.lin0721.linmusic.feature.listendata.domain.formatListenPeriodLabel
import com.lin0721.linmusic.feature.listendata.domain.resolveListenPeriod
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val TAG = "ListenDataViewModel"

class ListenDataViewModel(
    private val repository: ListenDataRepository,
    val playerManager: PlaybackController,
    private val resourceProvider: ResourceProvider,
    private val songQualityCache: SongQualityCache? = null,
    private val todayProvider: () -> LocalDate = { LocalDate.now(LISTEN_DATA_ZONE) }
) : ViewModel() {

    private data class CacheKey(val tab: ListenTab, val offset: Int)

    private val _uiState = MutableStateFlow(ListenDataUiState())
    val uiState: StateFlow<ListenDataUiState> = _uiState.asStateFlow()

    // 按 (tab, offset) 缓存页面内容，来回切换不重复打接口
    private val cache = mutableMapOf<CacheKey, ListenDataContent>()

    // 报告单独缓存，翻页时上一期可直接复用
    private val reportCache = mutableMapOf<CacheKey, ListenReport>()

    init {
        loadTotalDuration()
        selectTab(ListenTab.WEEK)
    }

    fun selectTab(tab: ListenTab) {
        val offset = _uiState.value.offsetOf(tab)
        val key = CacheKey(tab, offset)
        val cached = cache[key]
        _uiState.update { it.copy(selectedTab = tab, content = cached ?: ListenDataContent.Loading) }
        if (cached == null) loadTab(tab, offset)
    }

    fun prevPeriod() {
        stepPeriod(-1)
    }

    fun nextPeriod() {
        stepPeriod(1)
    }

    private fun stepPeriod(delta: Int) {
        val state = _uiState.value
        val tab = state.selectedTab
        val period = tab.periodKey ?: return
        val currentOffset = state.offsetOf(tab)
        val targetOffset = clampListenPeriodOffset(period, currentOffset + delta)
        if (targetOffset == currentOffset) return

        val key = CacheKey(tab, targetOffset)
        val cached = cache[key]
        _uiState.update {
            it.copy(
                periodOffsets = it.periodOffsets + (tab to targetOffset),
                content = cached ?: ListenDataContent.Loading
            )
        }
        if (cached == null) loadTab(tab, targetOffset)
    }

    fun retry() {
        val state = _uiState.value
        val tab = state.selectedTab
        val offset = state.offsetOf(tab)
        val key = CacheKey(tab, offset)
        cache.remove(key)
        reportCache.remove(key)
        _uiState.update { it.copy(content = ListenDataContent.Loading) }
        if (state.totalSeconds == 0L) loadTotalDuration()
        loadTab(tab, offset)
    }

    // 以当前 Tab 的歌曲列表为队列，从点击项开始播
    fun playSongAt(index: Int) {
        val queue = when (val content = _uiState.value.content) {
            is ListenDataContent.Today -> content.songs.map {
                QueueItem(it.id, it.name, it.artistName, it.coverUrl)
            }
            is ListenDataContent.Period -> content.rank?.songs.orEmpty().map {
                QueueItem(it.id, it.name, it.artistName, it.coverUrl)
            }
            else -> emptyList()
        }
        if (index !in queue.indices) return
        playerManager.playQueue(queue, index, "听歌数据")
    }

    fun addToPlayNext(songId: Long, name: String, artistName: String, coverUrl: String) {
        playerManager.addToPlayNext(listOf(QueueItem(songId, name, artistName, coverUrl)))
    }

    // 亮点卡点播。报告块不带歌手信息，能在排行里找到就走排行那条完整数据
    fun playHighlight(songId: Long) {
        val content = _uiState.value.content as? ListenDataContent.Period ?: return
        val index = content.rank?.songs.orEmpty().indexOfFirst { it.id == songId }
        if (index >= 0) {
            playSongAt(index)
            return
        }
        val highlight = content.report?.highlights?.firstOrNull { it.songId == songId } ?: return
        playerManager.playQueue(
            listOf(QueueItem(highlight.songId, highlight.songName, "", highlight.coverUrl)),
            0,
            "听歌数据"
        )
    }

    // 累计时长独立于 Tab，失败也不阻断页面主体
    private fun loadTotalDuration() {
        viewModelScope.launch {
            runCatchingCancellable { repository.getTotalDuration().first() }
                .getOrNull()
                ?.onSuccess { seconds -> _uiState.update { it.copy(totalSeconds = seconds) } }
                ?.onFailure { AppLogger.w(TAG, "累计收听时长加载失败", it) }
        }
    }

    private fun loadTab(tab: ListenTab, offset: Int) {
        val key = CacheKey(tab, offset)
        viewModelScope.launch {
            val content = when (tab) {
                ListenTab.TODAY -> loadToday()
                ListenTab.WEEK -> loadPeriod(tab, PERIOD_WEEK, offset)
                ListenTab.MONTH -> loadPeriod(tab, PERIOD_MONTH, offset)
                ListenTab.YEAR -> loadYear()
            }
            // 失败态不入缓存，下次切回来重新请求
            if (content !is ListenDataContent.Error) cache[key] = content
            // 期间可能已切走 Tab 或翻页，只在仍停留于原 (tab, offset) 时落状态
            _uiState.update {
                if (it.selectedTab == tab && it.offsetOf(tab) == offset) {
                    it.copy(content = content)
                } else {
                    it
                }
            }
        }
    }

    private suspend fun loadToday(): ListenDataContent =
        fetch("今日播放") { repository.getTodaySongs().first() }
            .fold(
                onSuccess = { songs ->
                    songQualityCache?.prefetchIds(songs.map { it.id })
                    ListenDataContent.Today(songs)
                },
                onFailure = { ListenDataContent.Error(it.toUserMessage(resourceProvider)) }
            )

    private suspend fun loadPeriod(tab: ListenTab, period: String, offset: Int): ListenDataContent = coroutineScope {
        val currentRange = resolveListenPeriod(period, offset, todayProvider())
        // offset 0 不传 endTime，直接走接口默认的「上一个完整周期」
        val requestEndTime = if (offset == 0) null else currentRange.endTimeMillis
        val currentKey = CacheKey(tab, offset)
        val prevKey = CacheKey(tab, offset - 1)
        val prevEndTime = previousPeriodEndTime(period, currentRange)

        val cachedCurrentReport = reportCache[currentKey]
        val reportDeferred = async {
            if (cachedCurrentReport != null) {
                Result.success(cachedCurrentReport)
            } else {
                fetch("收听报告") { repository.getReport(period, requestEndTime).first() }
            }
        }
        val rankDeferred = async {
            fetch("播放排行") { repository.getSongRank(period, requestEndTime).first() }
        }
        val cachedPrevReport = reportCache[prevKey]
        val prevReportDeferred = async {
            if (cachedPrevReport != null) {
                Result.success(cachedPrevReport)
            } else {
                fetch("上一期收听报告") { repository.getReport(period, prevEndTime).first() }
            }
        }

        val report = reportDeferred.await().onSuccess { reportCache[currentKey] = it }
        val rank = rankDeferred.await()
        // 上一期失败只让对比百分比为空，不影响本期展示
        val prevReport = prevReportDeferred.await().onSuccess { reportCache[prevKey] = it }.getOrNull()

        // 两个主接口都挂了才算失败，只挂一个时另一半照常展示
        if (report.isFailure && rank.isFailure) {
            val cause = report.exceptionOrNull() ?: rank.exceptionOrNull()
            return@coroutineScope ListenDataContent.Error(
                cause?.toUserMessage(resourceProvider) ?: AppI18n.current.social.listenData.loadFailed
            )
        }

        val reportData = report.getOrNull()
        val rankData = rank.getOrNull()
        rankData?.songs?.takeIf { it.isNotEmpty() }?.let { songs ->
            songQualityCache?.prefetchIds(songs.map { it.id })
        }

        val dailyAverage = reportData?.takeIf { it.listenDays > 0 }?.let {
            it.playMinutes / it.listenDays
        }
        val vsPrevious = computePercentChange(
            current = reportData?.takeUnless { it.isEmpty }?.playMinutes?.toLong(),
            previous = prevReport?.takeUnless { it.isEmpty }?.playMinutes?.toLong()
        )
        val periodLabel = formatListenPeriodLabel(
            period = period,
            offset = offset,
            startTimeMillis = reportData?.startTime ?: 0L,
            endTimeMillis = reportData?.endTime ?: 0L,
            fallbackRange = currentRange
        )

        ListenDataContent.Period(
            report = reportData,
            rank = rankData,
            offset = offset,
            periodLabel = periodLabel,
            dailyAverageMinutes = dailyAverage,
            vsPreviousPercent = vsPrevious
        )
    }

    private suspend fun loadYear(): ListenDataContent =
        fetch("历年收听") { repository.getYearReport().first() }
            .fold(
                onSuccess = { yearReport ->
                    val currentStat = yearReport.stats.firstOrNull { it.year == yearReport.displayYear }
                    val previousStat = if (yearReport.displayYear > 0) {
                        yearReport.stats.firstOrNull { it.year == yearReport.displayYear - 1 }
                    } else {
                        null
                    }
                    val vsPrevious = computePercentChange(
                        current = currentStat?.durationSeconds,
                        previous = previousStat?.durationSeconds
                    )
                    ListenDataContent.Year(
                        stats = yearReport.stats,
                        displayYear = yearReport.displayYear,
                        currentYearStat = currentStat,
                        previousYearStat = previousStat,
                        vsPreviousPercent = vsPrevious
                    )
                },
                onFailure = { ListenDataContent.Error(it.toUserMessage(resourceProvider)) }
            )

    private fun previousPeriodEndTime(period: String, currentRange: ListenPeriodRange): Long {
        val prevEndDate = when (period) {
            PERIOD_WEEK -> currentRange.endDate.minusWeeks(1L)
            PERIOD_MONTH -> YearMonth.from(currentRange.endDate).minusMonths(1L).atEndOfMonth()
            else -> currentRange.endDate.minusDays(1L)
        }
        return prevEndDate.atStartOfDay(LISTEN_DATA_ZONE).toInstant().toEpochMilli()
    }

    private fun computePercentChange(current: Long?, previous: Long?): Int? {
        if (current == null || previous == null || previous <= 0L) return null
        return ((current - previous) * 100.0 / previous).roundToInt()
    }

    // 单个请求的异常兜底，避免并行分支里任一抛出后另一半结果一起丢失
    private suspend fun <T> fetch(label: String, block: suspend () -> Result<T>): Result<T> =
        runCatchingCancellable { block() }
            .getOrElse { e ->
                AppLogger.w(TAG, "$label 加载异常", e)
                Result.failure(e)
            }
            .onFailure { AppLogger.w(TAG, "$label 加载失败", it) }
}
