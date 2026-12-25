package com.lin0721.linmusic.feature.settings.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

data class SettingsSearchDocument(
    val id: String,
    val titleFields: List<String>,
    val otherFields: List<String>
)

data class SettingsSearchMatch(val id: String, val score: Double)

data class SettingsSearchMatchResult(
    val matches: List<SettingsSearchMatch> = emptyList(),
    val isApproximate: Boolean = false,
    val highlightTerms: List<String> = emptyList()
)

// 依次尝试原样、拆词、近似匹配，前一种有结果就不再往后放宽
object SettingsSearchMatcher {

    private const val APPROXIMATE_THRESHOLD = 0.5
    private const val APPROXIMATE_TITLE_WEIGHT = 0.5
    private const val APPROXIMATE_MAX_RESULTS = 8
    private const val APPROXIMATE_UNIT_LENGTH = 2

    // 长词在前，避免被短词先截断
    private val ZH_INTENT_WORDS = listOf(
        "怎么样", "在哪里", "我想要",
        "怎么", "怎样", "如何", "在哪", "哪里", "我想", "想要",
        "关闭", "关掉", "打开", "开启", "启用", "禁用", "停用", "取消",
        "隐藏", "去掉", "显示", "设置", "修改", "更改", "切换", "调整", "不要",
        "不", "的", "了", "吗", "把"
    )

    private val EN_INTENT_WORDS = setOf(
        "how", "to", "turn", "on", "off", "the", "a", "an", "my",
        "disable", "enable", "hide", "show", "set", "change", "open", "close",
        "setting", "settings"
    )

    private val WhitespaceRegex = Regex("\\s+")

    private class NormalizedDocument(document: SettingsSearchDocument) {
        val id = document.id
        val titles = document.titleFields.map(::normalize)
        val fields = titles + document.otherFields.map(::normalize)
    }

    fun search(query: String, documents: List<SettingsSearchDocument>): SettingsSearchMatchResult {
        val rawTerms = query.split(WhitespaceRegex)
        val exactTerms = rawTerms.map(::normalize).filter { it.isNotEmpty() }.distinct()
        if (exactTerms.isEmpty()) return SettingsSearchMatchResult()

        val docs = documents.map(::NormalizedDocument)
        matchAllTerms(docs, exactTerms)?.let { return it }

        val tokens = rawTerms.flatMap { tokenize(it, stripIntent = true) }
            .ifEmpty { rawTerms.flatMap { tokenize(it, stripIntent = false) } }
            .distinct()
        return matchAllTerms(docs, tokens) ?: matchApproximately(docs, tokens)
    }

    private fun matchAllTerms(docs: List<NormalizedDocument>, terms: List<String>): SettingsSearchMatchResult? {
        val matches = docs
            .filter { doc -> terms.all { term -> doc.fields.any { term in it } } }
            .map { SettingsSearchMatch(it.id, hitRatio(it.titles, terms)) }
            .sortedByDescending { it.score }
        return if (matches.isEmpty()) null else SettingsSearchMatchResult(matches, highlightTerms = terms)
    }

    // 中文按相邻两字拆成单元，命中半数以上才算相近
    private fun matchApproximately(docs: List<NormalizedDocument>, tokens: List<String>): SettingsSearchMatchResult {
        val units = tokens
            .filter { it.length >= APPROXIMATE_UNIT_LENGTH }
            .flatMap { if (isCjk(it.first())) it.windowed(APPROXIMATE_UNIT_LENGTH) else listOf(it) }
            .distinct()
        if (units.isEmpty()) return SettingsSearchMatchResult()

        val matches = docs
            .mapNotNull { doc ->
                val ratio = hitRatio(doc.fields, units)
                if (ratio < APPROXIMATE_THRESHOLD) null
                else SettingsSearchMatch(doc.id, ratio + APPROXIMATE_TITLE_WEIGHT * hitRatio(doc.titles, units))
            }
            .sortedByDescending { it.score }
            .take(APPROXIMATE_MAX_RESULTS)
        return if (matches.isEmpty()) SettingsSearchMatchResult()
        else SettingsSearchMatchResult(matches, isApproximate = true, highlightTerms = units)
    }

    private fun hitRatio(fields: List<String>, terms: List<String>): Double =
        terms.count { term -> fields.any { term in it } }.toDouble() / terms.size

    // 去掉“怎么关闭”一类意图词，并在中文与字母数字交界处切开
    private fun tokenize(rawTerm: String, stripIntent: Boolean): List<String> {
        var text = rawTerm.lowercase()
        if (stripIntent) ZH_INTENT_WORDS.forEach { text = text.replace(it, " ") }

        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) tokens += current.toString()
            current.clear()
        }
        for (ch in text) {
            if (!ch.isLetterOrDigit()) {
                flush()
                continue
            }
            if (current.isNotEmpty() && isCjk(current.last()) != isCjk(ch)) flush()
            current.append(ch)
        }
        flush()
        return if (stripIntent) tokens.filterNot { it in EN_INTENT_WORDS } else tokens
    }

    // 返回原文中需要高亮的区间，相邻或重叠的会合并
    fun highlightRanges(text: String, terms: List<String>): List<IntRange> {
        if (terms.isEmpty()) return emptyList()
        val normalized = normalize(text)
        val originalIndices = text.indices.filter { text[it].isLetterOrDigit() }
        val highlighted = BooleanArray(text.length)
        for (term in terms) {
            if (term.isEmpty()) continue
            var found = normalized.indexOf(term)
            while (found >= 0) {
                highlighted.fill(true, originalIndices[found], originalIndices[found + term.length - 1] + 1)
                found = normalized.indexOf(term, found + 1)
            }
        }
        return buildList {
            var start = -1
            for (index in 0..text.length) {
                val isHighlighted = index < text.length && highlighted[index]
                if (isHighlighted && start < 0) start = index
                if (!isHighlighted && start >= 0) {
                    add(start until index)
                    start = -1
                }
            }
        }
    }

    fun highlight(text: String, terms: List<String>, color: Color): AnnotatedString = buildAnnotatedString {
        append(text)
        highlightRanges(text, terms).forEach { addStyle(SpanStyle(color = color), it.first, it.last + 1) }
    }

    // 逐字转换，保证结果与原文字符一一对应
    private fun normalize(text: String): String = buildString(text.length) {
        for (ch in text) if (ch.isLetterOrDigit()) append(ch.lowercaseChar())
    }

    private fun isCjk(ch: Char): Boolean =
        ch in '　'..'ヿ' || ch in '㐀'..'䶿' || ch in '一'..'鿿' || ch in '가'..'힯'
}
