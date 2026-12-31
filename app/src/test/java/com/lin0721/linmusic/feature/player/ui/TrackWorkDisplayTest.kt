package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackWorkDisplayTest {
    private val sampleWork = TrackWorkInfo(
        songId = 100L,
        movementName = "1. Allegro",
        workName = "Piano Sonata No.1",
        composer = "Ludwig van Beethoven",
        performers = emptyList()
    )

    private fun track(id: Long, tns: List<String> = emptyList()) = Track(
        id = id,
        name = "Full Title",
        ar = emptyList(),
        al = Album(id = 1L, name = "Album", picUrl = ""),
        tns = tns
    )

    @Test
    fun returnsFullTitleAndArtistWhenWorkMissingOrSongIdMismatched() {
        val missing = resolveTrackWorkDisplay(100L, "Full Title", "Artist", null, null)
        assertEquals("Full Title", missing.primaryTitle)
        assertNull(missing.workName)
        assertEquals("Artist", missing.miniSubtitle)
        assertNull(missing.translatedName)

        val mismatched = resolveTrackWorkDisplay(200L, "Full Title", "Artist", sampleWork, track(100L, listOf("译名")))
        assertEquals("Full Title", mismatched.primaryTitle)
        assertNull(mismatched.workName)
        assertEquals("Artist", mismatched.miniSubtitle)
        assertNull(mismatched.translatedName)
    }

    @Test
    fun usesMovementAndWorkWithComposerWhenMatched() {
        val detail = track(100L, listOf("第1号钢琴奏鸣曲 第1乐章 快板"))
        val resolved = resolveTrackWorkDisplay(100L, "Full Title", "Artist", sampleWork, detail)
        assertEquals("1. Allegro", resolved.primaryTitle)
        assertEquals("Piano Sonata No.1", resolved.workName)
        assertEquals("Piano Sonata No.1 · Ludwig van Beethoven", resolved.miniSubtitle)
        assertEquals("第1乐章 快板", resolved.translatedName)
    }

    @Test
    fun keepsFullTranslationForNonClassicalTrack() {
        val detail = track(300L, listOf("完整译名"))
        val resolved = resolveTrackWorkDisplay(300L, "Full Title", "Artist", null, detail)
        assertEquals("Full Title", resolved.primaryTitle)
        assertNull(resolved.workName)
        assertEquals("完整译名", resolved.translatedName)
    }

    @Test
    fun omitsComposerFromMiniSubtitleWhenComposerBlank() {
        val noComposer = sampleWork.copy(composer = "  ")
        val resolved = resolveTrackWorkDisplay(100L, "Full Title", "Artist", noComposer)
        assertEquals("Piano Sonata No.1", resolved.miniSubtitle)
    }
}
