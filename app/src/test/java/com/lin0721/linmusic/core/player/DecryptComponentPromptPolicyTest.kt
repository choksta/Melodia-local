package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecryptComponentPromptPolicyTest {

    @Test
    fun promptsOnlyForQqWhenUnavailableNotCastingAndNotSuppressed() {
        assertTrue(
            shouldPromptDecryptComponentDownload(
                platform = MusicPlatform.QQ,
                isDecryptorAvailable = false,
                isDlnaCasting = false,
                isPromptSuppressed = false
            )
        )
    }

    @Test
    fun skipsWhenAnyConditionIsNotMet() {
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
}
