package com.lin0721.linmusic.core.preferences

import com.lin0721.linmusic.core.i18n.AppLanguage
import com.lin0721.linmusic.core.lanlink.LanLinkPlaybackMode
import com.lin0721.linmusic.core.lanlink.LanLinkPlaybackModeState
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerConfig
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SettingsPreferencesTest {

    private lateinit var dir: File
    private lateinit var settings: SettingsPreferences

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-prefs-test").toFile()
        settings = SettingsPreferences(PreferencesStores.get(File(dir, "settings.preferences_pb")))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun fullScreenLyricKeepScreenOnDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.fullScreenLyricKeepScreenOn.first())

        settings.saveFullScreenLyricKeepScreenOn(true)
        assertEquals(true, settings.fullScreenLyricKeepScreenOn.first())

        settings.saveFullScreenLyricKeepScreenOn(false)
        assertEquals(false, settings.fullScreenLyricKeepScreenOn.first())
    }

    @Test
    fun bottomBarGradientDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.bottomBarGradient.first())

        settings.saveBottomBarGradient(true)
        assertEquals(true, settings.bottomBarGradient.first())

        settings.saveBottomBarGradient(false)
        assertEquals(false, settings.bottomBarGradient.first())
    }

    @Test
    fun personalFmModeDefaultsToDefaultAndPersists() = runBlocking {
        assertEquals(PersonalFmMode.DEFAULT, settings.personalFmMode.first())

        settings.savePersonalFmMode(PersonalFmMode.NIGHT_EMO)
        assertEquals(PersonalFmMode.NIGHT_EMO, settings.personalFmMode.first())

        settings.savePersonalFmMode(PersonalFmMode.EXPLORE)
        assertEquals(PersonalFmMode.EXPLORE, settings.personalFmMode.first())
    }

    @Test
    fun alwaysShowLikedBadgeDefaultsToTrueAndPersists() = runBlocking {
        assertEquals(true, settings.alwaysShowLikedBadge.first())

        settings.saveAlwaysShowLikedBadge(false)
        assertFalse(settings.alwaysShowLikedBadge.first())

        settings.saveAlwaysShowLikedBadge(true)
        assertEquals(true, settings.alwaysShowLikedBadge.first())
    }

    @Test
    fun homeSearchButtonAndDiscoveryTogglesDefaultToTrueAndPersist() = runBlocking {
        assertEquals(true, settings.homeSearchButtonEnabled.first())
        assertEquals(true, settings.hotSearchEnabled.first())
        assertEquals(true, settings.playlistTagsEnabled.first())

        settings.saveHomeSearchButtonEnabled(false)
        settings.saveHotSearchEnabled(false)
        settings.savePlaylistTagsEnabled(false)

        assertFalse(settings.homeSearchButtonEnabled.first())
        assertFalse(settings.hotSearchEnabled.first())
        assertFalse(settings.playlistTagsEnabled.first())

        settings.saveHomeSearchButtonEnabled(true)
        assertEquals(true, settings.homeSearchButtonEnabled.first())
    }

    @Test
    fun sidebarMessageDefaultsToTrueAndPersists() = runBlocking {
        assertEquals(true, settings.sidebarMessageEnabled.first())

        settings.saveSidebarMessageEnabled(false)
        assertFalse(settings.sidebarMessageEnabled.first())

        settings.saveSidebarMessageEnabled(true)
        assertEquals(true, settings.sidebarMessageEnabled.first())
    }

    @Test
    fun tabletPlayerStylesPersistIndependentlyAndFallBackToCover() = runBlocking {
        assertEquals(TabletLandscapeStyle.COVER, settings.tabletLandscapeStyle.first())
        assertEquals(TabletPortraitStyle.COVER, settings.tabletPortraitStyle.first())

        settings.saveTabletLandscapeStyle(TabletLandscapeStyle.SLEEVE)
        assertEquals(TabletLandscapeStyle.SLEEVE, settings.tabletLandscapeStyle.first())
        assertEquals(TabletPortraitStyle.COVER, settings.tabletPortraitStyle.first())

        settings.saveTabletPortraitStyle(TabletPortraitStyle.LYRICS)
        assertEquals(TabletLandscapeStyle.SLEEVE, settings.tabletLandscapeStyle.first())
        assertEquals(TabletPortraitStyle.LYRICS, settings.tabletPortraitStyle.first())

        assertEquals(TabletLandscapeStyle.COVER, TabletLandscapeStyle.fromKey("unknown"))
        assertEquals(TabletPortraitStyle.COVER, TabletPortraitStyle.fromKey(null))
    }

    @Test
    fun decryptComponentPromptSuppressedDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.decryptComponentPromptSuppressed.first())

        settings.setDecryptComponentPromptSuppressed(true)
        assertEquals(true, settings.decryptComponentPromptSuppressed.first())

        settings.setDecryptComponentPromptSuppressed(false)
        assertFalse(settings.decryptComponentPromptSuppressed.first())
    }

    @Test
    fun perPlatformQualityPersistsIndependentlyAndDowngrades() = runBlocking {
        val qq = com.lin0721.linmusic.core.source.MusicPlatform.QQ
        val kugou = com.lin0721.linmusic.core.source.MusicPlatform.KUGOU
        val netease = com.lin0721.linmusic.core.source.MusicPlatform.NETEASE

        assertEquals("lossless", settings.wifiQuality(netease).first())
        assertEquals("lossless", settings.wifiQuality(kugou).first())
        assertEquals("lossless", settings.wifiQuality(qq).first())
        assertEquals("standard", settings.mobileQuality(qq).first())
        assertEquals("lossless", settings.downloadQuality(qq).first())

        settings.saveWifiQuality(netease, "dolby")
        settings.saveWifiQuality(kugou, "dolby")
        settings.saveWifiQuality(qq, "jymaster")
        settings.saveMobileQuality(kugou, "higher")
        settings.saveDownloadQuality(qq, "dolby")

        assertEquals("dolby", settings.wifiQuality(netease).first())
        assertEquals("sky", settings.wifiQuality(kugou).first())
        assertEquals("jymaster", settings.wifiQuality(qq).first())
        assertEquals("standard", settings.mobileQuality(kugou).first())
        assertEquals("sky", settings.downloadQuality(qq).first())
        assertEquals("lossless", settings.downloadQuality(netease).first())
    }

    @Test
    fun legacyGlobalQualityKeysMigrateAndDowngradePerPlatform() = runBlocking {
        val store = PreferencesStores.get(File(dir, "legacy-quality.preferences_pb"))
        store.edit { prefs ->
            prefs[stringPreferencesKey("wifi_quality")] = "dolby"
            prefs[stringPreferencesKey("mobile_quality")] = "higher"
            prefs[stringPreferencesKey("download_quality")] = "dolby"
        }
        val migrated = SettingsPreferences(store)
        val qq = com.lin0721.linmusic.core.source.MusicPlatform.QQ
        val kugou = com.lin0721.linmusic.core.source.MusicPlatform.KUGOU
        val netease = com.lin0721.linmusic.core.source.MusicPlatform.NETEASE

        assertEquals("dolby", migrated.wifiQuality(netease).first())
        assertEquals("sky", migrated.wifiQuality(kugou).first())
        assertEquals("sky", migrated.wifiQuality(qq).first())

        assertEquals("higher", migrated.mobileQuality(netease).first())
        assertEquals("standard", migrated.mobileQuality(kugou).first())
        assertEquals("standard", migrated.mobileQuality(qq).first())

        assertEquals("dolby", migrated.downloadQuality(netease).first())
        assertEquals("sky", migrated.downloadQuality(kugou).first())
        assertEquals("sky", migrated.downloadQuality(qq).first())

        migrated.saveWifiQuality(qq, "exhigh")
        assertEquals("exhigh", migrated.wifiQuality(qq).first())
        assertEquals("dolby", migrated.wifiQuality(netease).first())
    }

    @Test
    fun lanLinkPlaybackModeDefaultsToSingleDeviceAndSupportsMonotonicLwwSync() = runBlocking {
        var now = 5_000L
        val clockedSettings = SettingsPreferences(
            dataStore = PreferencesStores.get(File(dir, "clocked-settings.preferences_pb")),
            clockMs = { now }
        )

        assertEquals(LanLinkPlaybackMode.SINGLE_DEVICE, clockedSettings.lanLinkPlaybackMode.first())
        assertEquals(LanLinkPlaybackModeState(LanLinkPlaybackMode.SINGLE_DEVICE, 0L), clockedSettings.lanLinkPlaybackModeState.first())

        // 用户主动保存应持久化并使用当前时间戳
        clockedSettings.saveLanLinkPlaybackMode(LanLinkPlaybackMode.INDEPENDENT)
        assertEquals(LanLinkPlaybackMode.INDEPENDENT, clockedSettings.lanLinkPlaybackMode.first())
        assertEquals(LanLinkPlaybackModeState(LanLinkPlaybackMode.INDEPENDENT, 5_000L), clockedSettings.lanLinkPlaybackModeState.first())

        // 时钟回拨时仍保持单调递增时间戳
        now = 2_000L
        clockedSettings.saveLanLinkPlaybackMode(LanLinkPlaybackMode.SINGLE_DEVICE)
        assertEquals(LanLinkPlaybackModeState(LanLinkPlaybackMode.SINGLE_DEVICE, 5_001L), clockedSettings.lanLinkPlaybackModeState.first())

        // 旧时间戳的远端同步应被忽略，更新或相等时间戳才生效
        clockedSettings.applySynced(LanLinkPlaybackMode.INDEPENDENT, 4_000L)
        assertEquals(LanLinkPlaybackModeState(LanLinkPlaybackMode.SINGLE_DEVICE, 5_001L), clockedSettings.lanLinkPlaybackModeState.first())

        clockedSettings.applySynced(LanLinkPlaybackMode.INDEPENDENT, 6_000L)
        assertEquals(LanLinkPlaybackModeState(LanLinkPlaybackMode.INDEPENDENT, 6_000L), clockedSettings.lanLinkPlaybackModeState.first())
    }

    @Test
    fun lanLinkBackgroundKeepaliveDefaultsToTrueAndPersists() = runBlocking {
        assertEquals(true, settings.lanLinkBackgroundKeepalive.first())

        settings.saveLanLinkBackgroundKeepalive(false)
        assertFalse(settings.lanLinkBackgroundKeepalive.first())

        settings.saveLanLinkBackgroundKeepalive(true)
        assertEquals(true, settings.lanLinkBackgroundKeepalive.first())
    }

    @Test
    fun shareImageWithLinkDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.shareImageWithLink.first())

        settings.saveShareImageWithLink(true)
        assertEquals(true, settings.shareImageWithLink.first())

        settings.saveShareImageWithLink(false)
        assertFalse(settings.shareImageWithLink.first())
    }

    @Test
    fun appLanguageDefaultsToSystemAndPersists() = runBlocking {
        assertEquals(AppLanguage.SYSTEM, settings.appLanguage.first())

        settings.setAppLanguage(AppLanguage.EN)
        assertEquals(AppLanguage.EN, settings.appLanguage.first())

        settings.setAppLanguage(AppLanguage.ZH_CN)
        assertEquals(AppLanguage.ZH_CN, settings.appLanguage.first())

        settings.setAppLanguage(AppLanguage.SYSTEM)
        assertEquals(AppLanguage.SYSTEM, settings.appLanguage.first())
    }

    @Test
    fun dynamicCoverEnabledDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.dynamicCoverEnabled.first())

        settings.saveDynamicCoverEnabled(true)
        assertEquals(true, settings.dynamicCoverEnabled.first())

        settings.saveDynamicCoverEnabled(false)
        assertFalse(settings.dynamicCoverEnabled.first())
    }

    @Test
    fun tabletEdgeToEdgeCardsDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.tabletEdgeToEdgeCards.first())

        settings.saveTabletEdgeToEdgeCards(true)
        assertEquals(true, settings.tabletEdgeToEdgeCards.first())

        settings.saveTabletEdgeToEdgeCards(false)
        assertFalse(settings.tabletEdgeToEdgeCards.first())
    }

    @Test
    fun mvBackgroundEnabledDefaultsToFalseAndPersists() = runBlocking {
        assertFalse(settings.mvBackgroundEnabled.first())

        settings.saveMvBackgroundEnabled(true)
        assertEquals(true, settings.mvBackgroundEnabled.first())

        settings.saveMvBackgroundEnabled(false)
        assertFalse(settings.mvBackgroundEnabled.first())
    }

    @Test
    fun mvBackgroundResolutionDefaultsTo720AndPersists() = runBlocking {
        assertEquals(SettingsPreferences.MV_RESOLUTION_720, settings.mvBackgroundResolution.first())

        settings.saveMvBackgroundResolution(SettingsPreferences.MV_RESOLUTION_1080)
        assertEquals(SettingsPreferences.MV_RESOLUTION_1080, settings.mvBackgroundResolution.first())

        settings.saveMvBackgroundResolution(SettingsPreferences.MV_RESOLUTION_480)
        assertEquals(SettingsPreferences.MV_RESOLUTION_480, settings.mvBackgroundResolution.first())

        settings.saveMvBackgroundResolution(999)
        assertEquals(SettingsPreferences.MV_RESOLUTION_720, settings.mvBackgroundResolution.first())
    }

    @Test
    fun mvBackgroundDisplayModeDefaultsToFillAndPersists() = runBlocking {
        assertEquals(SettingsPreferences.MV_DISPLAY_MODE_FILL, settings.mvBackgroundDisplayMode.first())

        settings.saveMvBackgroundDisplayMode(SettingsPreferences.MV_DISPLAY_MODE_FIT)
        assertEquals(SettingsPreferences.MV_DISPLAY_MODE_FIT, settings.mvBackgroundDisplayMode.first())

        settings.saveMvBackgroundDisplayMode(SettingsPreferences.MV_DISPLAY_MODE_FILL)
        assertEquals(SettingsPreferences.MV_DISPLAY_MODE_FILL, settings.mvBackgroundDisplayMode.first())

        settings.saveMvBackgroundDisplayMode("unknown")
        assertEquals(SettingsPreferences.MV_DISPLAY_MODE_FILL, settings.mvBackgroundDisplayMode.first())
    }

    @Test
    fun videoCacheMaxSizeDefaultsTo512MbAndPersists() = runBlocking {
        assertEquals(SettingsPreferences.VIDEO_CACHE_SIZE_512_MB, settings.videoCacheMaxSize.first())

        settings.saveVideoCacheMaxSize(SettingsPreferences.VIDEO_CACHE_SIZE_256_MB)
        assertEquals(SettingsPreferences.VIDEO_CACHE_SIZE_256_MB, settings.videoCacheMaxSize.first())

        settings.saveVideoCacheMaxSize(SettingsPreferences.VIDEO_CACHE_SIZE_1_GB)
        assertEquals(SettingsPreferences.VIDEO_CACHE_SIZE_1_GB, settings.videoCacheMaxSize.first())

        settings.saveVideoCacheMaxSize(SettingsPreferences.VIDEO_CACHE_SIZE_2_GB)
        assertEquals(SettingsPreferences.VIDEO_CACHE_SIZE_2_GB, settings.videoCacheMaxSize.first())

        settings.saveVideoCacheMaxSize(123456L)
        assertEquals(SettingsPreferences.VIDEO_CACHE_SIZE_512_MB, settings.videoCacheMaxSize.first())
    }

    @Test
    fun equalizerConfigDefaultsPersistsAndFallsBackOnCorruptedJson() = runBlocking {
        assertFalse(settings.eqEnabled.first())
        assertEquals(EqualizerConfig(), settings.eqConfig.first())

        settings.saveEqEnabled(true)
        val presets = listOf(
            EqualizerPreset(
                id = "c1",
                name = "My EQ",
                gains = listOf(2f, 1f, 0f, -1f, -2f),
                frequencies = listOf(55, 250, 1100, 4200, 13000),
                qs = listOf(0.6f, 1.2f, 2.0f, 1.1f, 0.8f)
            )
        )
        settings.saveEqCustomPresets(presets)
        val speakerProfile = EqualizerProfile(
            presetId = "c1",
            gains = listOf(2f, 1f, 0f, -1f, -2f),
            frequencies = listOf(55, 250, 1100, 4200, 13000),
            qs = listOf(0.6f, 1.2f, 2.0f, 1.1f, 0.8f)
        )
        val defaultProfile = EqualizerProfile(presetId = "pop", gains = listOf(-1f, 2f, 4f, 2f, -1f))
        settings.saveEqProfiles(defaultProfile, mapOf("speaker" to speakerProfile))

        val loaded = settings.eqConfig.first()
        assertEquals(true, loaded.enabled)
        assertEquals(presets, loaded.customPresets)
        assertEquals(defaultProfile, loaded.defaultProfile)
        assertEquals(speakerProfile, loaded.profiles["speaker"])

        // 缺少 frequencies / qs 的旧 JSON 正常读取并回落默认值
        val legacyStore = PreferencesStores.get(File(dir, "legacy-eq.preferences_pb"))
        legacyStore.edit { prefs ->
            prefs[stringPreferencesKey("eq_custom_presets")] =
                """[{"id":"old1","name":"Legacy","gains":[1.0,2.0,0.0,-1.0,0.0]}]"""
            prefs[stringPreferencesKey("eq_profiles")] =
                """{"defaultProfile":{"presetId":"pop","gains":[-1.0,2.0,4.0,2.0,-1.0]},"profiles":{"speaker":{"presetId":"old1","gains":[1.0,2.0,0.0,-1.0,0.0]}}}"""
        }
        val legacyLoaded = SettingsPreferences(legacyStore).eqConfig.first()
        assertEquals(1, legacyLoaded.customPresets.size)
        assertEquals(EqualizerBands.FREQUENCIES_HZ, legacyLoaded.customPresets[0].frequencies)
        assertEquals(EqualizerBands.DEFAULT_QS, legacyLoaded.customPresets[0].qs)
        assertEquals(EqualizerBands.FREQUENCIES_HZ, legacyLoaded.defaultProfile.frequencies)
        assertEquals(EqualizerBands.DEFAULT_QS, legacyLoaded.profiles["speaker"]?.qs)

        val rawStore = PreferencesStores.get(File(dir, "corrupt-eq.preferences_pb"))
        rawStore.edit { prefs ->
            prefs[stringPreferencesKey("eq_custom_presets")] = "{bad json"
            prefs[stringPreferencesKey("eq_profiles")] = "not-an-object"
        }
        val corruptSettings = SettingsPreferences(rawStore)
        assertEquals(EqualizerConfig(), corruptSettings.eqConfig.first())
    }
}
