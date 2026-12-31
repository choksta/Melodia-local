package com.lin0721.linmusic.feature.settings.ui

import android.os.Build
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.EnStrings
import com.lin0721.linmusic.core.i18n.ZhCnStrings
import com.lin0721.linmusic.core.i18n.strings.SettingsSearchEntryText
import com.lin0721.linmusic.core.i18n.strings.SettingsStrings
import com.lin0721.linmusic.core.player.external.FlymeStatusBarLyric

// 设置搜索条目；条件显示的条目只索引到所属子页，不定位具体行
data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val subMenu: SettingsSubMenu,
    val sectionIndex: Int,
    val section: String,
    val keywords: String = ""
)

data class SettingsSearchResult(
    val entries: List<SettingsSearchEntry>,
    val isApproximate: Boolean,
    val highlightTerms: List<String>
)

object SettingsSearchIndex {

    // 合并中英文字段，切换语言后仍可用另一种语言搜到
    private val documentsById: Map<String, SettingsSearchDocument> by lazy {
        listOf(ZhCnStrings.settings, EnStrings.settings)
            .flatMap { strings -> strings.searchEntries.mapNotNull { toDocument(it, strings) } }
            .groupBy { it.id }
            .mapValues { (id, documents) ->
                SettingsSearchDocument(id, documents.flatMap { it.titleFields }, documents.flatMap { it.otherFields })
            }
    }

    private fun toDocument(entry: SettingsSearchEntryText, strings: SettingsStrings): SettingsSearchDocument? {
        val menuText = subMenuOf(entry)?.text(strings) ?: return null
        return SettingsSearchDocument(
            id = entry.id,
            titleFields = listOf(entry.title),
            otherFields = entry.keywords.split(' ') + menuText.title + menuText.sectionTitles.getOrNull(entry.sectionIndex).orEmpty()
        )
    }

    private fun subMenuOf(entry: SettingsSearchEntryText): SettingsSubMenu? =
        runCatching { SettingsSubMenu.valueOf(entry.subMenuKey) }.getOrNull()

    private val tabletPlayerEntryIds = setOf(
        "appearance_player_mode",
        "appearance_player_style",
        "appearance_side_position",
        "appearance_side_pinned"
    )

    private fun isEntrySupported(id: String, supportsTabletPlayer: Boolean): Boolean = when (id) {
        in tabletPlayerEntryIds -> supportsTabletPlayer
        "appearance_predictive_back" -> Build.VERSION.SDK_INT >= 34
        "lyrics_flyme_status_bar" -> FlymeStatusBarLyric.isSupported
        else -> true
    }

    fun search(
        query: String,
        localMode: Boolean = false,
        strings: SettingsStrings = AppI18n.current.settings,
        supportsTabletPlayer: Boolean = true
    ): SettingsSearchResult {
        val entriesById = strings.searchEntries.mapNotNull { entryText ->
            if (!isEntrySupported(entryText.id, supportsTabletPlayer)) return@mapNotNull null
            val subMenu = subMenuOf(entryText) ?: return@mapNotNull null
            val section = subMenu.text(strings).sectionTitles.getOrNull(entryText.sectionIndex) ?: return@mapNotNull null
            SettingsSearchEntry(
                id = entryText.id,
                title = entryText.title,
                subMenu = subMenu,
                sectionIndex = entryText.sectionIndex,
                section = section,
                keywords = entryText.keywords
            ).takeIf { SettingsPlatformFilter.isEntryVisible(it, localMode) }
        }.associateBy { it.id }

        val result = SettingsSearchMatcher.search(query, entriesById.keys.mapNotNull(documentsById::get))
        return SettingsSearchResult(
            entries = result.matches.mapNotNull { entriesById[it.id] },
            isApproximate = result.isApproximate,
            highlightTerms = result.highlightTerms
        )
    }
}
