package com.lin0721.linmusic.feature.settings.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsSearchMatcherTest {

    private fun doc(id: String, title: String, keywords: String = "", other: List<String> = emptyList()) =
        SettingsSearchDocument(
            id = id,
            titleFields = listOf(title),
            otherFields = keywords.split(' ') + other
        )

    @Test
    fun exactIgnoresSpacesSymbolsAndCase() {
        val docs = listOf(
            doc("vip", "显示 VIP 标识", "会员 badge"),
            doc("wifi", "Wi-Fi 环境播放音质", "无线")
        )
        val vipResult = SettingsSearchMatcher.search("vip标识", docs)
        assertFalse(vipResult.isApproximate)
        assertEquals(listOf("vip"), vipResult.matches.map { it.id })
        assertEquals(listOf("vip标识"), vipResult.highlightTerms)

        val wifiResult = SettingsSearchMatcher.search("WIFI音质", docs)
        assertFalse(wifiResult.isApproximate)
        assertTrue(wifiResult.matches.any { it.id == "wifi" })
        assertEquals(listOf("wifi", "音质"), wifiResult.highlightTerms)

        val wifiExact = SettingsSearchMatcher.search("wifi", docs)
        assertTrue(wifiExact.matches.any { it.id == "wifi" })
    }

    @Test
    fun fieldsDoNotGlueTogether() {
        val docs = listOf(
            doc("cross", "播放", "控制 开关", other = listOf("网络"))
        )
        assertTrue(SettingsSearchMatcher.search("播放控制", docs).isApproximate)
        assertTrue(SettingsSearchMatcher.search("控制开关", docs).isApproximate)
        assertTrue(SettingsSearchMatcher.search("开关网络", docs).isApproximate)
    }

    @Test
    fun blankAndSymbolOnlyQueriesReturnEmpty() {
        val docs = listOf(doc("vip", "显示 VIP 标识"))
        assertTrue(SettingsSearchMatcher.search("", docs).matches.isEmpty())
        assertTrue(SettingsSearchMatcher.search("   ", docs).matches.isEmpty())
        assertTrue(SettingsSearchMatcher.search("!!! --- ...", docs).matches.isEmpty())
        assertTrue(SettingsSearchMatcher.search("vip", emptyList()).matches.isEmpty())
    }

    @Test
    fun exactAndTokenizedPreferTitleHitsStably() {
        val docs = listOf(
            doc("k1", "其他设置", "vip"),
            doc("t1", "VIP 设置 A"),
            doc("k2", "另一设置", "vip"),
            doc("t2", "VIP 设置 B")
        )
        val result = SettingsSearchMatcher.search("vip", docs)
        assertEquals(listOf("t1", "t2", "k1", "k2"), result.matches.map { it.id })
    }

    @Test
    fun tokenizedStripsChineseAndEnglishIntentWords() {
        val docs = listOf(
            doc("vip", "显示 VIP 标识", "会员 图标 badge")
        )
        val zhResult = SettingsSearchMatcher.search("关闭vip标识", docs)
        assertFalse(zhResult.isApproximate)
        assertEquals(listOf("vip"), zhResult.matches.map { it.id })

        val enResult = SettingsSearchMatcher.search("turn off vip badge", docs)
        assertFalse(enResult.isApproximate)
        assertEquals(listOf("vip"), enResult.matches.map { it.id })
    }

    @Test
    fun standaloneIntentWordMatchesExactLevel() {
        val docs = listOf(
            doc("close", "定时关闭", "睡眠"),
            doc("other", "播放参数")
        )
        val result = SettingsSearchMatcher.search("关闭", docs)
        assertFalse(result.isApproximate)
        assertEquals(listOf("close"), result.matches.map { it.id })
    }

    @Test
    fun approximateMatchesWhenAtLeastHalfUnitsHitAndCapsAtEight() {
        val docs = (1..12).map { i ->
            doc("d$i", if (i <= 2) "歌词大小字体 $i" else "歌词大小相关 $i", "字体")
        }
        val result = SettingsSearchMatcher.search("歌词字体大小", docs)
        assertTrue(result.isApproximate)
        assertEquals(8, result.matches.size)
        // 标题命中更多单元的排在前面
        assertTrue(result.matches[0].score > result.matches[2].score)
    }

    @Test
    fun approximateIgnoresSingleCharacterTokens() {
        val docs = listOf(doc("a", "Audio 参数"))
        assertTrue(SettingsSearchMatcher.search("量子a", docs).matches.isEmpty())
    }

    @Test
    fun unrelatedQueriesReturnEmpty() {
        val docs = listOf(doc("a", "播放参数"))
        assertTrue(SettingsSearchMatcher.search("量子", docs).matches.isEmpty())
        assertTrue(SettingsSearchMatcher.search("quantum", docs).matches.isEmpty())
    }

    @Test
    fun highlightRangesHandleSymbolsDuplicatesAndMerging() {
        assertEquals(
            listOf(3..8),
            SettingsSearchMatcher.highlightRanges("显示 VIP 标识", listOf("vip标识"))
        )
        assertEquals(
            listOf(0..1, 5..6),
            SettingsSearchMatcher.highlightRanges("歌词界面与歌词设置", listOf("歌词"))
        )
        assertEquals(
            listOf(0..3),
            SettingsSearchMatcher.highlightRanges("显示隐藏图标", listOf("显示", "隐藏"))
        )
        assertEquals(emptyList(), SettingsSearchMatcher.highlightRanges("", listOf("vip")))
        assertEquals(emptyList(), SettingsSearchMatcher.highlightRanges("显示 VIP", emptyList()))
    }
}
