package com.lin0721.linmusic.feature.player.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiGuideViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val trackA = AiGuideTrack(songId = 101L, title = "Nocturne", artist = "Chopin", album = "Op.9")
    private val trackB = AiGuideTrack(songId = 202L, title = "Clair de Lune", artist = "Debussy", album = "Suite")

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `双位置可见性_卡片切全屏再退回不中断生成_两者都不可见才取消`() = runTest(testDispatcher) {
        val store = configuredStore(autoGenerate = false)
        var generateCount = 0
        var cancelled = false
        val vm = AiGuideViewModel(
            configStore = store,
            cachedProvider = { _, _ -> null },
            generateProvider = { _, _, _ ->
                generateCount++
                flow {
                    emit(AiGuideState.Streaming("生成中内容"))
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
            }
        )

        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        vm.setSurfaceVisible(AiGuideSurface.CARD, true)
        advanceUntilIdle()
        assertEquals(AiGuideState.Idle, vm.uiState.value.state)

        vm.generate()
        testScheduler.runCurrent()
        assertEquals(1, generateCount)
        assertFalse(cancelled)
        assertEquals(AiGuideState.Streaming("生成中内容"), vm.uiState.value.state)

        // 从卡片进入全屏
        vm.setSurfaceVisible(AiGuideSurface.FULLSCREEN, true)
        testScheduler.runCurrent()
        assertEquals(1, generateCount)
        assertFalse(cancelled)

        // 从全屏退回卡片
        vm.setSurfaceVisible(AiGuideSurface.FULLSCREEN, false)
        testScheduler.runCurrent()
        assertEquals(1, generateCount)
        assertFalse(cancelled)

        // 收起播放页，两者都不可见时取消
        vm.setSurfaceVisible(AiGuideSurface.CARD, false)
        testScheduler.runCurrent()
        assertTrue(cancelled)
    }

    @Test
    fun `首次打开播放页不算切歌_即使开启自动生成也不自动请求`() = runTest(testDispatcher) {
        val store = configuredStore(autoGenerate = true)
        var generateCount = 0
        val vm = AiGuideViewModel(
            configStore = store,
            cachedProvider = { _, _ -> null },
            generateProvider = { _, _, _ ->
                generateCount++
                flow { emit(AiGuideState.Done("不应自动触发", fromCache = false)) }
            }
        )

        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        vm.setSurfaceVisible(AiGuideSurface.CARD, true)
        advanceUntilIdle()

        assertEquals(0, generateCount)
        assertEquals(AiGuideState.Idle, vm.uiState.value.state)
        assertFalse(vm.uiState.value.trackChanged)
    }

    @Test
    fun `从有歌词歌切到无歌词歌且卡片出现_等待歌词加载结束后自动生成`() = runTest(testDispatcher) {
        val store = configuredStore(autoGenerate = true)
        var generateCount = 0
        val vm = AiGuideViewModel(
            configStore = store,
            cachedProvider = { _, _ -> null },
            generateProvider = { track, _, _ ->
                generateCount++
                flow { emit(AiGuideState.Done("导听:${track.title}", fromCache = false)) }
            }
        )

        // 歌 A 有歌词且处于歌词模式，导听不可见
        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        vm.setSurfaceVisible(AiGuideSurface.CARD, false)
        advanceUntilIdle()
        assertEquals(0, generateCount)

        // 切到歌 B，歌词仍在加载中，不得提前请求
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = true)
        advanceUntilIdle()
        assertEquals(0, generateCount)

        // 歌 B 歌词加载结束且无歌词，卡片变为导听展示态，触发自动生成
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = false, cardVisible = true)
        advanceUntilIdle()
        assertEquals(1, generateCount)
        assertEquals(AiGuideState.Done("导听:${trackB.title}", fromCache = false), vm.uiState.value.state)
    }

    @Test
    fun `切歌时立即清空上一首内容_歌词模式切歌不触发自动生成`() = runTest(testDispatcher) {
        val store = configuredStore(autoGenerate = true)
        var generateCount = 0
        val vm = AiGuideViewModel(
            configStore = store,
            cachedProvider = { track, _ -> if (track.songId == trackA.songId) "## 作曲家\n肖邦" else null },
            generateProvider = { _, _, _ ->
                generateCount++
                flow { emit(AiGuideState.Done("new", fromCache = false)) }
            }
        )

        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        vm.setSurfaceVisible(AiGuideSurface.CARD, true)
        advanceUntilIdle()
        assertEquals(AiGuideState.Done("## 作曲家\n肖邦", fromCache = true), vm.uiState.value.state)

        // 切到歌 B（仍在加载歌词），必须立刻清掉歌 A 内容且不发请求
        vm.setSurfaceVisible(AiGuideSurface.CARD, false)
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = true)
        assertEquals(AiGuideState.Idle, vm.uiState.value.state)
        advanceUntilIdle()
        assertEquals(0, generateCount)

        // 歌 B 有歌词且维持歌词模式，加载完成后也不触发请求
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        advanceUntilIdle()
        assertEquals(0, generateCount)
    }

    @Test
    fun `全屏导听切回已有导听的歌_不等歌词加载直接显示`() = runTest(testDispatcher) {
        val vm = AiGuideViewModel(
            configStore = configuredStore(autoGenerate = false),
            cachedProvider = { track, _ -> "旧文章".takeIf { track.songId == trackA.songId } },
            generateProvider = { _, _, _ -> flow {} }
        )
        vm.setSurfaceVisible(AiGuideSurface.FULLSCREEN, true)
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN)
        advanceUntilIdle()

        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, isLyricsLoading = true)
        assertTrue(vm.uiState.value.resolving)
        advanceUntilIdle()

        assertEquals(AiGuideState.Done("旧文章", fromCache = true), vm.uiState.value.state)
        assertFalse(vm.uiState.value.resolving)
    }

    @Test
    fun `全屏导听切歌自动生成_等歌词加载结束才请求`() = runTest(testDispatcher) {
        var generateCount = 0
        val vm = AiGuideViewModel(
            configStore = configuredStore(autoGenerate = true),
            cachedProvider = { _, _ -> null },
            generateProvider = { _, _, _ ->
                generateCount++
                flow { emit(AiGuideState.Done("新文章", fromCache = false)) }
            }
        )
        vm.setSurfaceVisible(AiGuideSurface.FULLSCREEN, true)
        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN)
        advanceUntilIdle()

        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = true)
        advanceUntilIdle()
        assertEquals(0, generateCount)
        assertEquals(AiGuideState.Streaming(""), vm.uiState.value.state)

        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = false)
        advanceUntilIdle()
        assertEquals(1, generateCount)
    }

    @Test
    fun `等歌词期间又切歌或卡片隐藏_不替旧状态发请求`() = runTest(testDispatcher) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val calls = mutableListOf<Long?>()
        val vm = AiGuideViewModel(
            configStore = configuredStore(autoGenerate = true),
            cachedProvider = { _, _ -> null },
            generateProvider = { track, _, _ ->
                calls.add(track.songId)
                flow { emit(AiGuideState.Done("新文章", fromCache = false)) }
            }
        )
        val trackC = trackB.copy(songId = 303L)
        vm.syncTrack(trackA, ResolvedLanguage.ZH_CN, cardVisible = true)
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = true, cardVisible = true)
        vm.syncTrack(trackC, ResolvedLanguage.ZH_CN, isLyricsLoading = false, cardVisible = true)
        assertEquals(listOf<Long?>(trackC.songId), calls)

        // 歌词出来后发现有歌词，卡片随之隐藏
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = true, cardVisible = true)
        vm.syncTrack(trackB, ResolvedLanguage.ZH_CN, isLyricsLoading = false, cardVisible = false)
        assertEquals(listOf<Long?>(trackC.songId), calls)
    }

    private suspend fun configuredStore(autoGenerate: Boolean): AiGuideConfigStore {
        val store = AiGuideConfigStore(InMemoryPreferencesDataStore())
        store.selectProvider(AiGuideProvider.DEEPSEEK)
        store.saveCredential(
            AiGuideProvider.DEEPSEEK,
            AiGuideCredential(apiKey = "sk-test", model = "deepseek-chat")
        )
        store.setAutoGenerate(autoGenerate)
        return store
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
