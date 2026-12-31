package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.player.domain.LyricLine
import kotlin.math.abs

const val SHORT_LYRIC_MIN_FONT_SP = 36f
const val SHORT_LYRIC_MAX_FONT_SP = 82f
const val SHORT_LYRIC_LINE_HEIGHT_FACTOR = 1.22f
const val SHORT_LYRIC_INTERLUDE_GAP_MS = 5000L

// spaceBreaks 为行尾空格在原文中的位置，渲染时换成换行符
data class ShortLyricLayout(
    val fontSizePx: Float,
    val lines: List<String>,
    val wrapWidthPx: Float,
    val spaceBreaks: Set<Int> = emptySet()
)

// 整句不折行的量测结果，offsets 为各字符边界的横坐标，长度为字符数加一
class ShortLyricMeasure(val offsets: FloatArray, val heightPx: Float)

internal fun isCjkBreakableChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x4E00..0x9FFF || // CJK 统一表意文字
        code in 0x3400..0x4DBF ||    // CJK 扩展 A
        code in 0x3040..0x30FF ||    // 平假名、片假名
        code in 0x31F0..0x31FF ||    // 片假名扩展
        code in 0xAC00..0xD7AF       // 韩文音节
}

// 中文单字独占一行视为孤字折行
internal fun hasSingleCjkCharLine(lines: List<String>): Boolean {
    if (lines.size <= 1) return false
    return lines.any { raw ->
        val trimmed = raw.trim()
        trimmed.length == 1 && isCjkBreakableChar(trimmed[0])
    }
}

private const val PHRASE_END_CHARS = "，。！？、；：）」』】》〉〕"
private const val PHRASE_START_CHARS = "（「『【《〈〔"
private const val NO_LINE_START_CHARS = PHRASE_END_CHARS + "…～ーぁぃぅぇぉっゃゅょァィゥェォッャュョ々,.!?;:)]}"
private const val NO_LINE_END_CHARS = "$PHRASE_START_CHARS([{"

// 可以另起一行的字符位置：英文单词保持完整，标点不落单
internal fun shortLyricBreakOffsets(text: String): List<Int> = (1 until text.length).filter { i ->
    val prev = text[i - 1]
    val ch = text[i]
    when {
        ch.isWhitespace() || ch in NO_LINE_START_CHARS || prev in NO_LINE_END_CHARS -> false
        else -> isPhraseBreak(text, i) || isCjkBreakableChar(prev) || isCjkBreakableChar(ch)
    }
}

// 空格与句读处是短语边界，在这里换行不会把词切断
private fun isPhraseBreak(text: String, offset: Int): Boolean {
    val prev = text[offset - 1]
    return prev.isWhitespace() || prev in PHRASE_END_CHARS || text[offset] in PHRASE_START_CHARS
}

// 整句只在最大字号和它的一半各量一次，其余字号按线性换算，避免换句时反复排版掉帧
private class ShortLyricWrapper(
    private val text: String,
    private val maxWidthPx: Float,
    private val maxFontPx: Float,
    measure: (String, Float) -> ShortLyricMeasure
) {
    val allBreaks = shortLyricBreakOffsets(text)
    val phraseBreaks = allBreaks.filter { isPhraseBreak(text, it) }
    private val halfOffsets = measure(text, maxFontPx / 2f).offsets
    private val fullMeasure = measure(text, maxFontPx)
    private val fullOffsets = fullMeasure.offsets

    // 中文走后备字体时，系统会把行高撑得比设定值大
    val lineHeightFactor = maxOf(SHORT_LYRIC_LINE_HEIGHT_FACTOR, fullMeasure.heightPx / maxFontPx)

    private fun trimmedEnd(end: Int): Int {
        var result = end
        while (result > 0 && text[result - 1].isWhitespace()) result--
        return result
    }

    private fun width(start: Int, end: Int, fontSizePx: Float): Float {
        val halfWidth = abs(halfOffsets[end] - halfOffsets[start])
        val fullWidth = abs(fullOffsets[end] - fullOffsets[start])
        return halfWidth + (fullWidth - halfWidth) * (fontSizePx / (maxFontPx / 2f) - 1f)
    }

    // 与实际渲染一致的逐行填满折行；单个片段就超宽时返回 null
    private fun wrap(breaks: List<Int>, widthPx: Float, fontSizePx: Float): List<IntRange>? {
        val lines = mutableListOf<IntRange>()
        var start = 0
        var lastFit = 0
        for (breakAt in breaks + text.length) {
            val end = trimmedEnd(breakAt)
            if (width(start, end, fontSizePx) > widthPx) {
                if (lastFit == start || width(lastFit, end, fontSizePx) > widthPx) return null
                lines += start until trimmedEnd(lastFit)
                start = lastFit
            }
            lastFit = breakAt
        }
        return lines.apply { add(start until text.length) }
    }

    fun fits(breaks: List<Int>, lineCount: Int, fontSizePx: Float): Boolean =
        wrap(breaks, maxWidthPx, fontSizePx).let { it != null && it.size <= lineCount }

    // 收窄到刚好不增加行数，各行长度自然接近
    fun balancedLayout(breaks: List<Int>, lineCount: Int, fontSizePx: Float): ShortLyricLayout {
        var narrow = 0f
        var wide = maxWidthPx
        repeat(WRAP_WIDTH_SEARCH_STEPS) {
            val middle = (narrow + wide) / 2f
            val lines = wrap(breaks, middle, fontSizePx)
            if (lines != null && lines.size <= lineCount) wide = middle else narrow = middle
        }
        val lines = wrap(breaks, wide, fontSizePx).orEmpty()
        return ShortLyricLayout(
            fontSizePx = fontSizePx,
            lines = lines.map { text.substring(it) },
            wrapWidthPx = wide,
            spaceBreaks = lines.drop(1).map { it.first - 1 }.filter { text[it].isWhitespace() }.toSet()
        )
    }
}

private const val WRAP_WIDTH_SEARCH_STEPS = 14
private const val FONT_SIZE_SEARCH_STEPS = 14
private const val MAX_OVERFLOW_LINES = 8
// 在短语边界换行时，字号最多允许比均分小这么多
private const val PHRASE_BREAK_MIN_SCALE = 0.75f

/**
 * 手机横屏单句歌词排版：
 * 比较「一行较小」和「两行较大」取字号更大者，换行优先落在空格与句读处，中文尽量不留单字一行；
 * 两行放不下最小字号才逐行增加，仍超出高度时缩小字号。
 *
 * 字号一律用像素计算：系统大字号下 sp 与像素不成正比
 */
fun computeShortLyricLayout(
    text: String,
    maxWidthPx: Float,
    maxHeightPx: Float,
    minFontPx: Float,
    maxFontPx: Float,
    measure: (String, Float) -> ShortLyricMeasure
): ShortLyricLayout {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || maxWidthPx <= 0f || maxHeightPx <= 0f) {
        return ShortLyricLayout(minFontPx, emptyList(), maxWidthPx.coerceAtLeast(0f))
    }
    val wrapper = ShortLyricWrapper(trimmed, maxWidthPx, maxFontPx, measure)
    fun heightCapPx(lineCount: Int) = maxHeightPx / (lineCount * wrapper.lineHeightFactor)

    fun largestLayout(breaks: List<Int>, lineCount: Int, floorPx: Float): ShortLyricLayout? {
        val upperPx = minOf(maxFontPx, heightCapPx(lineCount))
        if (upperPx < floorPx || !wrapper.fits(breaks, lineCount, floorPx)) return null
        if (wrapper.fits(breaks, lineCount, upperPx)) return wrapper.balancedLayout(breaks, lineCount, upperPx)
        var fitting = floorPx
        var overflowing = upperPx
        repeat(FONT_SIZE_SEARCH_STEPS) {
            val middle = (fitting + overflowing) / 2f
            if (wrapper.fits(breaks, lineCount, middle)) fitting = middle else overflowing = middle
        }
        return wrapper.balancedLayout(breaks, lineCount, fitting)
    }

    fun preferredLayout(lineCount: Int, floorPx: Float = minFontPx): ShortLyricLayout? {
        val even = largestLayout(wrapper.allBreaks, lineCount, floorPx) ?: return null
        if (wrapper.phraseBreaks.size == wrapper.allBreaks.size) return even
        return largestLayout(wrapper.phraseBreaks, lineCount, floorPx)
            ?.takeIf { it.lines.size == even.lines.size && it.fontSizePx >= even.fontSizePx * PHRASE_BREAK_MIN_SCALE }
            ?: even
    }

    val candidates = listOfNotNull(preferredLayout(1), preferredLayout(2))
    val best = candidates.filterNot { hasSingleCjkCharLine(it.lines) }.maxByOrNull { it.fontSizePx }
        ?: candidates.maxByOrNull { it.fontSizePx }
        ?: (3..MAX_OVERFLOW_LINES).firstNotNullOfOrNull { preferredLayout(it) }
        ?: (1..MAX_OVERFLOW_LINES)
            .mapNotNull { preferredLayout(it, minOf(minFontPx, heightCapPx(MAX_OVERFLOW_LINES))) }
            .maxByOrNull { it.fontSizePx }
        ?: return ShortLyricLayout(minFontPx, listOf(trimmed), maxWidthPx)

    val leading = text.indexOfFirst { !it.isWhitespace() }
    return best.copy(spaceBreaks = best.spaceBreaks.map { it + leading }.toSet())
}

// 把指定位置的空格换成换行符，逐字信息同步替换，字符位置不变
fun LyricLine.withLineBreaks(offsets: Set<Int>): LyricLine {
    if (offsets.isEmpty()) return this
    fun breakText(source: String, start: Int): String =
        source.mapIndexed { i, ch -> if (start + i in offsets) '\n' else ch }.joinToString("")

    var cursor = 0
    val brokenWords = words.map { word ->
        val start = text.indexOf(word.text, cursor).takeIf { it >= 0 } ?: cursor
        cursor = start + word.text.length
        word.copy(text = breakText(word.text, start))
    }
    return copy(text = breakText(text, 0), words = brokenWords)
}

// 判断歌词是否具有有效时间轴；全部为 0ms 且无逐字信息视为纯文本歌词
fun hasLyricTimeline(lines: List<LyricLine>): Boolean {
    if (lines.isEmpty()) return false
    if (lines.size == 1 && lines[0].text == "纯音乐") return true
    return lines.any { it.timeMs > 0L || it.durationMs > 0L || it.words.isNotEmpty() }
}

// 取得当前正在演唱的句子下标列表，对唱/重叠时最多保留两句
fun resolveShortActiveIndices(
    lines: List<LyricLine>,
    currentIndex: Int,
    activeIndices: Set<Int>
): List<Int> {
    if (lines.isEmpty()) return emptyList()
    val candidates = if (activeIndices.isNotEmpty()) {
        activeIndices.filter { it in lines.indices }.sorted()
    } else if (currentIndex in lines.indices) {
        listOf(currentIndex)
    } else {
        emptyList()
    }
    return candidates.take(2)
}

// 下一句预告
fun resolveNextPreviewLine(
    lines: List<LyricLine>,
    activeIndices: List<Int>,
    currentIndex: Int
): LyricLine? {
    if (lines.isEmpty()) return null
    val nextIdx = when {
        activeIndices.isNotEmpty() -> activeIndices.last() + 1
        currentIndex < 0 -> 0
        else -> currentIndex + 1
    }
    return lines.getOrNull(nextIdx)?.takeIf { it.text.isNotBlank() }
}

/**
 * 间奏/前奏淡出判定：
 * - 前奏（当前无在唱句）且离首句超过 5 秒 -> 淡出
 * - 有明确 durationMs 结束时间的句子唱完，且它与下一句之间隔了超过 5 秒 -> 淡出，直到下一句开始
 * - 没有结束时间（durationMs <= 0）的歌词不做淡出
 */
fun shouldFadeOutForInterlude(
    lines: List<LyricLine>,
    activeIndices: List<Int>,
    currentIndex: Int,
    positionMs: Long,
    minGapMs: Long = SHORT_LYRIC_INTERLUDE_GAP_MS
): Boolean {
    if (lines.isEmpty()) return false
    if (activeIndices.isEmpty()) {
        val next = resolveNextPreviewLine(lines, activeIndices, currentIndex) ?: return false
        return next.timeMs - positionMs > minGapMs
    }
    val activeLines = activeIndices.map { lines.getOrNull(it) ?: return false }
    if (activeLines.any { it.durationMs <= 0L }) return false
    val endMs = activeLines.maxOf { it.timeMs + it.durationMs }
    if (positionMs < endMs) return false
    val next = resolveNextPreviewLine(lines, activeIndices, currentIndex) ?: return false
    return next.timeMs - endMs > minGapMs
}
