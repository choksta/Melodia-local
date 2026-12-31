package com.lin0721.linmusic.desktop.ui.playlist

import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.feature.playlist.domain.AlbumMovement
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.AlbumWorkListItem
import com.lin0721.linmusic.feature.playlist.domain.WorkCredit
import com.lin0721.linmusic.feature.playlist.domain.albumWorkHeaderKey
import com.lin0721.linmusic.feature.playlist.domain.buildAlbumWorkList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumWorkUiTest {

    private fun track(id: Long, name: String) = Track(
        id = id,
        name = name,
        ar = emptyList(),
        al = Album(id = 100L, name = "Album", picUrl = ""),
        dt = 180_000L
    )

    @Test
    fun lazyIndex_respectGroupingAndCollapse() {
        val tracks = listOf(
            track(1L, "Sonata 1: Allegro"),
            track(2L, "Sonata 1: Adagio"),
            track(3L, "Sonata 2: Presto")
        )
        val works = listOf(
            AlbumWork(
                name = "Sonata 1",
                composer = "Beethoven",
                performers = listOf(WorkCredit("钢琴家", "Barenboim")),
                movements = listOf(AlbumMovement(1L, "Allegro"), AlbumMovement(2L, "Adagio"))
            ),
            AlbumWork(
                name = "Sonata 2",
                composer = "Beethoven",
                performers = emptyList(),
                movements = listOf(AlbumMovement(3L, "Presto"))
            )
        )

        val expanded = buildAlbumWorkList(tracks, works, emptySet())
        assertEquals(5, expanded.size)
        assertEquals(2 + 4, albumWorkLazyIndex(expanded, songId = 3L, leadingItems = 2))

        val collapsed = buildAlbumWorkList(tracks, works, setOf(albumWorkHeaderKey(0, works[0])))
        assertEquals(3, collapsed.size)
        assertNull(albumWorkLazyIndex(collapsed, songId = 1L, leadingItems = 2))
        assertEquals(2 + 2, albumWorkLazyIndex(collapsed, songId = 3L, leadingItems = 2))
        val thirdRow = collapsed[2] as AlbumWorkListItem.MovementRow
        assertEquals(2, thirdRow.trackIndex)
        assertEquals("Presto", thirdRow.movementName)

        val flat = buildAlbumWorkList(tracks, emptyList(), emptySet())
        assertEquals(3, flat.size)
        assertTrue(flat.all { it is AlbumWorkListItem.MovementRow && it.movementName == null })
        assertEquals(2 + 1, albumWorkLazyIndex(flat, songId = 2L, leadingItems = 2))
    }
}
