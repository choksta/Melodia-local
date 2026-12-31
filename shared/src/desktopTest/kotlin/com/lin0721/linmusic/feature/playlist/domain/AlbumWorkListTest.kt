package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumWorkListTest {

    private val tracks = listOf(
        Track(id = 1L, name = "W1: M1"),
        Track(id = 2L, name = "W1: M2"),
        Track(id = 3L, name = "W2: M1")
    )

    private val works = listOf(
        AlbumWork(
            name = "Work 1",
            composer = "Composer A",
            performers = emptyList(),
            movements = listOf(
                AlbumMovement(1L, "M1"),
                AlbumMovement(2L, "M2")
            )
        ),
        AlbumWork(
            name = "Work 2",
            composer = "Composer B",
            performers = emptyList(),
            movements = listOf(AlbumMovement(3L, "M1"))
        )
    )

    @Test
    fun emptyWorksReturnsPlainTrackRows() {
        val items = buildAlbumWorkList(tracks, emptyList(), emptySet())
        assertEquals(3, items.size)
        items.forEachIndexed { index, item ->
            assertTrue(item is AlbumWorkListItem.MovementRow)
            val row = item as AlbumWorkListItem.MovementRow
            assertEquals(tracks[index].id, row.track.id)
            assertEquals(index, row.trackIndex)
            assertNull(row.movementName)
        }
        assertEquals(2, findAlbumWorkItemIndex(items, 3L))
        assertEquals(-1, findAlbumWorkItemIndex(items, 99L))
        assertNull(findAlbumWorkHeaderKey(emptyList(), 1L))
    }

    @Test
    fun expandedAndCollapsedIndicesAndHeaderLookup() {
        val expanded = buildAlbumWorkList(tracks, works, emptySet())
        assertEquals(5, expanded.size)
        assertTrue(expanded[0] is AlbumWorkListItem.Header)
        assertEquals(1, findAlbumWorkItemIndex(expanded, 1L))
        assertEquals(2, findAlbumWorkItemIndex(expanded, 2L))
        assertEquals(4, findAlbumWorkItemIndex(expanded, 3L))
        assertEquals("M1", (expanded[1] as AlbumWorkListItem.MovementRow).movementName)

        val firstHeaderKey = findAlbumWorkHeaderKey(works, 2L)!!
        assertEquals(expanded[0].key, firstHeaderKey)

        val collapsed = buildAlbumWorkList(tracks, works, setOf(firstHeaderKey))
        assertEquals(3, collapsed.size)
        assertEquals(-1, findAlbumWorkItemIndex(collapsed, 2L))
        val track3Row = collapsed[2] as AlbumWorkListItem.MovementRow
        assertEquals(2, track3Row.trackIndex)
        assertEquals(2, findAlbumWorkItemIndex(collapsed, 3L))
    }

    @Test
    fun groupWithoutHeadingRendersPlainRowAndCannotCollapse() {
        val artistA = listOf(Artist(id = 1L, name = "A"))
        val artistB = listOf(Artist(id = 2L, name = "B"))
        val albumTracks = listOf(
            Track(id = 1L, name = "S1", ar = artistA, dt = 60_000L, tns = listOf("f小调第1号钢琴奏鸣曲，作品 2 - 第1乐章 快板")),
            Track(id = 2L, name = "S2", ar = artistA, dt = 120_000L, tns = listOf("f小调第1号钢琴奏鸣曲，作品 2 - 第2乐章 柔板")),
            Track(id = 3L, name = "Plain", ar = artistB, dt = 90_000L, tns = listOf("普通译名")),
            Track(id = 4L, name = "N1", ar = artistA, dt = 30_000L, tns = listOf("夜曲, 作品9:第1号 降B小调")),
            Track(id = 5L, name = "N2", ar = artistB, dt = 40_000L, tns = listOf("降E大调第2号夜曲，作品 9"))
        )
        val albumWorks = listOf(
            AlbumWork("Sonata", "Beethoven", listOf(WorkCredit("钢琴家", "Barenboim")), listOf(AlbumMovement(1L, "M1"), AlbumMovement(2L, "M2"))),
            AlbumWork(null, null, emptyList(), listOf(AlbumMovement(3L, "Plain"))),
            AlbumWork("Nocturnes", "Chopin", emptyList(), listOf(AlbumMovement(4L, "No.1"), AlbumMovement(5L, "No.2")))
        )

        val unnamedKey = albumWorkHeaderKey(1, albumWorks[1])
        assertNull(findAlbumWorkHeaderKey(albumWorks, 3L))
        assertEquals(setOf(albumWorkHeaderKey(0, albumWorks[0]), albumWorkHeaderKey(2, albumWorks[2])), collapsibleWorkKeys(albumWorks))
        val items = buildAlbumWorkList(albumTracks, albumWorks, setOf(unnamedKey))

        val header0 = items[0] as AlbumWorkListItem.Header
        assertEquals(0, header0.workIndex)
        assertEquals("f小调第1号钢琴奏鸣曲，作品 2", header0.workTranslation)
        assertEquals(2, header0.movementCount)
        assertEquals(180_000L, header0.totalDurationMs)

        val row1 = items[1] as AlbumWorkListItem.MovementRow
        assertEquals(0, row1.workIndex)
        assertEquals("第1乐章 快板", row1.movementTranslation)
        assertEquals(false, row1.showArtist)

        val plainRow = items[3] as AlbumWorkListItem.MovementRow
        assertNull(plainRow.movementName)
        assertNull(plainRow.workIndex)
        assertTrue(plainRow.startsPlainSection)
        assertTrue(plainRow.showArtist)
        assertEquals("普通译名", plainRow.movementTranslation)

        val header2 = items[4] as AlbumWorkListItem.Header
        assertEquals(2, header2.workIndex)
        assertNull(header2.workTranslation)
        assertEquals(70_000L, header2.totalDurationMs)

        val nocturne1 = items[5] as AlbumWorkListItem.MovementRow
        assertTrue(nocturne1.showArtist)
        assertEquals("夜曲, 作品9:第1号 降B小调", nocturne1.movementTranslation)
        val nocturne2 = items[6] as AlbumWorkListItem.MovementRow
        assertEquals("降E大调第2号夜曲，作品 9", nocturne2.movementTranslation)
    }

    @Test
    fun composerOnlyGroupKeepsHeaderAndFullTrackTitles() {
        val artist = listOf(Artist(id = 1L, name = "Yo-Yo Ma"))
        val albumTracks = listOf(
            Track(id = 1L, name = "Cello Suite No. 1: I. Prélude", ar = artist, dt = 60_000L, tns = listOf("第1号大提琴组曲：前奏曲")),
            Track(id = 2L, name = "Cello Suite No. 1: II. Allemande", ar = artist, dt = 60_000L, tns = listOf("第1号大提琴组曲：阿勒曼德"))
        )
        val group = AlbumWork(
            null,
            "Bach",
            listOf(WorkCredit("大提琴家", "Yo-Yo Ma")),
            listOf(AlbumMovement(1L, "I. Prélude"), AlbumMovement(2L, "II. Allemande"))
        )
        val key = albumWorkHeaderKey(0, group)

        assertEquals("Bach", group.heading)
        assertEquals(setOf(key), collapsibleWorkKeys(listOf(group)))
        assertEquals(key, findAlbumWorkHeaderKey(listOf(group), 2L))

        val items = buildAlbumWorkList(albumTracks, listOf(group), emptySet())
        assertNull((items[0] as AlbumWorkListItem.Header).workTranslation)
        val row = items[1] as AlbumWorkListItem.MovementRow
        assertNull(row.movementName)
        assertEquals(0, row.workIndex)
        assertEquals("第1号大提琴组曲：前奏曲", row.movementTranslation)
        assertTrue(row.showArtist)

        assertEquals(1, buildAlbumWorkList(albumTracks, listOf(group), setOf(key)).size)
    }
}
