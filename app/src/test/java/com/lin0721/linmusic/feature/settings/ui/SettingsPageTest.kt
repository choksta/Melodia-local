package com.lin0721.linmusic.feature.settings.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class SettingsPageTest {

    @Test
    fun `均衡器逐级返回到播放设置再到主菜单`() {
        val playback = SettingsPage.Equalizer.parent
        assertEquals(SettingsPage.SubMenu(SettingsSubMenu.PLAYBACK), playback)
        assertEquals(SettingsPage.Main, playback.parent)
        assertEquals(SettingsPage.Main, SettingsPage.SubMenu(SettingsSubMenu.AI_GUIDE).parent)
    }

    @Test
    fun `每一级都比上一级更深以决定滑动方向`() {
        val pages = SettingsSubMenu.entries.map { SettingsPage.SubMenu(it) } + SettingsPage.Equalizer
        pages.forEach { assertTrue("$it", it.depth > it.parent.depth) }
    }

    @Test
    fun `页面重建后仍能还原当前层级`() {
        listOf(SettingsPage.Main, SettingsPage.SubMenu(SettingsSubMenu.PLAYBACK), SettingsPage.Equalizer).forEach { page ->
            val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).writeObject(page) }.toByteArray()
            assertEquals(page, ObjectInputStream(ByteArrayInputStream(bytes)).readObject())
        }
    }
}
