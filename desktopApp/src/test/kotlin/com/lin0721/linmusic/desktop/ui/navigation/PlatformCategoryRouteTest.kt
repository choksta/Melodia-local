package com.lin0721.linmusic.desktop.ui.navigation

import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformCategoryRouteTest {
    @Test
    fun `PlatformCategory 缺省平台参数按酷狗处理`() {
        val route = DesktopRoute.PlatformCategory(
            categoryId = 1,
            name = "流行",
            parentCategoryId = 10,
            parentCategoryName = "曲风",
            colorIndex = 2
        )
        assertEquals(MusicPlatform.KUGOU, route.platform)
    }

    @Test
    fun `PlatformCategory 支持携带 QQ 平台参数`() {
        val route = DesktopRoute.PlatformCategory(
            categoryId = 2,
            name = "国语",
            parentCategoryId = 20,
            parentCategoryName = "语种",
            colorIndex = 1,
            platform = MusicPlatform.QQ
        )
        assertEquals(MusicPlatform.QQ, route.platform)
    }
}
