package com.lin0721.linmusic.core.model

import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformQualityOptionsTest {

    @Test
    fun optionsMatchSupportedLevelsPerPlatform() {
        val netease = PlatformQualityOptions.optionsFor(MusicPlatform.NETEASE)
        val kugou = PlatformQualityOptions.optionsFor(MusicPlatform.KUGOU)
        val qq = PlatformQualityOptions.optionsFor(MusicPlatform.QQ)

        assertEquals(DOWNLOAD_QUALITY_LEVELS, netease)
        assertFalse("higher" in kugou)
        assertFalse("dolby" in kugou)
        assertTrue("sky" in kugou)
        assertTrue("jymaster" in kugou)

        assertFalse("higher" in qq)
        assertFalse("dolby" in qq)
        assertTrue("sky" in qq)
        assertTrue("jymaster" in qq)
    }

    @Test
    fun normalizePlatformMapsUnsupportedToNetease() {
        assertEquals(MusicPlatform.NETEASE, PlatformQualityOptions.normalizePlatform(MusicPlatform.NETEASE))
        assertEquals(MusicPlatform.KUGOU, PlatformQualityOptions.normalizePlatform(MusicPlatform.KUGOU))
        assertEquals(MusicPlatform.QQ, PlatformQualityOptions.normalizePlatform(MusicPlatform.QQ))
        assertEquals(MusicPlatform.NETEASE, PlatformQualityOptions.normalizePlatform(MusicPlatform.LOCAL))
        assertEquals(MusicPlatform.NETEASE, PlatformQualityOptions.normalizePlatform(null))
    }

    @Test
    fun normalizeDowngradesUnsupportedQualities() {
        assertEquals("dolby", PlatformQualityOptions.normalize(MusicPlatform.NETEASE, "dolby"))
        assertEquals("sky", PlatformQualityOptions.normalize(MusicPlatform.KUGOU, "dolby"))
        assertEquals("sky", PlatformQualityOptions.normalize(MusicPlatform.QQ, "dolby"))

        assertEquals("higher", PlatformQualityOptions.normalize(MusicPlatform.NETEASE, "higher"))
        assertEquals("standard", PlatformQualityOptions.normalize(MusicPlatform.KUGOU, "higher"))
        assertEquals("standard", PlatformQualityOptions.normalize(MusicPlatform.QQ, "higher"))

        assertEquals("lossless", PlatformQualityOptions.normalize(MusicPlatform.QQ, "unknown", fallback = "lossless"))
        assertEquals("standard", PlatformQualityOptions.normalize(MusicPlatform.KUGOU, null, fallback = "higher"))
    }
}
