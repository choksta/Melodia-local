package com.lin0721.linmusic.core.localmusic.data

import com.lin0721.linmusic.core.localmusic.domain.LocalAlbum
import com.lin0721.linmusic.core.localmusic.domain.LocalArtist
import com.lin0721.linmusic.core.localmusic.domain.LocalLibraryIndex
import com.lin0721.linmusic.core.localmusic.domain.LocalTrack
import com.lin0721.linmusic.core.localmusic.domain.albumTitle

private const val SCORE_SONG_TITLE_EXACT = 7_000_000
private const val SCORE_SONG_TITLE_PREFIX = 6_000_000
private const val SCORE_SONG_TITLE_CONTAINS = 5_000_000
private const val SCORE_SONG_ARTIST_EXACT = 4_000_000
private const val SCORE_SONG_ARTIST_PREFIX = 3_000_000
private const val SCORE_SONG_ARTIST_CONTAINS = 2_000_000
private const val SCORE_SONG_ALBUM_CONTAINS = 1_000_000

private const val SCORE_ALBUM_NAME_EXACT = 4_000_000
private const val SCORE_ALBUM_NAME_PREFIX = 3_000_000
private const val SCORE_ALBUM_NAME_CONTAINS = 2_000_000
private const val SCORE_ALBUM_ARTIST_CONTAINS = 1_000_000

private const val SCORE_ARTIST_NAME_EXACT = 3_000_000
private const val SCORE_ARTIST_NAME_PREFIX = 2_000_000
private const val SCORE_ARTIST_NAME_CONTAINS = 1_000_000

private const val MAX_MULTI_TOKEN_SCORE = 999_999

private val SCORE_DESCENDING = Comparator<ScoredIndex> { a, b -> b.score.compareTo(a.score) }

data class LocalSearchResult(
    val songs: List<LocalTrack>,
    val albums: List<LocalAlbum>,
    val artists: List<LocalArtist>
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

data class LocalSearchSongItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?
)

data class LocalSearchAlbumItem(
    val key: String,
    val name: String,
    val artist: String,
    val trackCount: Int
)

data class LocalSearchArtistItem(
    val name: String,
    val trackCount: Int,
    val albumCount: Int
)

data class LocalSearchCatalog(
    val songs: List<LocalSearchSongItem>,
    val albums: List<LocalSearchAlbumItem>,
    val artists: List<LocalSearchArtistItem>
) {
    companion object {
        val EMPTY = LocalSearchCatalog(emptyList(), emptyList(), emptyList())
    }
}

data class LocalCatalogSearchResult(
    val songs: List<LocalSearchSongItem>,
    val albums: List<LocalSearchAlbumItem>,
    val artists: List<LocalSearchArtistItem>
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()

    companion object {
        val EMPTY = LocalCatalogSearchResult(emptyList(), emptyList(), emptyList())
    }
}

fun LocalLibraryIndex.toSearchCatalog(): LocalSearchCatalog = LocalSearchCatalog(
    songs = tracks.map { track ->
        LocalSearchSongItem(
            id = track.location,
            title = track.title,
            artist = track.artist,
            album = track.albumTitle
        )
    },
    albums = knownAlbums.map { album ->
        LocalSearchAlbumItem(
            key = album.key,
            name = album.name,
            artist = album.artist,
            trackCount = album.tracks.size
        )
    },
    artists = artists.map { artist ->
        LocalSearchArtistItem(
            name = artist.name,
            trackCount = artist.tracks.size,
            albumCount = artist.albumCount
        )
    }
)

private class PreparedSongEntry(
    val titleNorm: String,
    val artistNorm: String,
    val albumNorm: String?
)

private class PreparedAlbumEntry(
    val nameNorm: String,
    val artistNorm: String
)

private class PreparedArtistEntry(
    val nameNorm: String
)

private class ScoredIndex(
    val index: Int,
    val score: Int
)

/**
 * 面向 [LocalSearchCatalog] 的预归一化本地搜索索引，避免每次查询重复归一化条目文本。
 */
class PreparedLocalSearchIndex(val catalog: LocalSearchCatalog) {

    private val songEntries: List<PreparedSongEntry> = catalog.songs.map { song ->
        PreparedSongEntry(
            titleNorm = LocalSearch.normalize(song.title),
            artistNorm = LocalSearch.normalize(song.artist),
            albumNorm = song.album?.let { LocalSearch.normalize(it).takeIf(String::isNotEmpty) }
        )
    }

    private val albumEntries: List<PreparedAlbumEntry> = catalog.albums.map { album ->
        PreparedAlbumEntry(
            nameNorm = LocalSearch.normalize(album.name),
            artistNorm = LocalSearch.normalize(album.artist)
        )
    }

    private val artistEntries: List<PreparedArtistEntry> = catalog.artists.map { artist ->
        PreparedArtistEntry(
            nameNorm = LocalSearch.normalize(artist.name)
        )
    }

    fun search(query: String): LocalCatalogSearchResult {
        val normalizedQuery = LocalSearch.normalize(query)
        if (normalizedQuery.isEmpty()) return LocalCatalogSearchResult.EMPTY
        val tokens = tokenize(normalizedQuery)
        return LocalCatalogSearchResult(
            songs = searchBucket(songEntries, catalog.songs) { scoreSong(it, normalizedQuery, tokens) },
            albums = searchBucket(albumEntries, catalog.albums) { scoreAlbum(it, normalizedQuery, tokens) },
            artists = searchBucket(artistEntries, catalog.artists) { scoreArtist(it, normalizedQuery, tokens) }
        )
    }

    internal fun searchLibrary(query: String, index: LocalLibraryIndex): LocalSearchResult {
        val normalizedQuery = LocalSearch.normalize(query)
        if (normalizedQuery.isEmpty()) return LocalSearchResult(emptyList(), emptyList(), emptyList())
        val tokens = tokenize(normalizedQuery)
        return LocalSearchResult(
            songs = searchBucket(songEntries, index.tracks) { scoreSong(it, normalizedQuery, tokens) },
            albums = searchBucket(albumEntries, index.knownAlbums) { scoreAlbum(it, normalizedQuery, tokens) },
            artists = searchBucket(artistEntries, index.artists) { scoreArtist(it, normalizedQuery, tokens) }
        )
    }

    private inline fun <E, R> searchBucket(
        entries: List<E>,
        source: List<R>,
        scorer: (E) -> Int
    ): List<R> {
        if (entries.isEmpty()) return emptyList()
        var matches: ArrayList<ScoredIndex>? = null
        for (i in entries.indices) {
            val score = scorer(entries[i])
            if (score > 0) {
                val list = matches ?: ArrayList<ScoredIndex>().also { matches = it }
                list.add(ScoredIndex(i, score))
            }
        }
        val matched = matches ?: return emptyList()
        if (matched.size == 1) return listOf(source[matched[0].index])
        matched.sortWith(SCORE_DESCENDING)
        return matched.map { source[it.index] }
    }
}

/**
 * 面向 [LocalLibraryIndex] 的预归一化搜索索引，供调用方跨多次输入复用。
 */
class PreparedLocalLibrarySearchIndex internal constructor(
    private val index: LocalLibraryIndex,
    private val prepared: PreparedLocalSearchIndex
) {
    fun search(query: String): LocalSearchResult = prepared.searchLibrary(query, index)
}

object LocalSearch {

    fun prepare(catalog: LocalSearchCatalog): PreparedLocalSearchIndex =
        PreparedLocalSearchIndex(catalog)

    fun prepare(index: LocalLibraryIndex): PreparedLocalLibrarySearchIndex =
        PreparedLocalLibrarySearchIndex(index, PreparedLocalSearchIndex(index.toSearchCatalog()))

    fun search(query: String, index: LocalLibraryIndex): LocalSearchResult {
        if (normalize(query).isEmpty()) return LocalSearchResult(emptyList(), emptyList(), emptyList())
        return prepare(index).search(query)
    }

    fun normalize(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        var leading = true
        var pendingSpace = false
        for (ch in raw) {
            val half = when {
                ch == '\u3000' -> ' '
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                else -> ch
            }
            if (half.isWhitespace()) {
                if (!leading) pendingSpace = true
            } else {
                if (pendingSpace) {
                    sb.append(' ')
                    pendingSpace = false
                }
                leading = false
                sb.append(half.lowercaseChar())
            }
        }
        return sb.toString()
    }
}

private fun tokenize(normalizedQuery: String): List<String> {
    if (normalizedQuery.isEmpty()) return emptyList()
    val firstSpace = normalizedQuery.indexOf(' ')
    if (firstSpace < 0) return listOf(normalizedQuery)
    val tokens = ArrayList<String>(4)
    var start = 0
    for (i in normalizedQuery.indices) {
        if (normalizedQuery[i] == ' ') {
            if (i > start) tokens.add(normalizedQuery.substring(start, i))
            start = i + 1
        }
    }
    if (start < normalizedQuery.length) {
        tokens.add(normalizedQuery.substring(start))
    }
    return tokens
}

private fun scoreSong(
    entry: PreparedSongEntry,
    normalizedQuery: String,
    tokens: List<String>
): Int {
    val fullMatchScore = when {
        entry.titleNorm == normalizedQuery -> SCORE_SONG_TITLE_EXACT
        entry.titleNorm.startsWith(normalizedQuery) -> SCORE_SONG_TITLE_PREFIX
        entry.titleNorm.contains(normalizedQuery) -> SCORE_SONG_TITLE_CONTAINS
        entry.artistNorm == normalizedQuery -> SCORE_SONG_ARTIST_EXACT
        entry.artistNorm.startsWith(normalizedQuery) -> SCORE_SONG_ARTIST_PREFIX
        entry.artistNorm.contains(normalizedQuery) -> SCORE_SONG_ARTIST_CONTAINS
        entry.albumNorm?.contains(normalizedQuery) == true -> SCORE_SONG_ALBUM_CONTAINS
        else -> 0
    }
    if (fullMatchScore > 0 || tokens.size <= 1) return fullMatchScore

    var tokenScoreSum = 0
    for (token in tokens) {
        val tokenScore = when {
            entry.titleNorm == token -> 7
            entry.titleNorm.startsWith(token) -> 6
            entry.titleNorm.contains(token) -> 5
            entry.artistNorm == token -> 4
            entry.artistNorm.startsWith(token) -> 3
            entry.artistNorm.contains(token) -> 2
            entry.albumNorm?.contains(token) == true -> 1
            else -> return 0
        }
        tokenScoreSum += tokenScore
    }
    return tokenScoreSum.coerceAtMost(MAX_MULTI_TOKEN_SCORE)
}

private fun scoreAlbum(
    entry: PreparedAlbumEntry,
    normalizedQuery: String,
    tokens: List<String>
): Int {
    val fullMatchScore = when {
        entry.nameNorm == normalizedQuery -> SCORE_ALBUM_NAME_EXACT
        entry.nameNorm.startsWith(normalizedQuery) -> SCORE_ALBUM_NAME_PREFIX
        entry.nameNorm.contains(normalizedQuery) -> SCORE_ALBUM_NAME_CONTAINS
        entry.artistNorm.contains(normalizedQuery) -> SCORE_ALBUM_ARTIST_CONTAINS
        else -> 0
    }
    if (fullMatchScore > 0 || tokens.size <= 1) return fullMatchScore

    var tokenScoreSum = 0
    for (token in tokens) {
        val tokenScore = when {
            entry.nameNorm == token -> 4
            entry.nameNorm.startsWith(token) -> 3
            entry.nameNorm.contains(token) -> 2
            entry.artistNorm.contains(token) -> 1
            else -> return 0
        }
        tokenScoreSum += tokenScore
    }
    return tokenScoreSum.coerceAtMost(MAX_MULTI_TOKEN_SCORE)
}

private fun scoreArtist(
    entry: PreparedArtistEntry,
    normalizedQuery: String,
    tokens: List<String>
): Int {
    val fullMatchScore = when {
        entry.nameNorm == normalizedQuery -> SCORE_ARTIST_NAME_EXACT
        entry.nameNorm.startsWith(normalizedQuery) -> SCORE_ARTIST_NAME_PREFIX
        entry.nameNorm.contains(normalizedQuery) -> SCORE_ARTIST_NAME_CONTAINS
        else -> 0
    }
    if (fullMatchScore > 0 || tokens.size <= 1) return fullMatchScore

    var tokenScoreSum = 0
    for (token in tokens) {
        val tokenScore = when {
            entry.nameNorm == token -> 3
            entry.nameNorm.startsWith(token) -> 2
            entry.nameNorm.contains(token) -> 1
            else -> return 0
        }
        tokenScoreSum += tokenScore
    }
    return tokenScoreSum.coerceAtMost(MAX_MULTI_TOKEN_SCORE)
}
