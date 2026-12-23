package com.lin0721.linmusic.feature.listendata.domain

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.strings.ListenDataStrings
import com.lin0721.linmusic.feature.listendata.data.PERIOD_MONTH
import com.lin0721.linmusic.feature.listendata.data.PERIOD_WEEK
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// 接口周期以东八区零点为界，不跟随设备时区
val LISTEN_DATA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

// 翻页范围：0 为最近一个已完成周期，负数为更早的历史周期
const val WEEK_MIN_OFFSET = -7
const val MONTH_MIN_OFFSET = -10
const val PERIOD_MAX_OFFSET = 0

data class ListenPeriodRange(
    val period: String,
    val offset: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val startTimeMillis: Long,
    val endTimeMillis: Long
)

fun listenPeriodOffsetBounds(period: String): IntRange = when (period) {
    PERIOD_WEEK -> WEEK_MIN_OFFSET..PERIOD_MAX_OFFSET
    PERIOD_MONTH -> MONTH_MIN_OFFSET..PERIOD_MAX_OFFSET
    else -> PERIOD_MAX_OFFSET..PERIOD_MAX_OFFSET
}

fun clampListenPeriodOffset(period: String, offset: Int): Int {
    val bounds = listenPeriodOffsetBounds(period)
    return offset.coerceIn(bounds.first, bounds.last)
}

// 给定周期类型与偏移量，计算已完成的周期起止日期及东八区 00:00 毫秒时间戳
fun resolveListenPeriod(
    period: String,
    offset: Int,
    today: LocalDate = LocalDate.now(LISTEN_DATA_ZONE)
): ListenPeriodRange {
    val safeOffset = clampListenPeriodOffset(period, offset)
    val (startDate, endDate) = when (period) {
        PERIOD_WEEK -> {
            // 接口一周为周日到周六；当天若为周六也尚未结束，需回退到上一周六
            val daysSinceCompletedSaturday = (today.dayOfWeek.value % 7) + 1L
            val end = today.minusDays(daysSinceCompletedSaturday).plusWeeks(safeOffset.toLong())
            val start = end.minusDays(6L)
            start to end
        }
        PERIOD_MONTH -> {
            val targetMonth = YearMonth.from(today).minusMonths(1L).plusMonths(safeOffset.toLong())
            targetMonth.atDay(1) to targetMonth.atEndOfMonth()
        }
        else -> {
            val end = today.minusDays(1L)
            end to end
        }
    }
    val startMillis = startDate.atStartOfDay(LISTEN_DATA_ZONE).toInstant().toEpochMilli()
    val endMillis = endDate.atStartOfDay(LISTEN_DATA_ZONE).toInstant().toEpochMilli()
    return ListenPeriodRange(
        period = period,
        offset = safeOffset,
        startDate = startDate,
        endDate = endDate,
        startTimeMillis = startMillis,
        endTimeMillis = endMillis
    )
}

// 周期显示名：offset 0 显示「上周 / 上月」，历史期优先使用接口返回的起止毫秒
fun formatListenPeriodLabel(
    period: String,
    offset: Int,
    startTimeMillis: Long,
    endTimeMillis: Long,
    fallbackRange: ListenPeriodRange? = null,
    strings: ListenDataStrings = AppI18n.current.social.listenData
): String {
    if (offset == 0) {
        return when (period) {
            PERIOD_WEEK -> strings.periodLastWeek
            PERIOD_MONTH -> strings.periodLastMonth
            else -> ""
        }
    }
    val (startDate, endDate) = if (startTimeMillis > 0L && endTimeMillis > 0L) {
        val start = Instant.ofEpochMilli(startTimeMillis).atZone(LISTEN_DATA_ZONE).toLocalDate()
        val end = Instant.ofEpochMilli(endTimeMillis).atZone(LISTEN_DATA_ZONE).toLocalDate()
        start to end
    } else if (fallbackRange != null) {
        fallbackRange.startDate to fallbackRange.endDate
    } else {
        return when (period) {
            PERIOD_WEEK -> strings.periodLastWeek
            PERIOD_MONTH -> strings.periodLastMonth
            else -> ""
        }
    }
    return if (startDate.year == endDate.year) {
        strings.periodDateRange(
            startMonth = startDate.monthValue,
            startDay = startDate.dayOfMonth,
            endMonth = endDate.monthValue,
            endDay = endDate.dayOfMonth
        )
    } else {
        strings.periodDateRangeCrossYear(
            startYear = startDate.year,
            startMonth = startDate.monthValue,
            startDay = startDate.dayOfMonth,
            endYear = endDate.year,
            endMonth = endDate.monthValue,
            endDay = endDate.dayOfMonth
        )
    }
}
