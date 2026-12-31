package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTrend
import java.time.LocalDate

private val IntroNumberPrefix = Regex("""^\d+[.、]\s*""")
private val IntroUpdateLabels = listOf("更新频率：")
private val IntroSortLabels = listOf("排序方式：", "排序依据：")

// 榜单简介有多行，只留更新频率和排序方式；频率较短放前面，单行截断时不会丢
fun rankIntroSummary(intro: String?, updateNote: String): String {
    val lines = intro.orEmpty().lines()
        .map { it.trim().replace(IntroNumberPrefix, "") }
        .filter { it.isNotEmpty() }
    val frequency = lines.valueOf(IntroUpdateLabels)?.let { if ("更新" in it) it else "${it}更新" }
    val picked = listOfNotNull(frequency, lines.valueOf(IntroSortLabels))
    return when {
        picked.isNotEmpty() -> picked.joinToString(" · ")
        updateNote.isNotBlank() -> updateNote.trim()
        else -> lines.firstOrNull().orEmpty()
    }
}

private fun List<String>.valueOf(labels: List<String>): String? = firstNotNullOfOrNull { line ->
    labels.firstOrNull(line::startsWith)?.let { line.removePrefix(it).trim().trimEnd('。', '；', ';', '，') }
}?.takeIf { it.isNotEmpty() }

// 名次下方的升降小字，持平不显示
fun UnifiedRankTrend.shortLabel(strings: MelodiaStrings): String? = when (trend) {
    RankTrend.UP -> "▲ $value".trim()
    RankTrend.DOWN -> "▼ $value".trim()
    RankTrend.SURGE -> "↑ $value".trim()
    RankTrend.NEW -> strings.playlist.rankTrendNewShort
    RankTrend.SAME -> null
}

fun RankFilter.label(strings: MelodiaStrings): String = when (this) {
    RankFilter.ALL -> strings.playlist.rankFilterAll
    RankFilter.RECENT_YEAR -> strings.playlist.rankFilterRecentYear
    RankFilter.NEW_ENTRY -> strings.playlist.rankFilterNewEntry
}

fun UnifiedRankPeriod.issueLabel(strings: MelodiaStrings): String = when {
    week > 0 -> strings.playlist.rankPeriodWeek(week)
    issue > 0 -> strings.playlist.rankPeriodIssue(issue)
    else -> ""
}

fun UnifiedRankPeriod.dateLabel(strings: MelodiaStrings): String {
    val parsed = parsedDate() ?: return ""
    return strings.social.listenData.monthDayDate(parsed.monthValue, parsed.dayOfMonth)
}

// 往期菜单里当天那期写「今天」
fun UnifiedRankPeriod.menuDateLabel(strings: MelodiaStrings, today: LocalDate = LocalDate.now()): String =
    if (parsedDate() == today) strings.home.todayLabel else dateLabel(strings)

fun UnifiedRankPeriod.summary(strings: MelodiaStrings): String =
    listOf(dateLabel(strings), issueLabel(strings)).filter { it.isNotEmpty() }.joinToString(" · ")

// 播放来源名，榜单往期带上日期和当期区分开
fun PlaylistUiState.Success.playSourceName(strings: MelodiaStrings): String {
    val periods = rank?.periods.orEmpty()
    val pastPeriod = rank?.selectedPeriod?.takeIf { periods.isNotEmpty() && it.id != periods.first().id }
    val dateLabel = pastPeriod?.dateLabel(strings).orEmpty()
    return if (dateLabel.isEmpty()) playlist.name else "${playlist.name} · $dateLabel"
}

private fun UnifiedRankPeriod.parsedDate(): LocalDate? = runCatching { LocalDate.parse(date.trim().take(10)) }.getOrNull()
