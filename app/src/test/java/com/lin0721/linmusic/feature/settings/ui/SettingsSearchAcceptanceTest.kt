package com.lin0721.linmusic.feature.settings.ui

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.AppLanguage
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsSearchAcceptanceTest {

    @Before
    fun setUp() {
        AppI18n.update(AppLanguage.ZH_CN)
    }

    @After
    fun tearDown() {
        AppI18n.update(AppLanguage.ZH_CN)
    }

    @Test
    fun acceptanceQueriesMatchExpectedSettings() {
        val cases = listOf(
            "关闭vip标识" to "显示 VIP 标识",
            "vip标识" to "显示 VIP 标识",
            "隐藏会员图标" to "显示 VIP 标识",
            "turn off vip badge" to "显示 VIP 标识",
            "怎么关闭热搜" to "热搜榜",
            "屏幕不息屏" to "歌词界面保持屏幕常亮",
            "歌词字体大小" to "歌词字号大小",
            "关闭自动更新" to "自动检查更新",
            "下载音质设置" to "默认下载音质",
            "切换深色模式" to "主题与深浅色",
            "修改下载路径" to "下载目录",
            "关闭首页搜索按钮" to "首页显示搜索按钮",
            "播放页背景" to "MV 背景",
            "wifi音质" to "Wi-Fi 环境播放音质",
            "启动自动播放" to "启动时自动播放"
        )
        cases.forEach { (query, expectedTitle) ->
            val result = SettingsSearchIndex.search(query, localMode = false)
            assertTrue(
                "Expected '$expectedTitle' for query '$query', got: ${result.entries.map { it.title }}",
                result.entries.any { it.title == expectedTitle }
            )
        }
    }

    @Test
    fun negativeAndBoundaryCases() {
        assertTrue(SettingsSearchIndex.search("量子力学").entries.isEmpty())
        assertTrue(SettingsSearchIndex.search("!!!   ...").entries.isEmpty())

        val closeResult = SettingsSearchIndex.search("关闭")
        assertFalse(closeResult.isApproximate)
        assertTrue(closeResult.entries.any { it.title.contains("关闭") || it.keywords.contains("关闭") })

        val exactResult = SettingsSearchIndex.search("热搜榜")
        assertFalse(exactResult.isApproximate)
        assertTrue(exactResult.entries.any { it.title == "热搜榜" })
    }
}
