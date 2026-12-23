package com.lin0721.linmusic.feature.listendata.domain

import com.lin0721.linmusic.core.i18n.ZhCnStrings
import com.lin0721.linmusic.feature.listendata.data.PERIOD_MONTH
import com.lin0721.linmusic.feature.listendata.data.PERIOD_WEEK
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class ListenPeriodTest {

    private fun shanghaiStartMillis(year: Int, month: Int, day: Int): Long =
        ZonedDateTime.of(year, month, day, 0, 0, 0, 0, LISTEN_DATA_ZONE).toInstant().toEpochMilli()

    @Test
    fun `周报默认取上一个完整周且周日起始周六结束`() {
        // 2026-12-21 为周一，上一个完整周为 12-13(周日) ~ 12-19(周六)
        val mondayRange = resolveListenPeriod(PERIOD_WEEK, 0, LocalDate.of(2026, 12, 21))
        assertEquals(LocalDate.of(2026, 12, 13), mondayRange.startDate)
        assertEquals(LocalDate.of(2026, 12, 19), mondayRange.endDate)
        assertEquals(shanghaiStartMillis(2026, 12, 19), mondayRange.endTimeMillis)

        // 当天为周日，上一周六就是昨天
        val sundayRange = resolveListenPeriod(PERIOD_WEEK, 0, LocalDate.of(2026, 12, 20))
        assertEquals(LocalDate.of(2026, 12, 13), sundayRange.startDate)
        assertEquals(LocalDate.of(2026, 12, 19), sundayRange.endDate)

        // 当天为周六，本周尚未结束，仍取上一周六
        val saturdayRange = resolveListenPeriod(PERIOD_WEEK, 0, LocalDate.of(2026, 12, 19))
        assertEquals(LocalDate.of(2026, 12, 6), saturdayRange.startDate)
        assertEquals(LocalDate.of(2026, 12, 12), saturdayRange.endDate)
    }

    @Test
    fun `周报支持跨月与跨年回翻`() {
        val crossMonth = resolveListenPeriod(PERIOD_WEEK, -2, LocalDate.of(2026, 12, 21))
        assertEquals(LocalDate.of(2026, 11, 29), crossMonth.startDate)
        assertEquals(LocalDate.of(2026, 12, 5), crossMonth.endDate)

        // 2026-01-01 为周四，上一个完整周为 2025-12-21 ~ 2025-12-27
        val crossYear = resolveListenPeriod(PERIOD_WEEK, 0, LocalDate.of(2026, 1, 1))
        assertEquals(LocalDate.of(2025, 12, 21), crossYear.startDate)
        assertEquals(LocalDate.of(2025, 12, 27), crossYear.endDate)

        val crossYearBorder = resolveListenPeriod(PERIOD_WEEK, 0, LocalDate.of(2026, 1, 5))
        assertEquals(LocalDate.of(2025, 12, 28), crossYearBorder.startDate)
        assertEquals(LocalDate.of(2026, 1, 3), crossYearBorder.endDate)
    }

    @Test
    fun `月报覆盖跨年与闰年二月`() {
        val decToNov = resolveListenPeriod(PERIOD_MONTH, 0, LocalDate.of(2026, 12, 21))
        assertEquals(LocalDate.of(2026, 11, 1), decToNov.startDate)
        assertEquals(LocalDate.of(2026, 11, 30), decToNov.endDate)
        assertEquals(shanghaiStartMillis(2026, 11, 30), decToNov.endTimeMillis)

        val crossYear = resolveListenPeriod(PERIOD_MONTH, 0, LocalDate.of(2026, 1, 15))
        assertEquals(LocalDate.of(2025, 12, 1), crossYear.startDate)
        assertEquals(LocalDate.of(2025, 12, 31), crossYear.endDate)

        val leapFeb = resolveListenPeriod(PERIOD_MONTH, 0, LocalDate.of(2028, 3, 1))
        assertEquals(LocalDate.of(2028, 2, 1), leapFeb.startDate)
        assertEquals(LocalDate.of(2028, 2, 29), leapFeb.endDate)
        assertEquals(shanghaiStartMillis(2028, 2, 29), leapFeb.endTimeMillis)
    }

    @Test
    fun `偏移量越界时被夹紧在合法范围`() {
        assertEquals(WEEK_MIN_OFFSET, clampListenPeriodOffset(PERIOD_WEEK, -99))
        assertEquals(0, clampListenPeriodOffset(PERIOD_WEEK, 3))
        assertEquals(MONTH_MIN_OFFSET, clampListenPeriodOffset(PERIOD_MONTH, -20))
        assertEquals(0, clampListenPeriodOffset(PERIOD_MONTH, 1))

        val clamped = resolveListenPeriod(PERIOD_WEEK, -100, LocalDate.of(2026, 12, 21))
        assertEquals(WEEK_MIN_OFFSET, clamped.offset)
    }

    @Test
    fun `周期文案在偏移零返回上周上月且历史期优先使用接口时间`() {
        val ld = ZhCnStrings.social.listenData
        assertEquals("上周", formatListenPeriodLabel(PERIOD_WEEK, 0, 0L, 0L, strings = ld))
        assertEquals("上月", formatListenPeriodLabel(PERIOD_MONTH, 0, 0L, 0L, strings = ld))

        val sameYear = formatListenPeriodLabel(
            period = PERIOD_WEEK,
            offset = -1,
            startTimeMillis = shanghaiStartMillis(2026, 12, 6),
            endTimeMillis = shanghaiStartMillis(2026, 12, 12),
            strings = ld
        )
        assertEquals("12/6 – 12/12", sameYear)

        val crossYear = formatListenPeriodLabel(
            period = PERIOD_WEEK,
            offset = -2,
            startTimeMillis = shanghaiStartMillis(2025, 12, 28),
            endTimeMillis = shanghaiStartMillis(2026, 1, 3),
            strings = ld
        )
        assertEquals("2025/12/28 – 2026/1/3", crossYear)

        val fallbackRange = resolveListenPeriod(PERIOD_WEEK, -1, LocalDate.of(2026, 12, 21))
        val fallbackLabel = formatListenPeriodLabel(
            period = PERIOD_WEEK,
            offset = -1,
            startTimeMillis = 0L,
            endTimeMillis = 0L,
            fallbackRange = fallbackRange,
            strings = ld
        )
        assertEquals("12/6 – 12/12", fallbackLabel)
    }
}
