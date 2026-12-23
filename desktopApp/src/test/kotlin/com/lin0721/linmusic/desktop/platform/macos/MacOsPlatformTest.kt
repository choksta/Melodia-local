package com.lin0721.linmusic.desktop.platform.macos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacOsPlatformTest {

    @Test
    fun commandConstantsMatchNativeEnum() {
        assertEquals(1, MacOsMediaCommand.PLAY)
        assertEquals(2, MacOsMediaCommand.PAUSE)
        assertEquals(3, MacOsMediaCommand.TOGGLE)
        assertEquals(4, MacOsMediaCommand.NEXT)
        assertEquals(5, MacOsMediaCommand.PREVIOUS)
        assertEquals(6, MacOsMediaCommand.SEEK)
    }

    @Test
    fun timelineSyncSkipsNormalTicksAndForcesOnSeekOrPeriod() {
        // 正常 1 秒播放推进不触发同步
        val tick = evaluateMacOsTimelineSync(
            metadataChanged = false,
            playing = true,
            positionMs = 11_000L,
            nowMs = 1_000L,
            lastPositionMs = 10_000L,
            lastSentAtMs = 0L
        )
        assertFalse(tick.shouldSync)

        // 同 5 秒分档内发生快进/跳转（11s -> 13.5s）立即同步
        val sameBucketSeek = evaluateMacOsTimelineSync(
            metadataChanged = false,
            playing = true,
            positionMs = 13_500L,
            nowMs = 1_000L,
            lastPositionMs = 10_000L,
            lastSentAtMs = 0L
        )
        assertTrue(sameBucketSeek.shouldSync)
        assertEquals(13_500L, sameBucketSeek.nextPositionMs)

        // 暂停态下微小进度跳转立即同步
        val pausedSeek = evaluateMacOsTimelineSync(
            metadataChanged = false,
            playing = false,
            positionMs = 10_500L,
            nowMs = 1_000L,
            lastPositionMs = 10_000L,
            lastSentAtMs = 0L
        )
        assertTrue(pausedSeek.shouldSync)

        // 达到 5 秒定期校准周期时同步
        val periodic = evaluateMacOsTimelineSync(
            metadataChanged = false,
            playing = true,
            positionMs = 15_000L,
            nowMs = 5_000L,
            lastPositionMs = 10_000L,
            lastSentAtMs = 0L
        )
        assertTrue(periodic.shouldSync)
    }

    @Test
    fun macOsServicesDegradeSafelyWhenNativeBridgeUnavailable() {
        val media = MacOsMediaSession()
        assertTrue(media.requiresStandaloneMediaKeyToggle)
        assertFalse(media.start())
        assertFalse(media.available.value)

        val effects = MacOsWindowEffects()
        assertTrue(effects.titleBarStartInset() > 0f)
        effects.updateWindowButtonsLayout(8f, 80f)
        val unregister = effects.observeSystemTheme {}
        unregister()
    }
}
