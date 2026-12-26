package com.lin0721.linmusic.core.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyWidgetFreshnessTest {

    private fun song(id: Long, coverPath: String? = "/files/daily/$id.png", hasCoverUrl: Boolean = true) =
        DailySongItem(id = id, title = "Song $id", artist = "Artist", coverPath = coverPath, hasCoverUrl = hasCoverUrl)

    private fun snapshot(
        uid: Long = 100L,
        day: String = "2026-12-25",
        songs: List<DailySongItem> = (1L..6L).map { song(it) },
        toneExtracted: Boolean = true
    ) = DailySnapshot(uid = uid, day = day, songs = songs, toneExtracted = toneExtracted)

    @Test
    fun `fresh when first four covers exist on disk`() {
        val cached = snapshot()
        val existing = setOf("/files/daily/1.png", "/files/daily/2.png", "/files/daily/3.png", "/files/daily/4.png")
        assertTrue(isDailySnapshotFresh(cached, uid = 100L, today = "2026-12-25") { it in existing })
    }

    @Test
    fun `fresh when song without cover url has null cover path`() {
        val cached = snapshot(
            songs = listOf(song(1), song(2), song(3, coverPath = null, hasCoverUrl = false), song(4))
        )
        val existing = setOf("/files/daily/1.png", "/files/daily/2.png", "/files/daily/4.png")
        assertTrue(isDailySnapshotFresh(cached, uid = 100L, today = "2026-12-25") { it in existing })
    }

    @Test
    fun `stale when third or fourth cover path is missing`() {
        val missingThird = snapshot(songs = listOf(song(1), song(2), song(3, null), song(4)))
        val missingFourth = snapshot(songs = listOf(song(1), song(2), song(3), song(4, "")))
        assertFalse(isDailySnapshotFresh(missingThird, uid = 100L, today = "2026-12-25") { true })
        assertFalse(isDailySnapshotFresh(missingFourth, uid = 100L, today = "2026-12-25") { true })
    }

    @Test
    fun `stale when any collage cover file was deleted`() {
        val cached = snapshot()
        val existing = setOf("/files/daily/1.png", "/files/daily/2.png", "/files/daily/4.png")
        assertFalse(isDailySnapshotFresh(cached, uid = 100L, today = "2026-12-25") { it in existing })
    }

    @Test
    fun `stale on account switch or next day or empty songs`() {
        val cached = snapshot()
        assertFalse(isDailySnapshotFresh(cached, uid = 200L, today = "2026-12-25") { true })
        assertFalse(isDailySnapshotFresh(cached, uid = 100L, today = "2026-12-26") { true })
        assertFalse(isDailySnapshotFresh(snapshot(songs = emptyList()), uid = 100L, today = "2026-12-25") { true })
        assertFalse(isDailySnapshotFresh(snapshot(toneExtracted = false), uid = 100L, today = "2026-12-25") { true })
        assertFalse(isDailySnapshotFresh(null, uid = 100L, today = "2026-12-25") { true })
    }

    @Test
    fun `normalizeWidgetCoverUrl handles netease query params and signed urls`() {
        assertEquals(
            "https://p1.music.126.net/a.jpg?param=160y160",
            normalizeWidgetCoverUrl("https://p1.music.126.net/a.jpg", 160)
        )
        assertEquals(
            "https://p1.music.126.net/a.jpg?foo=1&param=160y160",
            normalizeWidgetCoverUrl("https://p1.music.126.net/a.jpg?foo=1&param=500y500", 160)
        )
        assertEquals(
            "https://y.qq.com/a.jpg?sign=abc",
            normalizeWidgetCoverUrl("https://y.qq.com/a.jpg?sign=abc", 160)
        )
        assertEquals(
            "https://p1.music.126.net/a.jpg?param=800y800",
            normalizeWidgetCoverUrl("https://p1.music.126.net/a.jpg", 320)
        )
    }
}
