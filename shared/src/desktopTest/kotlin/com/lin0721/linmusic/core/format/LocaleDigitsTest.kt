package com.lin0721.linmusic.core.format

import com.lin0721.linmusic.core.player.domain.LyricParser
import com.lin0721.linmusic.core.qq.formatLrcTimestamp
import com.lin0721.linmusic.core.source.LxScriptSupport
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class LocaleDigitsTest {

    private val originalLocale = Locale.getDefault()

    // 这些地区的默认数字不是 0-9
    private val localDigitTags = listOf("ar-EG", "fa-IR", "bn-BD", "my-MM", "mr-IN")

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun lrcTimestampStaysParsable() = localDigitTags.forEach { tag ->
        Locale.setDefault(Locale.forLanguageTag(tag))

        val lrc = "[${formatLrcTimestamp(83_450L)}]歌词"

        assertEquals(tag, "[01:23.45]歌词", lrc)
        assertEquals(tag, listOf(83_450L), LyricParser.parseLrc(lrc).map { it.timeMs })
    }

    @Test
    fun lxScriptIntervalUsesAsciiDigits() = localDigitTags.forEach { tag ->
        Locale.setDefault(Locale.forLanguageTag(tag))

        assertEquals(tag, "03:45", LxScriptSupport.formatDuration(225_000L))
    }
}
