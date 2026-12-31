package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.kugou.KugouSearchService
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqSearchService
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HotSearchBoardsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun newKugouService(): KugouSearchService {
        val store = InMemoryPreferencesStore()
        val config = KugouConfig()
        val deviceStore = KugouDeviceStore(store)
        val prefs = UserPreferences(store)
        return KugouSearchService(config, KugouGatewayClient(config, deviceStore, prefs))
    }

    private fun newQqService(): QqSearchService {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        return QqSearchService(QqCgiClient(QqConfig(), prefs))
    }

    @Test
    fun `酷狗热搜按榜分组、榜内去重、跨榜不去重、空榜丢弃且图标0置空`() {
        val sample = json.parseToJsonElement(
            """
            {
              "timestamp": 1798381735,
              "list": [
                {
                  "name": "热搜榜",
                  "keywords": [
                    {"reason": "只为见你一面", "keyword": "只为见你一面", "icon": 0},
                    {"reason": "重复词", "keyword": "只为见你一面", "icon": 0},
                    {"reason": "白日梦醒", "keyword": "白日梦醒", "icon": 0}
                  ]
                },
                {
                  "name": "空榜",
                  "keywords": []
                },
                {
                  "name": "飙升榜",
                  "keywords": [
                    {"reason": "只为见你一面", "keyword": "只为见你一面", "icon": 0},
                    {"reason": "", "keyword": "天菩萨", "icon": 0}
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val result = newKugouService().parseHotSearchBoards(sample)
        assertEquals(1798381735_000L, result.updatedAt)
        assertEquals(2, result.boards.size)
        assertEquals("热搜榜", result.boards[0].name)
        assertEquals(listOf("只为见你一面", "白日梦醒"), result.boards[0].items.map { it.keyword })
        assertNull(result.boards[0].items[0].iconUrl)
        assertEquals("飙升榜", result.boards[1].name)
        assertEquals(listOf("只为见你一面", "天菩萨"), result.boards[1].items.map { it.keyword })
        assertEquals("", result.boards[1].items[1].reason)
    }

    @Test
    fun `QQ 热搜封面取 cover_pic_url 兜底 pic_url、描述去正在热搜、更新时间按上海时区解析`() {
        val sample = json.parseToJsonElement(
            """
            {
              "hotkey_time": "202612272320",
              "vec_hotkey": [
                {
                  "query": "my time",
                  "title": "My Time",
                  "score": "2527564",
                  "description": " 巅峰少年新歌空降 ",
                  "cover_pic_url": "http://y.gtimg.cn/cover.jpg",
                  "pic_url": "https://y.qq.com/pic.png"
                },
                {
                  "query": "白日梦醒 陈小春",
                  "title": "白日梦醒 陈小春",
                  "score": "1410594",
                  "description": "  正在热搜  ",
                  "cover_pic_url": "",
                  "pic_url": "https://y.qq.com/fallback.png"
                }
              ]
            }
            """.trimIndent()
        ).jsonObject
        val service = newQqService()
        val result = service.parseHotSearchBoards(sample)
        val expectedMillis = LocalDateTime.of(2026, 12, 27, 23, 20)
            .atZone(ZoneId.of("Asia/Shanghai"))
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, result.updatedAt)
        assertEquals(2, result.items.size)
        assertEquals("http://y.gtimg.cn/cover.jpg", result.items[0].coverUrl)
        assertNull(result.items[0].iconUrl)
        assertEquals("巅峰少年新歌空降", result.items[0].description)
        assertEquals("https://y.qq.com/fallback.png", result.items[1].coverUrl)
        assertEquals("", result.items[1].description)
        assertTrue(service.parseQqHotkeyTimeMillis("bad") == 0L)
        assertTrue(service.parseQqHotkeyTimeMillis("202613999999") == 0L)
        assertTrue(service.parseQqHotkeyTimeMillis("") == 0L)
    }
}
