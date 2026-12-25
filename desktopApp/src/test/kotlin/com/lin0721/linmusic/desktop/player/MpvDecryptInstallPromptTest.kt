package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvDecryptInstallPromptTest {

    @Test
    fun shouldPromptOnlyForQqWithoutComponentWhenNotCastingOrSuppressed() {
        assertTrue(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.QQ,
                isDecryptorAvailable = false,
                isDlnaCasting = false,
                isPromptSuppressed = false
            )
        )
        assertFalse(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.NETEASE,
                isDecryptorAvailable = false,
                isDlnaCasting = false,
                isPromptSuppressed = false
            )
        )
        assertFalse(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.KUGOU,
                isDecryptorAvailable = false,
                isDlnaCasting = false,
                isPromptSuppressed = false
            )
        )
        assertFalse(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.QQ,
                isDecryptorAvailable = true,
                isDlnaCasting = false,
                isPromptSuppressed = false
            )
        )
        assertFalse(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.QQ,
                isDecryptorAvailable = false,
                isDlnaCasting = true,
                isPromptSuppressed = false
            )
        )
        assertFalse(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.QQ,
                isDecryptorAvailable = false,
                isDlnaCasting = false,
                isPromptSuppressed = true
            )
        )
    }

    @Test
    fun showPromptPausesAndReleasesAllActiveTokens() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        val releasedTokens = mutableListOf<String>()
        var currentToken: String? = "token-current"
        var spareToken: String? = "token-spare"
        var paused = false

        coordinator.show(
            DesktopDecryptInstallPrompt(
                index = 1,
                startPositionMs = 12_000L,
                mediaId = "1002"
            )
        ) {
            paused = true
            spareToken?.let(releasedTokens::add)
            spareToken = null
            currentToken?.let(releasedTokens::add)
            currentToken = null
        }

        assertTrue(paused)
        assertNull(currentToken)
        assertNull(spareToken)
        assertEquals(listOf("token-spare", "token-current"), releasedTokens)
        assertNotNull(coordinator.prompt.value)
        assertEquals(1, coordinator.prompt.value?.index)
        assertEquals(12_000L, coordinator.prompt.value?.startPositionMs)
    }

    @Test
    fun replayClearsPromptAndReplaysAtSavedPosition() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        coordinator.show(
            DesktopDecryptInstallPrompt(index = 2, startPositionMs = 34_000L, mediaId = "1003")
        ) {}

        var replayed: Pair<Int, Long>? = null
        coordinator.replay(currentIndex = 0, queueSize = 5) { idx, startMs ->
            replayed = idx to startMs
        }

        assertNull(coordinator.prompt.value)
        assertEquals(2 to 34_000L, replayed)
    }

    @Test
    fun replayFallsBackToCurrentIndexWhenSavedIndexOutOfBounds() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        coordinator.show(
            DesktopDecryptInstallPrompt(index = 5, startPositionMs = 5_000L, mediaId = "1006")
        ) {}

        var replayed: Pair<Int, Long>? = null
        coordinator.replay(currentIndex = 1, queueSize = 2) { idx, startMs ->
            replayed = idx to startMs
        }

        assertNull(coordinator.prompt.value)
        assertEquals(1 to 5_000L, replayed)
    }

    @Test
    fun dismissClearsPromptAndContinuesNormalPlayback() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        coordinator.show(
            DesktopDecryptInstallPrompt(index = 1, startPositionMs = 8_000L, mediaId = "2001")
        ) {}

        var continued: Pair<Int, Long>? = null
        coordinator.dismiss(currentIndex = 1, queueSize = 3) { idx, startMs ->
            continued = idx to startMs
        }

        assertNull(coordinator.prompt.value)
        assertEquals(1 to 8_000L, continued)
    }

    @Test
    fun dismissFallsBackToCurrentIndexWhenSavedIndexOutOfBounds() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        coordinator.show(
            DesktopDecryptInstallPrompt(index = 9, startPositionMs = 2_000L, mediaId = "2009")
        ) {}

        var continued: Pair<Int, Long>? = null
        coordinator.dismiss(currentIndex = 0, queueSize = 2) { idx, startMs ->
            continued = idx to startMs
        }

        assertNull(coordinator.prompt.value)
        assertEquals(0 to 2_000L, continued)
    }

    @Test
    fun clearPreventsSubsequentReplayOrDismiss() {
        val coordinator = DesktopDecryptInstallPromptCoordinator()
        coordinator.show(
            DesktopDecryptInstallPrompt(index = 0, startPositionMs = 0L, mediaId = "4001")
        ) {}
        coordinator.clear()

        var replayed = false
        var continued = false
        coordinator.replay(currentIndex = 0, queueSize = 1) { _, _ -> replayed = true }
        coordinator.dismiss(currentIndex = 0, queueSize = 1) { _, _ -> continued = true }

        assertFalse(replayed)
        assertFalse(continued)
    }
}
