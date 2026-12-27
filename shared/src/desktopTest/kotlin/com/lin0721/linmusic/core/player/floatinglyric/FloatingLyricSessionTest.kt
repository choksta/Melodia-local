package com.lin0721.linmusic.core.player.floatinglyric

import com.lin0721.linmusic.core.player.LyricsResolver
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import java.lang.reflect.Proxy
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingLyricSessionTest {
    private val controller = object : PlaybackController by FakePlaybackController() {
        override val isPlaying = MutableStateFlow(false)
        override val currentPosition = MutableStateFlow(1_500L)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(NowPlaying("-1", "a", "", null))
    }
    private val clock = TestTimeSource()

    private fun TestScope.startSession(): FloatingLyricSession {
        val repository = Proxy.newProxyInstance(
            PlaybackRepository::class.java.classLoader, arrayOf(PlaybackRepository::class.java)
        ) { _, method, _ -> error("Unexpected repository call: ${method.name}") } as PlaybackRepository
        val resolver = LyricsResolver(
            repository,
            readLocalLyrics = { "[00:00.00]first\n[00:02.00]second" },
            localUriOf = { "local" },
            processingDispatcher = StandardTestDispatcher(testScheduler)
        )
        val session = FloatingLyricSession(controller, resolver, timeSource = clock)
        session.start(backgroundScope)
        runCurrent()
        assertEquals(0, session.primaryIndex.value)
        return session
    }

    @Test fun pausedSeekAcrossBoundaryIgnoresPlaybackJitterTolerance() = runTest {
        val session = startSession()
        controller.currentPosition.value = 2_010L
        runCurrent()
        assertEquals(1, session.primaryIndex.value)
        controller.currentPosition.value = 1_990L
        runCurrent()
        assertEquals(0, session.primaryIndex.value)
    }

    @Test fun pausedSeekAndResumeKeepTheFirstFrameBeforeAndAfterCollection() = runTest {
        val session = startSession()
        controller.isPlaying.value = true
        runCurrent()
        clock += 600.milliseconds
        advanceTimeBy(101)
        assertEquals(1, session.primaryIndex.value)

        controller.isPlaying.value = false
        runCurrent()
        controller.currentPosition.value = 1_850L
        runCurrent()
        assertEquals(0, session.primaryIndex.value)
        clock += 60.seconds
        advanceTimeBy(60_000)
        assertEquals(1_850L, session.positionNow())

        controller.isPlaying.value = true
        assertEquals(1_850L, session.positionNow())
        clock += 16.milliseconds
        runCurrent()
        assertEquals(1_866L, session.positionNow())
        clock += 84.milliseconds
        advanceTimeBy(101)
        assertEquals(0, session.primaryIndex.value)
        clock += 100.milliseconds
        advanceTimeBy(100)
        assertEquals(1, session.primaryIndex.value)
    }

    @Test fun resumeAndTrackChangeDoNotReuseElapsedTimeAtSamePosition() = runTest {
        val session = startSession()
        controller.isPlaying.value = true
        runCurrent()
        controller.isPlaying.value = false
        runCurrent()
        clock += 60.seconds
        advanceTimeBy(60_000)
        controller.isPlaying.value = true
        assertEquals(1_500L, session.positionNow())
        runCurrent()
        clock += 100.milliseconds
        advanceTimeBy(101)
        assertEquals(1_600L, session.positionNow())
        assertEquals(0, session.primaryIndex.value)

        clock += 500.milliseconds
        advanceTimeBy(100)
        assertEquals(1, session.primaryIndex.value)
        controller.nowPlaying.value = NowPlaying("-2", "b", "", null)
        assertEquals(1_500L, session.positionNow())
        runCurrent()
        assertEquals(1_500L, session.positionNow())
        assertEquals(0, session.primaryIndex.value)
    }
}
