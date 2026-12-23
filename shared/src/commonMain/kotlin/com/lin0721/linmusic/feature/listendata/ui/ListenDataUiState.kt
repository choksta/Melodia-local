package com.lin0721.linmusic.feature.listendata.ui

import com.lin0721.linmusic.core.i18n.strings.ListenDataStrings
import com.lin0721.linmusic.feature.listendata.data.PERIOD_MONTH
import com.lin0721.linmusic.feature.listendata.data.PERIOD_WEEK
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.SongRank
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.YearStat
import com.lin0721.linmusic.feature.listendata.domain.listenPeriodOffsetBounds

// 四个时间范围。今日与年度的数据源和周月完全不同，页面结构随之变化
enum class ListenTab {
    TODAY,
    WEEK,
    MONTH,
    YEAR;

    val periodKey: String?
        get() = when (this) {
            WEEK -> PERIOD_WEEK
            MONTH -> PERIOD_MONTH
            TODAY, YEAR -> null
        }

    fun localizedLabel(strings: ListenDataStrings): String = when (this) {
        TODAY -> strings.tabToday
        WEEK -> strings.tabWeek
        MONTH -> strings.tabMonth
        YEAR -> strings.tabYear
    }
}

// 当前 Tab 的内容。累计时长跨 Tab 共用，放在外层状态里
sealed interface ListenDataContent {
    data object Loading : ListenDataContent

    data class Today(val songs: List<TodaySong>) : ListenDataContent

    // 报告与排行分属两个接口，只挂一个时另一个为 null，对应区块隐藏
    data class Period(
        val report: ListenReport?,
        val rank: SongRank?,
        val offset: Int = 0,
        val periodLabel: String = "",
        val dailyAverageMinutes: Int? = null,
        val vsPreviousPercent: Int? = null
    ) : ListenDataContent

    data class Year(
        val stats: List<YearStat>,
        val displayYear: Int = 0,
        val currentYearStat: YearStat? = null,
        val previousYearStat: YearStat? = null,
        val vsPreviousPercent: Int? = null
    ) : ListenDataContent

    data class Error(val message: String) : ListenDataContent
}

data class ListenDataUiState(
    val totalSeconds: Long = 0,
    val selectedTab: ListenTab = ListenTab.WEEK,
    val periodOffsets: Map<ListenTab, Int> = mapOf(
        ListenTab.WEEK to 0,
        ListenTab.MONTH to 0
    ),
    val content: ListenDataContent = ListenDataContent.Loading
) {
    fun offsetOf(tab: ListenTab): Int = periodOffsets[tab] ?: 0

    val currentOffset: Int
        get() = offsetOf(selectedTab)

    val canPrev: Boolean
        get() {
            val period = selectedTab.periodKey ?: return false
            val bounds = listenPeriodOffsetBounds(period)
            return currentOffset > bounds.first
        }

    val canNext: Boolean
        get() {
            val period = selectedTab.periodKey ?: return false
            val bounds = listenPeriodOffsetBounds(period)
            return currentOffset < bounds.last
        }
}
