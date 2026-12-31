package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.player.domain.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ShortLyricsLayoutLogicTest {

    // CJK 字符按 1.0 倍字号计宽，ASCII 字符按 0.56 倍字号计宽，便于稳定断言折行与字号
    private fun fakeMeasure(text: String, fontPx: Float, lineHeightFactor: Float): ShortLyricMeasure =
        ShortLyricMeasure(
            offsets = text.runningFold(0f) { width, ch ->
                width + if (isCjkBreakableChar(ch)) fontPx else fontPx * 0.56f
            }.toFloatArray(),
            heightPx = fontPx * lineHeightFactor
        )

    private fun layout(
        text: String,
        maxWidthPx: Float,
        maxHeightPx: Float,
        density: Float = 1f,
        maxFontSp: Float = SHORT_LYRIC_MAX_FONT_SP,
        lineHeightFactor: Float = SHORT_LYRIC_LINE_HEIGHT_FACTOR
    ): ShortLyricLayout = computeShortLyricLayout(
        text = text,
        maxWidthPx = maxWidthPx,
        maxHeightPx = maxHeightPx,
        minFontPx = SHORT_LYRIC_MIN_FONT_SP * density,
        maxFontPx = maxFontSp * density,
        measure = { line, fontPx -> fakeMeasure(line, fontPx, lineHeightFactor) }
    )

    @Test
    fun shortChineseLineFitsSingleLineAtMaxSize() {
        val result = layout(
            text = "雨落下来",
            maxWidthPx = 760f,
            maxHeightPx = 280f
        )
        assertEquals(82f, result.fontSizePx, 0.5f)
        assertEquals(listOf("雨落下来"), result.lines)
    }

    @Test
    fun mediumChineseLineWrapsBalancedWithoutSingleCharLine() {
        val text = "你把伞往我这边靠了靠"
        val result = layout(
            text = text,
            maxWidthPx = 700f,
            maxHeightPx = 260f
        )
        assertEquals(2, result.lines.size)
        assertTrue(result.fontSizePx > 60f)
        assertFalse(hasSingleCjkCharLine(result.lines))
        assertTrue(abs(result.lines[0].length - result.lines[1].length) <= 1)
    }

    @Test
    fun englishLineDoesNotSplitWords() {
        val text = "Hold the umbrella a little closer tonight"
        val result = layout(
            text = text,
            maxWidthPx = 740f,
            maxHeightPx = 260f
        )
        assertEquals(2, result.lines.size)
        assertEquals(text, result.lines.joinToString(" "))
    }

    @Test
    fun veryLongLineFallsBackToThreeLinesWhenTwoLinesCannotFitMinSize() {
        val text = "这一句歌词非常非常非常非常长两行哪怕用最小字号也根本放不下必须分成三行来显示才行"
        val result = layout(
            text = text,
            maxWidthPx = 600f,
            maxHeightPx = 300f
        )
        assertEquals(3, result.lines.size)
        assertTrue(result.fontSizePx >= SHORT_LYRIC_MIN_FONT_SP)
        assertFalse(hasSingleCjkCharLine(result.lines))
    }

    @Test
    fun overlongLineKeepsBalancedLinesWithinHeight() {
        val text = "If that means, what I think it means, we're in trouble, big trouble, " +
            "and if he is as bananas as you say, I'm not taking any chances"
        val maxHeightPx = 220f
        val result = layout(
            text = text,
            maxWidthPx = 740f,
            maxHeightPx = maxHeightPx
        )
        assertEquals(text, result.lines.joinToString(" "))
        assertTrue(result.lines.size > 3)
        assertTrue(result.lines.size * result.fontSizePx * SHORT_LYRIC_LINE_HEIGHT_FACTOR <= maxHeightPx + 0.1f)
        assertTrue(result.lines.minOf { it.length } * 2 > result.lines.maxOf { it.length })
    }

    @Test
    fun duetLineStaysWithinHeightAndUsesLargestFit() {
        val density = 2.75f
        val maxHeightPx = 85f * density
        val result = layout(
            text = "I'm beginning to feel like a Rap God, Rap God, all my people from the front to the back nod",
            maxWidthPx = 780f * density,
            maxHeightPx = maxHeightPx,
            density = density,
            maxFontSp = 60f
        )
        val heightPx = result.lines.size * result.fontSizePx * SHORT_LYRIC_LINE_HEIGHT_FACTOR
        assertEquals(2, result.lines.size)
        assertTrue(heightPx <= maxHeightPx + 0.1f)
        assertTrue(result.fontSizePx > 28f * density)
    }

    @Test
    fun tallerFallbackFontLinesStayWithinHeight() {
        val maxHeightPx = 184f
        val result = layout(
            text = "你把伞往我这边靠了靠",
            maxWidthPx = 600f,
            maxHeightPx = maxHeightPx,
            lineHeightFactor = 1.4f
        )
        assertEquals(2, result.lines.size)
        assertTrue(result.lines.size * result.fontSizePx * 1.4f <= maxHeightPx + 0.1f)
    }

    @Test
    fun lowHeightShrinksTwoLinesBeforeAddingThird() {
        val result = layout(
            text = "把所有没说完的话都 写进这一首唱给你听的歌里面",
            maxWidthPx = 600f,
            maxHeightPx = 80f
        )
        assertEquals(listOf("把所有没说完的话都", "写进这一首唱给你听的歌里面"), result.lines)
        assertTrue(result.fontSizePx in 30f..SHORT_LYRIC_MIN_FONT_SP)
    }

    @Test
    fun chineseLineBreaksAtSpaceInsteadOfInsidePhrase() {
        val text = " 恋人从挥手 到牵手 到放手 到挥手就该足够"
        val result = layout(
            text = text,
            maxWidthPx = 744f,
            maxHeightPx = 285f
        )
        assertEquals(listOf("恋人从挥手 到牵手", "到放手 到挥手就该足够"), result.lines)
        assertEquals(setOf(text.indexOf(" 到放手")), result.spaceBreaks)
    }

    @Test
    fun unevenPhraseFallsBackToBalancedBreak() {
        val result = layout(
            text = "啊 这一句没有别的停顿所以只能均分成两行",
            maxWidthPx = 744f,
            maxHeightPx = 285f
        )
        assertEquals(2, result.lines.size)
        assertTrue(abs(result.lines[0].length - result.lines[1].length) <= 2)
    }

    @Test
    fun lineBreakKeepsWordOffsets() {
        val line = LyricLine(
            timeMs = 0L,
            text = "你好 再见 吧",
            words = listOf("你好", " ", "再见 ", "吧").map { WordInfo(startOffsetMs = 0L, durationMs = 100L, text = it) }
        )
        val broken = line.withLineBreaks(setOf(2))
        assertEquals("你好\n再见 吧", broken.text)
        assertEquals(listOf("你好", "\n", "再见 ", "吧"), broken.words.map { it.text })
    }

    @Test
    fun punctuationNeverStartsLine() {
        val text = "他说（六分钟）,你好，世界！baby再见"
        val breaks = shortLyricBreakOffsets(text)
        assertTrue(breaks.none { text[it] in "）,，！" || text[it - 1] == '（' })
        assertTrue(text.indexOf("baby") in breaks)
        assertFalse(text.indexOf("aby") in breaks)
    }

    @Test
    fun interludeFadeOutRules() {
        val timedLines = listOf(
            LyricLine(timeMs = 10_000L, durationMs = 3_000L, text = "第一句"),
            LyricLine(timeMs = 20_000L, durationMs = 3_000L, text = "第二句")
        )
        // 前奏离首句超过 5 秒 -> 淡出
        assertTrue(shouldFadeOutForInterlude(timedLines, emptyList(), -1, 4_000L))
        // 前奏离首句不足 5 秒 -> 不淡出
        assertFalse(shouldFadeOutForInterlude(timedLines, emptyList(), -1, 6_000L))
        // 正在演唱 -> 不淡出
        assertFalse(shouldFadeOutForInterlude(timedLines, listOf(0), 0, 11_000L))
        // 已唱完且与下一句隔了 7 秒 -> 淡出
        assertTrue(shouldFadeOutForInterlude(timedLines, listOf(0), 0, 14_000L))
        // 临近下一句也保持淡出，唱完的句子不再出现
        assertTrue(shouldFadeOutForInterlude(timedLines, listOf(0), 0, 19_000L))

        val closeLines = listOf(
            LyricLine(timeMs = 10_000L, durationMs = 3_000L, text = "第一句"),
            LyricLine(timeMs = 17_000L, durationMs = 3_000L, text = "第二句")
        )
        // 与下一句只隔 4 秒 -> 不淡出
        assertFalse(shouldFadeOutForInterlude(closeLines, listOf(0), 0, 14_000L))

        val untimedDurationLines = listOf(
            LyricLine(timeMs = 10_000L, durationMs = 0L, text = "第一句"),
            LyricLine(timeMs = 25_000L, durationMs = 0L, text = "第二句")
        )
        // 没有结束时间的歌词不做间奏淡出
        assertFalse(shouldFadeOutForInterlude(untimedDurationLines, listOf(0), 0, 14_000L))
    }

    @Test
    fun hasLyricTimelineDetectsUntimedLyrics() {
        val untimed = listOf(
            LyricLine(timeMs = 0L, text = "第一行"),
            LyricLine(timeMs = 0L, text = "第二行")
        )
        assertFalse(hasLyricTimeline(untimed))

        val timed = listOf(
            LyricLine(timeMs = 0L, text = "第一行"),
            LyricLine(timeMs = 3_500L, text = "第二行")
        )
        assertTrue(hasLyricTimeline(timed))
    }

    @Test
    fun activeIndicesCappedAtTwoAndNextPreviewResolved() {
        val lines = listOf(
            LyricLine(timeMs = 0L, text = "A"),
            LyricLine(timeMs = 1000L, text = "B"),
            LyricLine(timeMs = 2000L, text = "C"),
            LyricLine(timeMs = 3000L, text = "D")
        )
        val active = resolveShortActiveIndices(lines, 0, setOf(0, 1, 2))
        assertEquals(listOf(0, 1), active)
        assertEquals("C", resolveNextPreviewLine(lines, active, 0)?.text)
        assertNull(resolveNextPreviewLine(lines, listOf(3), 3))
    }
}
