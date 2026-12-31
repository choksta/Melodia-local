package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.lin0721.linmusic.core.model.Artist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumBylineTest {

    private fun byline(artists: List<Artist>, year: Int): AnnotatedString? = albumByline(
        typeLabel = "专辑",
        artists = artists,
        year = year,
        linkColor = Color.White,
        isLinkable = { it > 0L },
        onArtistClick = {}
    )

    @Test
    fun `多位歌手与年份依次拼接且仅有效歌手可点击`() {
        val text = byline(listOf(Artist(id = 1, name = "A"), Artist(id = 0, name = "B")), 2013)!!
        assertEquals("专辑 · A / B · 2013", text.text)
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(1, links.size)
        assertEquals("A", text.text.substring(links[0].start, links[0].end))
    }

    @Test
    fun `缺少年份或歌手时只显示已有信息`() {
        assertEquals("专辑 · A", byline(listOf(Artist(id = 1, name = "A")), 0)?.text)
        assertEquals("专辑 · 2013", byline(listOf(Artist(id = 1, name = " ")), 2013)?.text)
    }

    @Test
    fun `歌手和年份都缺失时不显示`() {
        assertNull(byline(emptyList(), 0))
    }
}
