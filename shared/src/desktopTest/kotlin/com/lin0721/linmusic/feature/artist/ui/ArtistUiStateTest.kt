package com.lin0721.linmusic.feature.artist.ui

import com.lin0721.linmusic.core.model.ArtistDetailInfo
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.AppError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.SocketTimeoutException

class ArtistUiStateTest {

    @Test
    fun transientNetworkErrorRetriesOnlyDetailOnce() = runTest {
        val artist = ArtistDetailInfo(id = 21138L, name = "V.A.")
        var calls = 0
        val result = loadArtistDetailWithRetry {
            if (++calls == 1) Result.failure(AppError.NetworkError()) else Result.success(artist)
        }
        assertEquals(artist, result.getOrThrow())
        assertEquals(2, calls)
    }

    @Test
    fun detailFailureKeepsOriginalErrorAndLimitsRetries() = runTest {
        val cases = listOf(
            AppError.NetworkError() to 2,
            AppError.NetworkError(SocketTimeoutException()) to 1,
            AppError.Unauthorized to 1,
            AppError.ParseError to 1
        )
        for ((error, expected) in cases) {
            var calls = 0
            val result = loadArtistDetailWithRetry {
                calls++
                Result.failure(error)
            }
            assertEquals(error, result.exceptionOrNull())
            assertEquals(expected, calls)
        }
    }

    private fun track(id: Long) = Track(id = id, name = "歌$id")

    private fun successState(
        topSongs: List<Track> = emptyList(),
        allSongs: List<Track> = emptyList()
    ) = ArtistUiState.Success(
        artist = ArtistDetailInfo(id = 1L, name = "歌手"),
        isFollowed = false,
        fansCount = 0L,
        topSongs = topSongs,
        albums = emptyList(),
        similarArtists = emptyList(),
        allSongs = allSongs
    )

    @Test
    fun displaySongsUsesAllSongsWhenAvailable() {
        val top = listOf(track(1L), track(2L))
        val all = listOf(track(10L), track(20L), track(30L))
        val state = successState(topSongs = top, allSongs = all)

        assertEquals(all, state.displaySongs)
    }

    @Test
    fun displaySongsFallsBackToTopSongsWhenAllSongsEmpty() {
        val top = listOf(track(1L), track(2L))
        val state = successState(topSongs = top, allSongs = emptyList())

        assertEquals(top, state.displaySongs)
    }
}
