package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformEnablementTest {

    @Test
    fun `SettingsPreferences 为空时各平台默认启用`() = runTest {
        val enablement = PlatformEnablement(settingsPreferences = null)
        MusicPlatform.entries.forEach { platform ->
            assertTrue(platform.name, enablement.isEnabled(platform))
        }
    }

    @Test
    fun `QQ 与酷狗默认开启，开关互不影响`() = runTest {
        val settings = SettingsPreferences(InMemoryPreferencesStore())
        val enablement = PlatformEnablement(settings)

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertTrue(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.QQ))
        assertEquals(
            setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU, MusicPlatform.QQ),
            enablement.observeEnabledPlatforms().first()
        )

        settings.saveQqPlatformEnabled(false)
        settings.saveKugouPlatformEnabled(false)

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
        assertEquals(setOf(MusicPlatform.NETEASE), enablement.observeEnabledPlatforms().first())

        settings.saveQqPlatformEnabled(true)

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.QQ))
        assertTrue(enablement.observe(MusicPlatform.QQ).first())
        assertEquals(setOf(MusicPlatform.NETEASE, MusicPlatform.QQ), enablement.observeEnabledPlatforms().first())

        settings.saveQqPlatformEnabled(false)
        assertFalse(enablement.observe(MusicPlatform.QQ).first())
        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
    }

    @Test
    fun `QQ 开关影响 resolveEffectivePlatform 与 observeEffectivePlatform`() = runTest {
        val settings = SettingsPreferences(InMemoryPreferencesStore())
        val enablement = PlatformEnablement(settings)
        val platformFlow = MutableStateFlow(MusicPlatform.QQ)
        settings.saveQqPlatformEnabled(false)

        assertEquals(MusicPlatform.NETEASE, enablement.resolveEffectivePlatform(MusicPlatform.QQ))
        assertEquals(MusicPlatform.LOCAL, enablement.resolveEffectivePlatform(MusicPlatform.LOCAL))
        assertEquals(MusicPlatform.NETEASE, enablement.observeEffectivePlatform(platformFlow).first())

        settings.saveQqPlatformEnabled(true)

        assertEquals(MusicPlatform.QQ, enablement.resolveEffectivePlatform(MusicPlatform.QQ))
        assertEquals(MusicPlatform.QQ, enablement.observeEffectivePlatform(platformFlow).first())

        settings.saveQqPlatformEnabled(false)

        assertEquals(MusicPlatform.NETEASE, enablement.resolveEffectivePlatform(MusicPlatform.QQ))
        assertEquals(MusicPlatform.NETEASE, enablement.observeEffectivePlatform(platformFlow).first())
    }

    @Test
    fun `自定义 checker 返回 false 时网易云仍恒为 true`() = runTest {
        val enablement = PlatformEnablement { false }

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
    }

    @Test
    fun `自定义 checker 可单独关闭 QQ 而不影响其他平台`() = runTest {
        val enablement = PlatformEnablement { it != MusicPlatform.QQ }

        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
        assertTrue(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
    }

    @Test
    fun `关闭后仅 QQ 曲目退回外部链路且酷狗仍交由平台仓库处理`() = runTest {
        val settings = SettingsPreferences(InMemoryPreferencesStore())
        val enablement = PlatformEnablement(settings)
        settings.saveKugouPlatformEnabled(false)
        settings.saveQqPlatformEnabled(false)

        assertFalse(enablement.routesToRepository(MusicPlatform.QQ))
        assertTrue(enablement.routesToRepository(MusicPlatform.KUGOU))
        assertFalse(enablement.routesToRepository(MusicPlatform.NETEASE))

        settings.saveQqPlatformEnabled(true)
        assertTrue(enablement.routesToRepository(MusicPlatform.QQ))
    }
}
