package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.feature.playlist.domain.AlbumMovement
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.WorkCredit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumWorkDisplayTest {
    private val sampleWorks = listOf(
        AlbumWork(
            name = "Sonata No.1",
            composer = "Beethoven",
            performers = listOf(WorkCredit("钢琴家", "Barenboim")),
            movements = listOf(AlbumMovement(1L, "1. Allegro"))
        ),
        AlbumWork(
            name = null,
            composer = null,
            performers = emptyList(),
            movements = listOf(AlbumMovement(2L, "Bagatelle"))
        ),
        AlbumWork(
            name = "Sonata No.2",
            composer = "Beethoven",
            performers = emptyList(),
            movements = listOf(AlbumMovement(3L, "1. Allegro vivace"))
        )
    )

    @Test
    fun effectiveAlbumWorksReturnsWorksOnlyForDefaultUnsortedEmptySearch() {
        assertEquals(sampleWorks, effectiveAlbumWorks(sampleWorks, "", PlaylistSortOption.DEFAULT))
        assertEquals(sampleWorks, effectiveAlbumWorks(sampleWorks, "   ", PlaylistSortOption.DEFAULT))
        assertTrue(effectiveAlbumWorks(sampleWorks, "Allegro", PlaylistSortOption.DEFAULT).isEmpty())
        assertTrue(effectiveAlbumWorks(sampleWorks, "", PlaylistSortOption.TITLE).isEmpty())
    }
}
