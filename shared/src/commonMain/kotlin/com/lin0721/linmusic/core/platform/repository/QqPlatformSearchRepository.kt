package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.contentfilter.ContentFilter
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.qq.QqSearchService
import com.lin0721.linmusic.core.qq.QqSearchType
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

class QqPlatformSearchRepository(
    private val searchService: QqSearchService,
    private val contentFilter: ContentFilter? = null,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformSearchRepository {

    override fun search(
        platform: MusicPlatform,
        keyword: String,
        type: UnifiedSearchType,
        offset: Int,
        limit: Int
    ): Flow<Result<UnifiedSearchPageResult>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val qqType = when (type) {
            UnifiedSearchType.SONG, UnifiedSearchType.COMPLEX -> QqSearchType.SONG
            UnifiedSearchType.ALBUM -> QqSearchType.ALBUM
            UnifiedSearchType.ARTIST -> QqSearchType.SINGER
            UnifiedSearchType.PLAYLIST -> QqSearchType.SONGLIST
            UnifiedSearchType.LYRIC -> QqSearchType.LYRIC
            UnifiedSearchType.RADIO,
            UnifiedSearchType.PROGRAM -> {
                emit(Result.failure(UnsupportedOperationException("QQ 音乐不支持播客/电台搜索")))
                return@flow
            }
        }
        val pageSize = limit.coerceIn(1, 50)
        val page = (offset.coerceAtLeast(0) / pageSize) + 1
        val res = searchService.search(keyword = keyword, type = qqType, page = page, pageSize = pageSize)
        emit(
            res.map { pageResult ->
                val rawItems = when (qqType) {
                    QqSearchType.SONG -> pageResult.songs.map {
                        UnifiedSearchResultItem.SongItem(it)
                    }
                    QqSearchType.ALBUM -> pageResult.albums.map {
                        UnifiedSearchResultItem.AlbumItem(it, MusicPlatform.QQ)
                    }
                    QqSearchType.SINGER -> pageResult.artists.map {
                        UnifiedSearchResultItem.ArtistItem(
                            artist = it.artist,
                            platform = MusicPlatform.QQ,
                            albumCount = it.albumCount,
                            songCount = it.songCount
                        )
                    }
                    QqSearchType.SONGLIST -> pageResult.playlists.map {
                        UnifiedSearchResultItem.PlaylistItem(it)
                    }
                    QqSearchType.LYRIC -> pageResult.lyrics.map {
                        UnifiedSearchResultItem.LyricItem(
                            track = it.track,
                            matchedLyric = it.lyricSnippet,
                            highlightText = keyword
                        )
                    }
                }
                val filteredItems = filterSearchItems(rawItems)
                val rawFetchedCount = pageResult.rawFetchedCount.coerceAtLeast(rawItems.size)
                UnifiedSearchPageResult(
                    platform = MusicPlatform.QQ,
                    items = filteredItems,
                    totalCount = pageResult.totalCount,
                    hasMore = if (filteredItems.isEmpty()) false else pageResult.hasMore,
                    rawFetchedCount = rawFetchedCount
                )
            }
        )
    }

    override fun getHotSearchBoards(platform: MusicPlatform): Flow<Result<UnifiedHotSearchBoards>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val res = searchService.getHotSearchBoards().map { data ->
            val items = data.items.map { item ->
                UnifiedHotSearch(
                    platform = MusicPlatform.QQ,
                    keyword = item.keyword,
                    score = item.score,
                    description = item.description,
                    iconUrl = null,
                    coverUrl = item.coverUrl
                )
            }
            val boards = if (items.isEmpty()) emptyList() else listOf(UnifiedHotSearchBoard(name = "", items = items))
            UnifiedHotSearchBoards(boards = boards, updatedAt = data.updatedAt)
        }
        emit(res)
    }

    override fun getHotSearches(platform: MusicPlatform): Flow<Result<List<UnifiedHotSearch>>> =
        getHotSearchBoards(platform).map { result ->
            result.map { it.boards.firstOrNull()?.items.orEmpty() }
        }

    override fun getSuggestions(
        platform: MusicPlatform,
        keyword: String
    ): Flow<Result<List<UnifiedSearchSuggestion>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val res = searchService.getSuggestions(keyword).map { list ->
            list.map { item ->
                UnifiedSearchSuggestion.Keyword(
                    platform = MusicPlatform.QQ,
                    text = item.text
                )
            }
        }
        emit(res)
    }

    override fun getDefaultSearchKeyword(platform: MusicPlatform): Flow<Result<String>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val hot = searchService.getHotSearches()
        emit(hot.map { list -> list.firstOrNull()?.keyword.orEmpty() })
    }

    private suspend fun filterSearchItems(items: List<UnifiedSearchResultItem>): List<UnifiedSearchResultItem> {
        val filter = contentFilter ?: return items
        return filter.filterBlockedArtists(items) { item ->
            when (item) {
                is UnifiedSearchResultItem.SongItem -> item.track.artists.mapNotNull { it.id?.toDeterministicLegacyId() }
                is UnifiedSearchResultItem.LyricItem -> item.track.artists.mapNotNull { it.id?.toDeterministicLegacyId() }
                is UnifiedSearchResultItem.AlbumItem -> item.album.artists.mapNotNull { it.id?.toDeterministicLegacyId() }
                is UnifiedSearchResultItem.ArtistItem -> listOfNotNull(item.artist.id?.toDeterministicLegacyId())
                is UnifiedSearchResultItem.PlaylistItem,
                is UnifiedSearchResultItem.RadioItem,
                is UnifiedSearchResultItem.ProgramItem -> emptyList()
            }
        }
    }
}
