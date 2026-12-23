package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OfficialPlaybackRouteTest {

    @Test
    fun `qq plain official result plays directly without fallback`() = runTest {
        var fallbackCalled = false
        val info = SongPlaybackInfo(
            url = "https://stream.qq.test/plain.flac",
            isFreeTrial = false,
            level = "lossless",
            encrypted = false
        )
        val decision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.LOSSLESS,
            officialResult = Result.success(info),
            resolveCommunityFallback = {
                fallbackCalled = true
                "https://community.test/fallback.mp3"
            }
        )
        assertFalse(fallbackCalled)
        assertTrue(decision is OfficialRouteDecision.PlayOfficial)
        val play = decision as OfficialRouteDecision.PlayOfficial
        assertEquals(info, play.info)
        assertEquals(UnifiedAudioQuality.LOSSLESS, play.resolvedQuality)
        assertFalse(play.isTrialFallback)
    }

    @Test
    fun `qq encrypted official result keeps encrypted metadata`() = runTest {
        val info = SongPlaybackInfo(
            url = "https://stream.qq.test/track.mflac",
            isFreeTrial = false,
            level = "jymaster",
            encrypted = true,
            ekey = "secret-ekey",
            encryptedFileSize = 1024L,
            audioLength = 1000L
        )
        val decision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.MASTER,
            officialResult = Result.success(info),
            resolveCommunityFallback = { null }
        )
        assertTrue(decision is OfficialRouteDecision.PlayOfficial)
        val play = decision as OfficialRouteDecision.PlayOfficial
        assertTrue(play.info.encrypted)
        assertEquals("secret-ekey", play.info.ekey)
        assertEquals(1000L, play.info.audioLength)
        assertEquals(UnifiedAudioQuality.MASTER, play.resolvedQuality)
        assertFalse(play.isTrialFallback)
    }

    @Test
    fun `qq trial result prefers community fallback and otherwise plays trial`() = runTest {
        val trialInfo = SongPlaybackInfo(
            url = "https://stream.qq.test/trial.m4a",
            isFreeTrial = true,
            level = "exhigh"
        )
        val communityDecision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.LOSSLESS,
            officialResult = Result.success(trialInfo),
            resolveCommunityFallback = { "https://community.test/full.flac" }
        )
        assertTrue(communityDecision is OfficialRouteDecision.PlayCommunity)
        assertEquals("https://community.test/full.flac", (communityDecision as OfficialRouteDecision.PlayCommunity).url)

        val trialFallbackDecision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.LOSSLESS,
            officialResult = Result.success(trialInfo),
            resolveCommunityFallback = { null }
        )
        assertTrue(trialFallbackDecision is OfficialRouteDecision.PlayOfficial)
        val play = trialFallbackDecision as OfficialRouteDecision.PlayOfficial
        assertTrue(play.isTrialFallback)
        assertEquals(UnifiedAudioQuality.EXHIGH, play.resolvedQuality)
    }

    @Test
    fun `qq failure falls back to community or returns failed`() = runTest {
        val error = IOException("no url")
        val fallbackDecision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.EXHIGH,
            officialResult = Result.failure(error),
            resolveCommunityFallback = { "https://community.test/alt.mp3" }
        )
        assertTrue(fallbackDecision is OfficialRouteDecision.PlayCommunity)

        val failedDecision = decideOfficialRouteOutcome(
            platform = MusicPlatform.QQ,
            preferredQuality = UnifiedAudioQuality.EXHIGH,
            officialResult = Result.failure(error),
            resolveCommunityFallback = { null }
        )
        assertTrue(failedDecision is OfficialRouteDecision.Failed)
        assertEquals(error, (failedDecision as OfficialRouteDecision.Failed).throwable)
    }
}
