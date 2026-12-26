package com.lin0721.linmusic.core.widget

import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class DailyDateFormatTest {

    @Test
    fun `formats valid date in chinese`() {
        val parts = formatDailyDateParts("2026-12-25", ResolvedLanguage.ZH_CN)

        assertEquals("Dec.", parts.month)
        assertEquals("25 星期五", parts.dayAndWeekday)
        assertEquals("25", parts.dayNumber)
    }

    @Test
    fun `formats valid date in english`() {
        val parts = formatDailyDateParts("2026-12-25", ResolvedLanguage.EN)

        assertEquals("Dec.", parts.month)
        assertEquals("25 Fri", parts.dayAndWeekday)
        assertEquals("25", parts.dayNumber)
    }

    @Test
    fun `returns empty parts for blank or invalid date`() {
        assertEquals(DailyDateParts("", "", ""), formatDailyDateParts("", ResolvedLanguage.ZH_CN))
        assertEquals(DailyDateParts("", "", ""), formatDailyDateParts("   ", ResolvedLanguage.EN))
        assertEquals(DailyDateParts("", "", ""), formatDailyDateParts("not-a-date", ResolvedLanguage.ZH_CN))
        assertEquals(DailyDateParts("", "", ""), formatDailyDateParts("2026-13-45", ResolvedLanguage.EN))
    }
}
