package com.lin0721.linmusic.feature.cloud.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudFileFetchTest {

    private class FakeCloudApi(private val responses: Map<Long, CloudFileResponse>) : CloudApi {
        val requested = mutableListOf<Long>()

        override suspend fun getCloudFile(body: CloudFileRequest): CloudFileResponse {
            requested += body.songId
            return responses[body.songId] ?: CloudFileResponse(code = 404, msg = "私有云不存在")
        }

        override suspend fun getCloudSongs(body: CloudListRequest) = CloudListResponse()
        override suspend fun deleteCloudSong(body: CloudDeleteRequest) = CloudActionResponse()
        override suspend fun matchCloudSong(body: CloudMatchRequest) = CloudActionResponse()
    }

    private val file = CloudFileResponse(code = 200, name = "歌手 - 歌.FLAC", size = 4096, url = "https://music.126.net/a")

    @Test
    fun matchedFileIsFetchedByOfficialId() = runBlocking {
        val api = FakeCloudApi(mapOf(186016L to file))
        assertEquals(file, api.fetchCloudFile(songId = 186016, cloudFileId = 900))
        assertEquals(listOf(186016L), api.requested)
    }

    @Test
    fun fallsBackToCloudIdWhenOfficialIdHasNoFile() = runBlocking {
        val api = FakeCloudApi(mapOf(900L to file))
        assertEquals(file, api.fetchCloudFile(songId = 186016, cloudFileId = 900))
        assertEquals(listOf(186016L, 900L), api.requested)
    }

    @Test
    fun sameIdIsRequestedOnce() = runBlocking {
        val api = FakeCloudApi(emptyMap())
        assertFalse(api.fetchCloudFile(songId = 900, cloudFileId = 900).isSuccess)
        assertEquals(listOf(900L), api.requested)
    }

    @Test
    fun expiredLoginIsNotRetried() = runBlocking {
        val api = FakeCloudApi(mapOf(186016L to CloudFileResponse(code = 301)))
        assertEquals(301, api.fetchCloudFile(songId = 186016, cloudFileId = 900).code)
        assertEquals(listOf(186016L), api.requested)
    }

    @Test
    fun blankUrlIsNotSuccess() {
        assertFalse(file.copy(url = "").isSuccess)
        assertTrue(file.isSuccess)
        assertEquals("flac", file.extension)
        assertEquals("", CloudFileResponse().extension)
    }
}
