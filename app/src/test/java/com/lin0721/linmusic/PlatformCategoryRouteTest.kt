package com.lin0721.linmusic

import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformCategoryRouteTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `PlatformCategory 反序列化缺少 platform 字段时默认酷狗`() {
        val legacyJson = """{"categoryId":1,"categoryName":"流行","parentCategoryId":10,"parentCategoryName":"曲风","colorIndex":2}"""
        val decoded = json.decodeFromString<Screen.PlatformCategory>(legacyJson)
        assertEquals(MusicPlatform.KUGOU, decoded.platform)
        assertEquals(1, decoded.categoryId)
    }

    @Test
    fun `PlatformCategory 反序列化保留 QQ 平台字段`() {
        val qqJson = """{"categoryId":2,"categoryName":"国语","parentCategoryId":20,"parentCategoryName":"语种","colorIndex":1,"platform":"QQ"}"""
        val decoded = json.decodeFromString<Screen.PlatformCategory>(qqJson)
        assertEquals(MusicPlatform.QQ, decoded.platform)
    }
}
