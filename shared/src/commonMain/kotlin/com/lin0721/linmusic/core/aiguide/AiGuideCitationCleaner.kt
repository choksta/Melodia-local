package com.lin0721.linmusic.core.aiguide

private const val MAX_BRACKET_CHARS = 200
private const val URL_SYMBOLS = "-._~:/?#@!$&'*+,;=%()"
private const val URL_TRAILING_PUNCTUATION = ".,;:!?'"

// 清理联网回答里的引用角标与链接；流式半截文本的输出始终是完整结果的前缀
object AiGuideCitationCleaner {
    private val urlPrefixes = listOf("https://", "http://", "www.")
    private const val CITATION_ITEM = "(?:\\^?\\d{1,3}|ref[_ ]?\\d{1,3})"
    private val citation = Regex(
        "\\s*(?:$CITATION_ITEM(?:\\s*[,，、\\-–]\\s*$CITATION_ITEM)*|(?:来源|引用|参考|sources?|citations?)\\s*[:：].*)\\s*",
        RegexOption.IGNORE_CASE
    )

    private sealed interface Match {
        // 内容还不够判断，暂不输出
        data object Pending : Match
        data class Replace(val end: Int, val text: String) : Match
    }

    fun clean(text: String, complete: Boolean): String {
        val out = StringBuilder()
        // 角标前的空格随角标一起去掉，所以空格要等后一个字符确定
        val spaces = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == ' ' || c == '\t') {
                spaces.append(c)
                i++
                continue
            }
            val match = when (c) {
                '(', '（' -> matchParen(text, i, complete)
                '[' -> matchBracket(text, i, complete)
                '【' -> matchFullWidthBracket(text, i, complete)
                else -> matchUrl(text, i, complete)
            }
            when (match) {
                Match.Pending -> return out.toString()
                is Match.Replace -> {
                    if (match.text.isNotEmpty()) out.append(spaces).append(match.text)
                    i = match.end
                }
                null -> {
                    out.append(spaces).append(c)
                    i++
                }
            }
            spaces.clear()
        }
        if (complete) out.append(spaces)
        return out.toString()
    }

    // 整个括号里只有一处引用或链接时连括号一起去掉
    private fun matchParen(text: String, start: Int, complete: Boolean): Match? {
        val next = start + 1
        if (next >= text.length) return pendingUnless(complete)
        val inner = if (text[next] == '[') matchBracket(text, next, complete) else matchUrl(text, next, complete)
        if (inner !is Match.Replace) return inner
        if (inner.end >= text.length) return pendingUnless(complete)
        return if (text[inner.end] == ')' || text[inner.end] == '）') Match.Replace(inner.end + 1, "") else null
    }

    private fun matchBracket(text: String, start: Int, complete: Boolean): Match? {
        val close = findClose(text, start, '[', ']')
        if (close < 0) return if (reachesEnd(text, start)) pendingUnless(complete) else null
        val inner = text.substring(start + 1, close)
        val after = close + 1
        if (citation.matches(inner)) return Match.Replace(after, "")
        if (after >= text.length) return pendingUnless(complete)
        if (text[after] != '(') return null
        return matchLinkTarget(text, after, inner, complete)
    }

    private fun matchLinkTarget(text: String, open: Int, label: String, complete: Boolean): Match? {
        val urlStart = open + 1
        val rest = text.substring(urlStart, minOf(text.length, urlStart + urlPrefixes.first().length))
        if (urlPrefixes.none { rest.startsWith(it, ignoreCase = true) }) {
            return if (urlPrefixes.any { it.startsWith(rest, ignoreCase = true) }) pendingUnless(complete) else null
        }
        var depth = 0
        for (i in urlStart until text.length) {
            when (text[i]) {
                '\n' -> return null
                '(' -> depth++
                ')' -> if (depth == 0) return Match.Replace(i + 1, clean(label, complete = true)) else depth--
            }
        }
        return pendingUnless(complete)
    }

    private fun matchFullWidthBracket(text: String, start: Int, complete: Boolean): Match? {
        val close = findClose(text, start, '【', '】')
        if (close < 0) return if (reachesEnd(text, start)) pendingUnless(complete) else null
        return if (citation.matches(text.substring(start + 1, close))) Match.Replace(close + 1, "") else null
    }

    private fun matchUrl(text: String, start: Int, complete: Boolean): Match? {
        if (start > 0 && text[start - 1].isAsciiLetterOrDigit()) return null
        val prefix = urlPrefixes.firstOrNull { text.startsWith(it, start, ignoreCase = true) }
        if (prefix == null) {
            val restLength = text.length - start
            val partial = !complete && urlPrefixes.any {
                restLength < it.length && it.regionMatches(0, text, start, restLength, ignoreCase = true)
            }
            return if (partial) Match.Pending else null
        }
        var end = start + prefix.length
        var depth = 0
        while (end < text.length) {
            val c = text[end]
            if (!c.isAsciiLetterOrDigit() && c !in URL_SYMBOLS) break
            if (c == '(') {
                depth++
            } else if (c == ')') {
                if (depth == 0) break
                depth--
            }
            end++
        }
        if (end >= text.length && !complete) return Match.Pending
        while (text[end - 1] in URL_TRAILING_PUNCTUATION) end--
        return Match.Replace(end, "")
    }

    // 嵌套、换行或过长时按普通字符处理
    private fun findClose(text: String, start: Int, open: Char, close: Char): Int {
        for (i in start + 1 until minOf(text.length, start + MAX_BRACKET_CHARS)) {
            when (text[i]) {
                close -> return i
                open, '\n' -> return -1
            }
        }
        return -1
    }

    private fun reachesEnd(text: String, start: Int): Boolean =
        text.length < start + MAX_BRACKET_CHARS && (start + 1 until text.length).none {
            text[it] == '\n' || text[it] == text[start]
        }

    private fun pendingUnless(complete: Boolean): Match? = if (complete) null else Match.Pending

    private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}
