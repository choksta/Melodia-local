package com.lin0721.linmusic.core.player.floatinglyric

import com.lin0721.linmusic.core.player.domain.LyricLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingLyricTickerTest {
    @Test fun ticksOnlyWhilePlayingWithLyricsAndStopsWhenSessionEnds() = runTest {
        val playing = MutableStateFlow(false)
        val lines = MutableStateFlow<List<LyricLine>>(emptyList())
        var ticks = 0
        val job = backgroundScope.launch { runLyricTicker(playing, lines) { ticks++ } }

        playing.value = true
        advanceTimeBy(60_000)
        assertEquals(0, ticks)
        lines.value = listOf(LyricLine(0, text = "first"))
        advanceTimeBy(250)
        assertEquals(2, ticks)
        playing.value = false
        advanceTimeBy(60_000)
        assertEquals(2, ticks)

        playing.value = true
        advanceTimeBy(50)
        lines.value = listOf(LyricLine(0, text = "replacement"))
        advanceTimeBy(51)
        assertEquals(3, ticks)
        lines.value = emptyList()
        advanceTimeBy(60_000)
        assertEquals(3, ticks)

        lines.value = listOf(LyricLine(0, text = "next"))
        runCurrent()
        job.cancel()
        advanceTimeBy(1000)
        assertEquals(3, ticks)
    }
}
