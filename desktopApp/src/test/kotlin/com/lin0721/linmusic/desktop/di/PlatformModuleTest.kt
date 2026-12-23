package com.lin0721.linmusic.desktop.di

import com.lin0721.linmusic.desktop.platform.AutoStartService
import com.lin0721.linmusic.desktop.platform.BrowserLocator
import com.lin0721.linmusic.desktop.platform.GlobalHotkeyService
import com.lin0721.linmusic.desktop.platform.LoopbackCaptureService
import com.lin0721.linmusic.desktop.platform.MediaSessionService
import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.lin0721.linmusic.desktop.platform.fallback.fallbackPlatformModule
import com.lin0721.linmusic.desktop.platform.linux.LinuxAutoStart
import com.lin0721.linmusic.desktop.platform.linux.LinuxWindowEffects
import com.lin0721.linmusic.desktop.platform.linux.MprisMediaSession
import com.lin0721.linmusic.desktop.platform.linux.linuxPlatformModule
import com.lin0721.linmusic.desktop.platform.macos.MacOsMediaSession
import com.lin0721.linmusic.desktop.platform.macos.MacOsWindowEffects
import com.lin0721.linmusic.desktop.platform.macos.macOsPlatformModule
import com.lin0721.linmusic.desktop.platform.windows.windowsPlatformModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication

class PlatformModuleTest {

    @Test
    fun selectsWindowsModuleOnWindows() {
        assertSame(windowsPlatformModule, platformModuleFor("Windows 11"))
        assertSame(windowsPlatformModule, platformModuleFor("windows 10"))
    }

    @Test
    fun selectsLinuxModuleOnLinux() {
        assertSame(linuxPlatformModule, platformModuleFor("Linux"))
        assertSame(linuxPlatformModule, platformModuleFor("linux"))
    }

    @Test
    fun selectsMacOsModuleOnMac() {
        assertSame(macOsPlatformModule, platformModuleFor("Mac OS X"))
        assertSame(macOsPlatformModule, platformModuleFor("macOS"))
        val koin = koinApplication { modules(macOsPlatformModule) }.koin
        assertTrue(koin.get<MediaSessionService>() is MacOsMediaSession)
        assertTrue(koin.get<MediaSessionService>().requiresStandaloneMediaKeyToggle)
        val effects = koin.get<WindowEffects>()
        assertTrue(effects is MacOsWindowEffects)
        assertTrue(effects.titleBarStartInset() > 0f)
        koin.close()
    }

    @Test
    fun fallsBackOnOtherSystems() {
        assertSame(fallbackPlatformModule, platformModuleFor("FreeBSD"))
        assertSame(fallbackPlatformModule, platformModuleFor(""))
    }

    // 各模块都要能解析出全部平台服务，缺一个启动时才会暴露
    @Test
    fun allModulesProvideEveryService() {
        listOf(windowsPlatformModule, linuxPlatformModule, macOsPlatformModule, fallbackPlatformModule).forEach { module ->
            val koin = koinApplication { modules(module) }.koin
            assertNotNull(koin.get<MediaSessionService>())
            assertNotNull(koin.get<GlobalHotkeyService>())
            assertNotNull(koin.get<AutoStartService>())
            assertNotNull(koin.get<WindowEffects>())
            assertNotNull(koin.get<BrowserLocator>())
            assertNotNull(koin.get<LoopbackCaptureService>())
            koin.close()
        }
    }

    @Test
    fun linuxModuleResolvesNativeImplementations() {
        val koin = koinApplication { modules(linuxPlatformModule) }.koin
        val media = koin.get<MediaSessionService>()
        assertTrue(media is MprisMediaSession)
        assertFalse(media.requiresStandaloneMediaKeyToggle)
        val effects = koin.get<WindowEffects>()
        assertTrue(effects is LinuxWindowEffects)
        assertEquals(0f, effects.titleBarStartInset(), 0.01f)
        assertTrue(koin.get<AutoStartService>() is LinuxAutoStart)
        koin.close()
    }

    @Test
    fun windowsAndFallbackDoNotRequireStandaloneMediaKeyToggle() {
        listOf(windowsPlatformModule, fallbackPlatformModule).forEach { module ->
            val koin = koinApplication { modules(module) }.koin
            assertFalse(koin.get<MediaSessionService>().requiresStandaloneMediaKeyToggle)
            assertEquals(0f, koin.get<WindowEffects>().titleBarStartInset(), 0.01f)
            koin.close()
        }
    }

    @Test
    fun fallbackDisablesEverything() {
        val koin = koinApplication { modules(fallbackPlatformModule) }.koin
        assertFalse(koin.get<MediaSessionService>().start())
        assertFalse(koin.get<GlobalHotkeyService>().isSupported)
        assertNotNull(koin.get<AutoStartService>().unavailableReason)
        assertFalse(koin.get<WindowEffects>().supportsClickThrough)
        assertFalse(koin.get<WindowEffects>().supportsBorderlessFullscreen)
        assertNull(koin.get<BrowserLocator>().findChromiumBrowser())
        assertFalse(koin.get<LoopbackCaptureService>().isSupported)
        koin.close()
    }
}
