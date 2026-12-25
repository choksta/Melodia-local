package com.lin0721.linmusic.desktop.ui.settings

import com.lin0721.linmusic.feature.settings.ui.SettingsSearchDocument
import com.lin0721.linmusic.feature.settings.ui.SettingsSearchMatcher

internal data class DesktopSettingsSearchResult(
    val sections: List<Pair<SettingsCategory, List<SettingsEntry>>>,
    val isApproximate: Boolean = false,
    val highlightTerms: List<String> = emptyList()
)

internal fun searchSettingsEntries(query: String, entries: List<SettingsEntry>): DesktopSettingsSearchResult {
    if (query.isBlank()) return DesktopSettingsSearchResult(groupByCategory(entries))

    val result = SettingsSearchMatcher.search(
        query,
        entries.map { entry ->
            SettingsSearchDocument(
                id = entry.key,
                titleFields = listOf(entry.title),
                otherFields = listOfNotNull(entry.subtitle, entry.group, entry.category.label) + entry.keywords
            )
        }
    )
    val scores = result.matches.associate { it.id to it.score }
    val sections = groupByCategory(entries.filter { it.key in scores })
    return DesktopSettingsSearchResult(
        // 近似结果按相关度排分区，分区内保持原顺序，避免打乱小标题分组
        sections = if (result.isApproximate) {
            sections.sortedByDescending { (_, items) -> items.maxOf { scores.getValue(it.key) } }
        } else {
            sections
        },
        isApproximate = result.isApproximate,
        highlightTerms = result.highlightTerms
    )
}

private fun groupByCategory(entries: List<SettingsEntry>): List<Pair<SettingsCategory, List<SettingsEntry>>> {
    val byCategory = entries.groupBy { it.category }
    return SettingsCategory.entries.mapNotNull { category -> byCategory[category]?.let { category to it } }
}
