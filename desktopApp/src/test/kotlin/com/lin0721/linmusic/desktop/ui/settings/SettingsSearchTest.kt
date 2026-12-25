package com.lin0721.linmusic.desktop.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    private fun entry(
        key: String,
        category: SettingsCategory,
        title: String,
        subtitle: String? = null,
        keywords: List<String> = emptyList(),
        group: String? = null
    ) = SettingsEntry(key, category, title, subtitle, keywords, group) {}

    @Test
    fun blankQueryKeepsAllEntriesInCategoryOrder() {
        val entries = listOf(
            entry("cacheDir", SettingsCategory.Storage, "缓存目录"),
            entry("vip", SettingsCategory.Playback, "显示 VIP 标识")
        )
        val result = searchSettingsEntries("   ", entries)
        assertFalse(result.isApproximate)
        assertTrue(result.highlightTerms.isEmpty())
        assertEquals(listOf(SettingsCategory.Playback, SettingsCategory.Storage), result.sections.map { it.first })
        assertEquals(2, result.sections.sumOf { it.second.size })
    }

    @Test
    fun closeVipBadgeMatchesVipBadgeEntry() {
        val entries = listOf(
            entry("vip", SettingsCategory.Playback, "显示 VIP 标识", keywords = listOf("VIP", "badge", "会员", "图标")),
            entry("cache", SettingsCategory.Storage, "缓存目录")
        )
        val result = searchSettingsEntries("关闭vip标识", entries)
        assertFalse(result.isApproximate)
        assertEquals(listOf("vip"), result.sections.flatMap { it.second }.map { it.key })
    }

    @Test
    fun matchesCategoryLabel() {
        val categoryLabel = SettingsCategory.Storage.label
        val entries = listOf(
            entry("cache", SettingsCategory.Storage, "缓存目录"),
            entry("vip", SettingsCategory.Playback, "显示 VIP 标识")
        )
        val result = searchSettingsEntries(categoryLabel, entries)
        assertFalse(result.isApproximate)
        assertEquals(listOf("cache"), result.sections.flatMap { it.second }.map { it.key })
    }

    @Test
    fun approximateSortsCategoriesByMaxScoreAndPreservesInternalOrder() {
        val entries = listOf(
            entry("p1", SettingsCategory.Playback, "其他播放", keywords = listOf("歌词", "字体", "大小"), group = "A"),
            entry("i1", SettingsCategory.Interface, "歌词设置项", keywords = listOf("字体", "大小"), group = "G1"),
            entry("i2", SettingsCategory.Interface, "歌词大小设置", keywords = listOf("字体"), group = "G2")
        )
        val result = searchSettingsEntries("歌词字体大小", entries)
        assertTrue(result.isApproximate)
        // Interface 的最高分（i2 标题命中 2 个单元）高于 Playback（仅关键词命中）
        assertEquals(SettingsCategory.Interface, result.sections.first().first)
        // 分类内部保持原顺序，不打乱 group 小标题
        assertEquals(listOf("i1", "i2"), result.sections.first().second.map { it.key })
    }

    @Test
    fun unrelatedQueryReturnsEmpty() {
        val entries = listOf(entry("cache", SettingsCategory.Storage, "缓存目录"))
        val result = searchSettingsEntries("量子力学", entries)
        assertTrue(result.sections.isEmpty())
        assertEquals(0, result.sections.sumOf { it.second.size })
    }
}
