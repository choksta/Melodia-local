package com.lin0721.linmusic.core.localmusic

import com.lin0721.linmusic.core.localmusic.data.LocalSearch
import com.lin0721.linmusic.core.localmusic.data.LocalSearchAlbumItem
import com.lin0721.linmusic.core.localmusic.data.LocalSearchArtistItem
import com.lin0721.linmusic.core.localmusic.data.LocalSearchCatalog
import com.lin0721.linmusic.core.localmusic.data.LocalSearchSongItem
import com.lin0721.linmusic.core.localmusic.data.PreparedLocalSearchIndex
import com.lin0721.linmusic.core.localmusic.data.toSearchCatalog
import com.lin0721.linmusic.core.localmusic.domain.LocalTrack
import com.lin0721.linmusic.core.localmusic.domain.LocalTrackSource
import com.lin0721.linmusic.core.localmusic.domain.buildLocalLibraryIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSearchTest {

    private fun testTrack(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String? = null
    ) = LocalTrack(
        location = "/$id.flac",
        mediaStoreId = id.hashCode().toLong(),
        songId = null,
        title = title,
        artist = artist,
        album = album,
        durationMs = 180_000,
        sizeBytes = 1000,
        path = "/$id.flac",
        dateAddedMs = 1,
        dateModifiedMs = 1,
        source = LocalTrackSource.EXTERNAL
    )

    @Test
    fun matchesCaseFullWidthAndSymbolsInsensitivelyAndGroupsResults() {
        val tracks = listOf(
            testTrack(
                id = "1",
                title = "ＡＢＣ Song（Live）！",
                artist = "Jay Chou",
                album = "Fantasy"
            )
        )
        val index = buildLocalLibraryIndex(tracks)

        val byTitle = LocalSearch.search("abc", index)
        assertEquals(1, byTitle.songs.size)

        val bySymbol = LocalSearch.search("(live)!", index)
        assertEquals(1, bySymbol.songs.size)

        val byAlbum = LocalSearch.search("ＦＡＮＴＡＳＹ", index)
        assertEquals(1, byAlbum.songs.size)
        assertEquals(1, byAlbum.albums.size)

        val byArtist = LocalSearch.search("ｊａｙ", index)
        assertEquals(1, byArtist.artists.size)
    }

    @Test
    fun emptyAndWhitespaceQueriesReturnEmptyResults() {
        val index = buildLocalLibraryIndex(
            listOf(testTrack("1", "晴天", artist = "周杰伦", album = "叶惠美"))
        )
        val prepared = PreparedLocalSearchIndex(index.toSearchCatalog())

        listOf("", "   ", "\u3000\u3000", " \t\n ").forEach { query ->
            assertTrue(LocalSearch.search(query, index).isEmpty)
            assertTrue(prepared.search(query).isEmpty)
        }

        val emptyPrepared = PreparedLocalSearchIndex(LocalSearchCatalog.EMPTY)
        assertTrue(emptyPrepared.search("晴天").isEmpty)
    }

    @Test
    fun multiWordQueryMatchesAcrossFieldsAndRanksCombinedHits() {
        val catalog = LocalSearchCatalog(
            songs = listOf(
                LocalSearchSongItem("1", "晴天", "群星", "周杰伦精选"),
                LocalSearchSongItem("2", "晴天 (Live)", "周杰伦", "范特西"),
                LocalSearchSongItem("3", "晴天", "周杰伦", "叶惠美"),
                LocalSearchSongItem("4", "七里香", "周杰伦", "七里香")
            ),
            albums = listOf(
                LocalSearchAlbumItem("叶惠美|周杰伦", "叶惠美", "周杰伦", 1),
                LocalSearchAlbumItem("七里香|周杰伦", "七里香", "周杰伦", 1)
            ),
            artists = listOf(
                LocalSearchArtistItem("周杰伦", 3, 2)
            )
        )
        val prepared = PreparedLocalSearchIndex(catalog)

        val result = prepared.search("  周杰伦\u3000晴天  ")
        assertFalse(result.isEmpty)
        assertEquals(listOf("3", "2", "1"), result.songs.map { it.id })
        assertTrue(result.albums.isEmpty())
        assertTrue(result.artists.isEmpty())

        val albumCombo = prepared.search("周杰伦 叶惠美")
        assertEquals(listOf("3"), albumCombo.songs.map { it.id })
        assertEquals(listOf("叶惠美|周杰伦"), albumCombo.albums.map { it.key })
        assertTrue(albumCombo.artists.isEmpty())
    }

    @Test
    fun ranksSongsByRelevanceAndPreservesOriginalOrderOnTie() {
        val tracks = listOf(
            testTrack("albumHit", "Track A", artist = "Other", album = "Love Collection"),
            testTrack("artistContains", "Track B", artist = "My Love Band", album = null),
            testTrack("artistPrefix", "Track C", artist = "Love Band", album = null),
            testTrack("artistExact", "Track D", artist = "Love", album = null),
            testTrack("titleContains1", "My Love First", artist = "Other", album = null),
            testTrack("titleContains2", "Your Love Second", artist = "Other", album = null),
            testTrack("titlePrefix1", "Love Story", artist = "Other", album = null),
            testTrack("titlePrefix2", "Love Me", artist = "Other", album = null),
            testTrack("titleExact", "Love", artist = "Other", album = null)
        )
        val index = buildLocalLibraryIndex(tracks)

        val direct = LocalSearch.search("love", index)
        assertEquals(
            listOf(
                "/titleExact.flac",
                "/titlePrefix1.flac",
                "/titlePrefix2.flac",
                "/titleContains1.flac",
                "/titleContains2.flac",
                "/artistExact.flac",
                "/artistPrefix.flac",
                "/artistContains.flac",
                "/albumHit.flac"
            ),
            direct.songs.map { it.location }
        )

        val preparedResult = LocalSearch.prepare(index.toSearchCatalog()).search("LOVE")
        assertEquals(
            direct.songs.map { it.location },
            preparedResult.songs.map { it.id }
        )
    }

    @Test
    fun ranksAlbumsAndArtistsByRelevanceAndPreservesOrderOnTie() {
        val catalog = LocalSearchCatalog(
            songs = emptyList(),
            albums = listOf(
                LocalSearchAlbumItem("k1", "Other", "Star Singer", 2),
                LocalSearchAlbumItem("k2", "Super Star", "Alpha", 3),
                LocalSearchAlbumItem("k3", "My Star", "Beta", 1),
                LocalSearchAlbumItem("k4", "Starlight", "Gamma", 4),
                LocalSearchAlbumItem("k5", "Starfall", "Delta", 5),
                LocalSearchAlbumItem("k6", "Star", "Epsilon", 6)
            ),
            artists = listOf(
                LocalSearchArtistItem("Super Star", 1, 1),
                LocalSearchArtistItem("My Star", 1, 1),
                LocalSearchArtistItem("Starlight", 1, 1),
                LocalSearchArtistItem("Starfall", 1, 1),
                LocalSearchArtistItem("Star", 1, 1)
            )
        )
        val prepared = LocalSearch.prepare(catalog)

        val result = prepared.search("star")
        assertEquals(listOf("k6", "k4", "k5", "k2", "k3", "k1"), result.albums.map { it.key })
        assertEquals(
            listOf("Star", "Starlight", "Starfall", "Super Star", "My Star"),
            result.artists.map { it.name }
        )
    }

    @Test
    fun preparedIndexReusesNormalizedDataAcrossQueriesAndConvertsLibraryIndex() {
        val tracks = listOf(
            testTrack("1", "晴天", artist = "周杰伦", album = "叶惠美"),
            testTrack("2", "无专辑歌曲", artist = "测试歌手", album = "<unknown>"),
            testTrack("3", "Fantasy", artist = "Jay Chou", album = "Fantasy")
        )
        val index = buildLocalLibraryIndex(tracks)
        val catalog = index.toSearchCatalog()

        assertEquals(3, catalog.songs.size)
        assertEquals(null, catalog.songs[1].album)
        assertEquals(listOf("Fantasy", "叶惠美"), catalog.albums.map { it.name })

        val prepared = LocalSearch.prepare(catalog)
        assertEquals(listOf("/1.flac"), prepared.search("晴天").songs.map { it.id })
        assertEquals(listOf("/1.flac"), prepared.search("周杰伦 晴天").songs.map { it.id })
        assertEquals(listOf("/3.flac"), prepared.search("ＦＡＮＴＡＳＹ").songs.map { it.id })
        assertTrue(prepared.search("unknown").isEmpty)

        val preparedLibrary = LocalSearch.prepare(index)
        assertEquals(listOf("/1.flac"), preparedLibrary.search("叶惠美").songs.map { it.location })
        assertTrue(preparedLibrary.search("   ").isEmpty)
    }
}
