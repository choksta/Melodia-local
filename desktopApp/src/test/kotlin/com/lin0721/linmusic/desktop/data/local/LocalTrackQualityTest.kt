package com.lin0721.linmusic.desktop.data.local

import org.jaudiotagger.audio.generic.GenericAudioHeader
import org.jaudiotagger.audio.mp4.EncoderType
import org.jaudiotagger.audio.mp4.Mp4AudioHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalTrackQualityTest {

    @Test
    fun inferDesktopAudioQualityUsesHeaderPropertiesAndExtensionFallback() {
        assertEquals("hires", inferDesktopAudioQuality("flac", 1411, 96_000, 16, 0L, 0L))
        assertEquals("hires", inferDesktopAudioQuality("wav", 1411, 48_000, 24, 0L, 0L))
        assertEquals("lossless", inferDesktopAudioQuality("flac", 900, 44_100, 16, 0L, 0L))
        assertEquals("lossless", inferDesktopAudioQuality("ape", 0, 0, 0, 0L, 0L))
        assertEquals("exhigh", inferDesktopAudioQuality("mp3", 320, 44_100, 16, 0L, 0L))
        assertEquals("higher", inferDesktopAudioQuality("m4a", 192, 44_100, 16, 0L, 0L))
        assertEquals("standard", inferDesktopAudioQuality("mp3", 128, 44_100, 16, 0L, 0L))
        // 读不到头部码率时按文件大小与时长估算（4_000_000 * 8 / 100_000 = 320 kbps）
        assertEquals("exhigh", inferDesktopAudioQuality("mp3", 0, 0, 0, 4_000_000L, 100_000L))
        assertEquals("", inferDesktopAudioQuality("mp3", 0, 0, 0, 0L, 0L))
    }

    @Test
    fun inferDesktopAudioQualityHandlesAlacAndAacInsideM4a() {
        val alacHeader = Mp4AudioHeader().apply {
            encodingType = EncoderType.APPLE_LOSSLESS.description
            format = EncoderType.APPLE_LOSSLESS.description
            setSamplingRate(44_100)
            bitsPerSample = 24
            setBitRate(1577)
        }
        val alacCodec = resolveDesktopAudioCodec(alacHeader)
        assertEquals("alac", alacCodec)
        assertEquals(
            "hires",
            inferDesktopAudioQuality("m4a", 1577, 44_100, 24, 0L, 0L, codec = alacCodec)
        )
        assertEquals(
            "lossless",
            inferDesktopAudioQuality("m4a", 900, 44_100, 16, 0L, 0L, codec = alacCodec)
        )

        val aacHeader = Mp4AudioHeader().apply {
            encodingType = EncoderType.AAC.description
            format = EncoderType.AAC.description
            setSamplingRate(44_100)
            setBitRate(256)
        }
        val aacCodec = resolveDesktopAudioCodec(aacHeader)
        assertEquals("aac", aacCodec)
        assertEquals(
            "exhigh",
            inferDesktopAudioQuality("m4a", 256, 44_100, 16, 0L, 0L, codec = aacCodec)
        )

        // 编码读取失败时回退为扩展名 + 码率估算，不崩溃
        assertNull(resolveDesktopAudioCodec(null))
        assertEquals("", inferDesktopAudioQuality("m4a", 0, 0, 0, 0L, 0L, codec = null))
    }

    @Test
    fun inferDesktopAudioQualityHandlesDsfAndDffHeadersAndFallback() {
        val dsfHeader = GenericAudioHeader().apply {
            encodingType = "DSF"
            format = "Dsf"
            setSamplingRate(11_289_600)
            bitsPerSample = 1
            channelNumber = 2
            setBitRate(22_579_200)
        }
        val dsfCodec = resolveDesktopAudioCodec(dsfHeader)
        assertEquals("dsd", dsfCodec)
        val dsfBitrateKbps = resolveDesktopBitrateKbps(dsfHeader, dsfCodec)
        assertEquals(22_579, dsfBitrateKbps)
        assertEquals(
            "hires",
            inferDesktopAudioQuality("dsf", dsfBitrateKbps, 11_289_600, 1, 0L, 0L, codec = dsfCodec)
        )

        val dffHeader = GenericAudioHeader().apply {
            encodingType = "DFF"
            setSamplingRate(2_822_400)
            bitsPerSample = 1
            channelNumber = 2
            setBitRate(5_644_800)
        }
        val dffCodec = resolveDesktopAudioCodec(dffHeader)
        assertEquals("dsd", dffCodec)
        val dffBitrateKbps = resolveDesktopBitrateKbps(dffHeader, dffCodec)
        assertEquals(5_644, dffBitrateKbps)
        assertEquals(
            "hires",
            inferDesktopAudioQuality("dff", dffBitrateKbps, 2_822_400, 1, 0L, 0L, codec = dffCodec)
        )

        // 若上游已返回 kbps 或为普通格式，不重复除以 1000
        val dsfAlreadyKbps = GenericAudioHeader().apply {
            encodingType = "DSF"
            setBitRate(5_644)
        }
        assertEquals(5_644, resolveDesktopBitrateKbps(dsfAlreadyKbps))
        val flacHeader = GenericAudioHeader().apply {
            encodingType = "FLAC"
            setBitRate(1_411)
        }
        assertEquals(1_411, resolveDesktopBitrateKbps(flacHeader))
        assertEquals(0, resolveDesktopBitrateKbps(null))

        // 旧记录 quality 为 null 时兜底仍按无损处理，不再判为 exhigh
        val legacyDsf = LocalTrack(path = "/music/track.dsf", title = "A", artist = "B", quality = null)
        assertEquals("lossless", legacyDsf.resolvedQuality())
        val legacyDsfSized = LocalTrack(
            path = "/music/track.dsf",
            title = "A",
            artist = "B",
            durationMs = 10_000L,
            size = 28_224_000L,
            quality = null
        )
        assertEquals("hires", legacyDsfSized.resolvedQuality())
    }

    @Test
    fun resolvedQualitySupportsStoredScannedAndLegacyFallbackValues() {
        val scanned = LocalTrack(path = "/music/song.flac", title = "A", artist = "B", quality = "hires")
        assertEquals("hires", scanned.resolvedQuality())

        val unknownLossy = LocalTrack(path = "/music/song.mp3", title = "A", artist = "B", quality = "")
        assertNull(unknownLossy.resolvedQuality())

        val legacyLossless = LocalTrack(path = "/music/old.flac", title = "A", artist = "B", quality = null)
        assertEquals("lossless", legacyLossless.resolvedQuality())

        val legacyEstimatedMp3 = LocalTrack(
            path = "/music/old.mp3",
            title = "A",
            artist = "B",
            durationMs = 100_000L,
            size = 4_000_000L,
            quality = null
        )
        assertEquals("exhigh", legacyEstimatedMp3.resolvedQuality())
    }
}
