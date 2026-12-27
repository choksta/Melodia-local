package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.player.PlaybackController.Companion.CONTEXT_INTELLIGENCE
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.desktop.data.DesktopPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.Executors

class MpvPlaybackControllerHeartModeTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var preferences: PlaybackPreferences
    private lateinit var controller: MpvPlaybackController
    private val response = CompletableDeferred<Result<List<Track>>>()
    private val requested = CompletableDeferred<Unit>()
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "heart-mode-test").apply { isDaemon = true } }
        .asCoroutineDispatcher()

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-heart-mode-test").toFile()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        preferences = PlaybackPreferences(PreferencesStores.get(File(dir, "playback.preferences_pb")))
        val repository = Proxy.newProxyInstance(
            PlaybackRepository::class.java.classLoader,
            arrayOf(PlaybackRepository::class.java)
        ) { _, method, _ ->
            when {
                method.name == "getIntelligenceSongs" -> flow {
                    requested.complete(Unit)
                    emit(response.await())
                }
                Flow::class.java.isAssignableFrom(method.returnType) ->
                    flowOf(Result.failure<Any>(UnsupportedOperationException(method.name)))
                else -> throw UnsupportedOperationException(method.name)
            }
        } as PlaybackRepository
        controller = try {
            MpvPlaybackController(
                repository,
                SettingsPreferences(PreferencesStores.get(File(dir, "settings.preferences_pb"))),
                preferences,
                DesktopPreferences(PreferencesStores.get(File(dir, "desktop.preferences_pb"))),
                localAudioOf = { null },
                scope = scope,
                engineOptions = mapOf("ao" to "null")
            )
        } catch (e: UnsatisfiedLinkError) {
            throw AssumptionViolatedException("缺少 libmpv", e)
        }
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.release()
        scope.cancel()
        dispatcher.close()
        dir.deleteRecursively()
    }

    private fun item(id: Long) = QueueItem(id, "歌曲$id", "歌手$id", "")

    private suspend fun onPlayer(block: () -> Unit) = withContext(dispatcher) { block() }

    private suspend fun awaitContext(context: String?) = withTimeout(5_000) {
        controller.playContext.first { it == context }
    }

    @Test
    fun staleHeartPreferenceStillEntersOnFirstToggle() = runBlocking {
        response.complete(Result.success(listOf(Track(id = 9, name = "推荐"))))
        onPlayer {
            controller.playQueue(listOf(item(1)), 0, "每日推荐", null, 0L)
            controller.setIntelligencePreferred(true)
            controller.toggleIntelligence()
        }
        awaitContext(CONTEXT_INTELLIGENCE)
        assertEquals(listOf(1L, 9L), controller.queue.value.map { it.songId })
    }

    @Test
    fun failedRequestLeavesHeartModeOff() = runBlocking {
        response.complete(Result.failure(IllegalStateException("无推荐")))
        onPlayer {
            controller.playQueue(listOf(item(1)), 0, null, null, 0L)
            controller.toggleIntelligence()
        }
        withTimeout(5_000) { requested.await() }
        onPlayer {}
        assertNull(controller.playContext.value)
        assertFalse(preferences.intelligencePreferred.first())
    }

    @Test
    fun disablingDiscardsPendingRequest() = runBlocking {
        onPlayer {
            controller.playQueue(listOf(item(1)), 0, null, null, 0L)
            controller.toggleIntelligence()
        }
        withTimeout(5_000) { requested.await() }
        onPlayer { controller.disableIntelligence() }
        response.complete(Result.success(listOf(Track(id = 9, name = "推荐"))))
        Thread.sleep(200)
        onPlayer {}
        assertNull(controller.playContext.value)
    }

    @Test
    fun reenteringHeartModeKeepsOriginalQueueBackup() = runBlocking {
        onPlayer {
            controller.playQueue(listOf(item(1), item(2)), 0, "每日推荐", null, 0L)
            controller.playQueue(listOf(item(1), item(8)), 0, CONTEXT_INTELLIGENCE, null, 0L)
            controller.playQueue(listOf(item(1), item(9)), 0, CONTEXT_INTELLIGENCE, null, 0L)
            controller.toggleIntelligence()
        }
        assertEquals("每日推荐", controller.playContext.value)
        assertEquals(listOf(1L, 2L), controller.queue.value.map { it.songId })
    }
}
