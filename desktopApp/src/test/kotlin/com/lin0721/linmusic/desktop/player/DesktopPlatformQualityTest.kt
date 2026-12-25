package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.model.PlatformQualityOptions
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopPlatformQualityTest {

    private lateinit var dir: File
    private lateinit var settings: SettingsPreferences

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-desktop-quality-test").toFile()
        settings = SettingsPreferences(PreferencesStores.get(File(dir, "settings.preferences_pb")))
    }

    @After
    fun tearDown() {
        if (::dir.isInitialized) dir.deleteRecursively()
    }

    @Test
    fun wifiAndDownloadQualityAreIsolatedPerPlatform() = runBlocking {
        settings.saveWifiQuality(MusicPlatform.NETEASE, "dolby")
        settings.saveWifiQuality(MusicPlatform.KUGOU, "hires")
        settings.saveWifiQuality(MusicPlatform.QQ, "jymaster")

        settings.saveDownloadQuality(MusicPlatform.NETEASE, "jymaster")
        settings.saveDownloadQuality(MusicPlatform.KUGOU, "exhigh")
        settings.saveDownloadQuality(MusicPlatform.QQ, "sky")

        assertEquals("dolby", settings.wifiQuality(MusicPlatform.NETEASE).first())
        assertEquals("hires", settings.wifiQuality(MusicPlatform.KUGOU).first())
        assertEquals("jymaster", settings.wifiQuality(MusicPlatform.QQ).first())
        // 非三大平台统一回退网易云设置
        assertEquals("dolby", settings.wifiQuality(MusicPlatform.LOCAL).first())

        assertEquals("jymaster", settings.downloadQuality(MusicPlatform.NETEASE).first())
        assertEquals("exhigh", settings.downloadQuality(MusicPlatform.KUGOU).first())
        assertEquals("sky", settings.downloadQuality(MusicPlatform.QQ).first())
        assertEquals("jymaster", settings.downloadQuality(MusicPlatform.LOCAL).first())
    }

    @Test
    fun platformOptionsExcludeUnsupportedTiers() {
        val netease = PlatformQualityOptions.optionsFor(MusicPlatform.NETEASE)
        val kugou = PlatformQualityOptions.optionsFor(MusicPlatform.KUGOU)
        val qq = PlatformQualityOptions.optionsFor(MusicPlatform.QQ)

        assertTrue("higher" in netease)
        assertTrue("dolby" in netease)
        assertFalse("higher" in kugou)
        assertFalse("dolby" in kugou)
        assertFalse("higher" in qq)
        assertFalse("dolby" in qq)
    }
}
