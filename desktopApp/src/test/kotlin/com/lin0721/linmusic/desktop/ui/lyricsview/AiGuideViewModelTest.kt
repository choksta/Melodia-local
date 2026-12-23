package com.lin0721.linmusic.desktop.ui.lyricsview

import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiGuideViewModelTest {

    private val trackA = AiGuideTrack(songId = 1L, title = "Symphony No. 5", artist = "Beethoven", album = "Complete")
    private val trackB = AiGuideTrack(songId = 2L, title = "Nocturne Op. 9 No. 2", artist = "Chopin", album = "Nocturnes")
    private val configured = AiGuideConfig(
        baseUrl = "https://api.example.com/v1",
        apiKey = "sk-test",
        model = "gpt-4o-mini",
        autoGenerateOnTrackChange = false
    )

    private data class VmEnv(
        val vm: AiGuideViewModel,
        val configFlow: MutableStateFlow<AiGuideConfig>,
        val langFlow: MutableStateFlow<ResolvedLanguage>
    )

    private fun TestScope.createVm(
        cache: MutableMap<String, String> = mutableMapOf(),
        config: AiGuideConfig = configured,
        lang: ResolvedLanguage = ResolvedLanguage.ZH_CN,
        generateFn: (AiGuideTrack, ResolvedLanguage, Boolean) -> Flow<AiGuideState> = { _, _, _ ->
            flow {
                emit(AiGuideState.Streaming("## 作曲家\n"))
                emit(AiGuideState.Done("## 作曲家\n内容", fromCache = false))
            }
        }
    ): VmEnv {
        val configFlow = MutableStateFlow(config)
        val langFlow = MutableStateFlow(lang)
        val vm = AiGuideViewModel(
            readCache = { t, l -> cache[t.cacheKey(l)] },
            generateStream = generateFn,
            configFlow = configFlow,
            languageFlow = langFlow,
            scope = backgroundScope
        )
        return VmEnv(vm, configFlow, langFlow)
    }

    @Test
    fun `进入导听命中缓存直接显示`() = runTest(UnconfinedTestDispatcher()) {
        val cache = mutableMapOf(trackA.cacheKey(ResolvedLanguage.ZH_CN) to "## 作曲家\n贝多芬")
        var generated = false
        val env = createVm(cache = cache) { _, _, _ ->
            generated = true
            flow {}
        }

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        advanceUntilIdle()

        assertFalse(generated)
        assertEquals(AiGuideState.Done("## 作曲家\n贝多芬", fromCache = true), env.vm.uiState.value.state)
        assertFalse(env.vm.uiState.value.trackChanged)
    }

    @Test
    fun `首次打开即使开启自动生成也不请求，只查缓存`() = runTest(UnconfinedTestDispatcher()) {
        var generated = false
        val env = createVm(config = configured.copy(autoGenerateOnTrackChange = true)) { _, _, _ ->
            generated = true
            flow {}
        }

        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA, lyricsSettled = true)
        advanceUntilIdle()

        assertFalse(generated)
        assertEquals(AiGuideState.Idle, env.vm.uiState.value.state)
        assertFalse(env.vm.uiState.value.trackChanged)
    }

    @Test
    fun `未配置且无缓存时显示 NotConfigured`() = runTest(UnconfinedTestDispatcher()) {
        val env = createVm(config = AiGuideConfig())

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        advanceUntilIdle()

        assertEquals(AiGuideState.NotConfigured, env.vm.uiState.value.state)
    }

    @Test
    fun `从卡片进入歌词页再返回时不中断生成也不重复请求`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        var calls = 0
        val env = createVm { _, _, _ ->
            calls++
            flow {
                try {
                    emit(AiGuideState.Streaming("生成中..."))
                    gate.await()
                    emit(AiGuideState.Done("完成", fromCache = false))
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
            }
        }

        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA)
        env.vm.generate(force = false)
        testScheduler.runCurrent()

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        testScheduler.runCurrent()
        env.vm.setSlotVisible(AiGuideSlot.CARD, false, trackA)
        testScheduler.runCurrent()
        assertFalse(cancelled)
        assertEquals(1, calls)

        // 返回卡片后关闭歌词页仍保持生成
        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, false, trackA)
        testScheduler.runCurrent()
        assertFalse(cancelled)
        assertEquals(1, calls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(AiGuideState.Done("完成", fromCache = false), env.vm.uiState.value.state)
    }

    @Test
    fun `两个位置都不可见时才取消生成`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        val env = createVm { _, _, _ ->
            flow {
                try {
                    emit(AiGuideState.Streaming("生成中..."))
                    gate.await()
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
            }
        }

        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        env.vm.generate(force = false)
        testScheduler.runCurrent()

        env.vm.setSlotVisible(AiGuideSlot.CARD, false, trackA)
        testScheduler.runCurrent()
        assertFalse(cancelled)

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, false, trackA)
        testScheduler.runCurrent()
        assertTrue(cancelled)
    }

    @Test
    fun `切歌立即清空旧内容并在歌词加载完成后才决定是否自动生成`() = runTest(UnconfinedTestDispatcher()) {
        val cache = mutableMapOf(trackA.cacheKey(ResolvedLanguage.ZH_CN) to "## 作曲家\n旧文章")
        val calls = mutableListOf<AiGuideTrack>()
        val env = createVm(
            cache = cache,
            config = configured.copy(autoGenerateOnTrackChange = true)
        ) { t, _, _ ->
            calls.add(t)
            flow { emit(AiGuideState.Done("新文章", fromCache = false)) }
        }

        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA, lyricsSettled = true)
        advanceUntilIdle()
        assertEquals(AiGuideState.Done("## 作曲家\n旧文章", fromCache = true), env.vm.uiState.value.state)

        // 切到 B 但歌词还在加载：立即清空旧内容且不请求
        env.vm.onTrackChanged(trackB, lyricsSettled = false)
        assertEquals(AiGuideState.Streaming(""), env.vm.uiState.value.state)
        assertTrue(calls.isEmpty())

        // 歌词加载完成，B 无歌词卡片出现，触发自动生成
        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackB, lyricsSettled = true)
        advanceUntilIdle()
        assertEquals(listOf(trackB), calls)
        assertEquals(AiGuideState.Done("新文章", fromCache = false), env.vm.uiState.value.state)
    }

    @Test
    fun `切回已有导听的歌时不等歌词加载直接显示`() = runTest(UnconfinedTestDispatcher()) {
        val cache = mutableMapOf(trackA.cacheKey(ResolvedLanguage.ZH_CN) to "旧文章")
        val env = createVm(cache = cache)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackB, lyricsSettled = true)

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA, lyricsSettled = false)

        assertEquals(AiGuideState.Done("旧文章", fromCache = true), env.vm.uiState.value.state)
    }

    @Test
    fun `等歌词期间又切歌时不替上一首发请求`() = runTest(UnconfinedTestDispatcher()) {
        val calls = mutableListOf<AiGuideTrack>()
        val env = createVm(config = configured.copy(autoGenerateOnTrackChange = true)) { t, _, _ ->
            calls.add(t)
            flow { emit(AiGuideState.Done("新文章", fromCache = false)) }
        }
        val trackC = trackB.copy(songId = 3L)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA, lyricsSettled = true)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackB, lyricsSettled = false)
        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackC, lyricsSettled = true)

        assertEquals(listOf(trackC), calls)
    }

    @Test
    fun `查缓存期间标记未定且不受歌词加载影响`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<String?>()
        val vm = AiGuideViewModel(
            readCache = { _, _ -> gate.await() },
            generateStream = { _, _, _ -> flow {} },
            configFlow = MutableStateFlow(configured),
            languageFlow = MutableStateFlow(ResolvedLanguage.ZH_CN),
            scope = backgroundScope
        )
        vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA, lyricsSettled = false)
        assertTrue(vm.uiState.value.resolving)

        gate.complete(null)
        assertFalse(vm.uiState.value.resolving)
        assertEquals(AiGuideState.Idle, vm.uiState.value.state)
    }

    @Test
    fun `从有歌词切到无歌词且卡片因此出现时算切歌`() = runTest(UnconfinedTestDispatcher()) {
        var calls = 0
        val env = createVm(config = configured.copy(autoGenerateOnTrackChange = true)) { _, _, _ ->
            calls++
            flow { emit(AiGuideState.Done("无歌词导听", fromCache = false)) }
        }

        // 初始 A 有歌词且处于歌词模式（卡片不可见）
        env.vm.setSlotVisible(AiGuideSlot.CARD, false, trackA, lyricsSettled = true)
        // 切到 B，歌词加载中
        env.vm.onTrackChanged(trackB, lyricsSettled = false)
        assertEquals(0, calls)
        // B 加载完无歌词，卡片变为可见
        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackB, lyricsSettled = true)
        advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(AiGuideState.Done("无歌词导听", fromCache = false), env.vm.uiState.value.state)
    }

    @Test
    fun `切歌关闭自动生成时提示切换且不自动请求`() = runTest(UnconfinedTestDispatcher()) {
        var generated = false
        val env = createVm { _, _, _ ->
            generated = true
            flow {}
        }

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        advanceUntilIdle()
        env.vm.onTrackChanged(trackB)
        advanceUntilIdle()

        assertFalse(generated)
        assertEquals(AiGuideState.Idle, env.vm.uiState.value.state)
        assertTrue(env.vm.uiState.value.trackChanged)
        assertEquals(trackB, env.vm.uiState.value.track)
    }

    @Test
    fun `导听展示时切换语言仅重查缓存不自动生成`() = runTest(UnconfinedTestDispatcher()) {
        val cache = mutableMapOf(
            trackA.cacheKey(ResolvedLanguage.ZH_CN) to "中文导听",
            trackA.cacheKey(ResolvedLanguage.EN) to "English guide"
        )
        var generated = false
        val env = createVm(
            cache = cache,
            config = configured.copy(autoGenerateOnTrackChange = true),
            lang = ResolvedLanguage.ZH_CN
        ) { _, _, _ ->
            generated = true
            flow {}
        }

        env.vm.setSlotVisible(AiGuideSlot.CARD, true, trackA)
        advanceUntilIdle()
        assertEquals(AiGuideState.Done("中文导听", fromCache = true), env.vm.uiState.value.state)

        env.langFlow.value = ResolvedLanguage.EN
        advanceUntilIdle()
        assertFalse(generated)
        assertEquals(AiGuideState.Done("English guide", fromCache = true), env.vm.uiState.value.state)

        // 切到无缓存的新曲目后仍不因语言切换自动生成
        cache.remove(trackA.cacheKey(ResolvedLanguage.ZH_CN))
        env.langFlow.value = ResolvedLanguage.ZH_CN
        advanceUntilIdle()
        assertFalse(generated)
        assertEquals(AiGuideState.Idle, env.vm.uiState.value.state)
    }

    @Test
    fun `重新生成透传 force 且错误状态保留`() = runTest(UnconfinedTestDispatcher()) {
        val forces = mutableListOf<Boolean>()
        val env = createVm { _, _, force ->
            forces.add(force)
            flow {
                if (force) emit(AiGuideState.Error(AiGuideError.InvalidKey))
                else emit(AiGuideState.Done("ok", fromCache = false))
            }
        }

        env.vm.setSlotVisible(AiGuideSlot.LYRICS_VIEW, true, trackA)
        advanceUntilIdle()
        env.vm.generate(force = false)
        advanceUntilIdle()
        assertEquals(AiGuideState.Done("ok", fromCache = false), env.vm.uiState.value.state)

        env.vm.generate(force = true)
        advanceUntilIdle()
        assertEquals(listOf(false, true), forces)
        assertEquals(AiGuideState.Error(AiGuideError.InvalidKey), env.vm.uiState.value.state)
    }
}
