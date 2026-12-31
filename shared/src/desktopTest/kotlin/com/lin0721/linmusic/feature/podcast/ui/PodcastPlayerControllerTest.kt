package com.lin0721.linmusic.feature.podcast.ui

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.feature.podcast.data.PodcastProgressPreferences
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgram
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgressEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PodcastPlayerControllerTest {

    private val repository = FakePodcastRepository()
    private val controller = FakePlaybackController()
    private val userPreferences = UserPreferences(InMemoryPreferencesStore())
    private val progressPreferences = PodcastProgressPreferences(InMemoryPreferencesStore())
    private val toasts = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun player(withProgress: Boolean = false) = PodcastPlayerController(
        scope = CoroutineScope(UnconfinedTestDispatcher()),
        repository = repository,
        userPreferences = userPreferences,
        playbackController = controller,
        resourceProvider = testResourceProvider,
        progressPreferences = progressPreferences.takeIf { withProgress }
    )

    private fun logIn() = runBlocking { userPreferences.saveUserProfile(UserProfile(1, "用户", "")) }

    private fun playPodcast(radioId: Long, artist: String = "闲聊时间 · 小林") {
        controller.mutableQueueItem.value = QueueItem(10, "节目", artist, "http://p/1.jpg", radioId = radioId)
        controller.mutablePlayContext.value = PlaybackController.CONTEXT_PODCAST
    }

    @Test
    fun `非播客播放时不是播客状态`() {
        val player = player()
        controller.mutableQueueItem.value = QueueItem(1, "歌", "歌手", "")
        controller.mutablePlayContext.value = "搜索"

        assertFalse(player.state.value.isPodcast)
        assertEquals(0, repository.count("detail:"))
    }

    @Test
    fun `播放播客时拉取电台名称与订阅状态`() {
        repository.radioDetail = { Result.success(testRadioDetail(it, subscribed = true).copy(name = "闲聊时间")) }
        val player = player()

        playPodcast(radioId = 7)

        val state = player.state.value
        assertTrue(state.isPodcast)
        assertTrue(state.canSubscribe)
        assertEquals("闲聊时间", state.radioName)
        assertTrue(state.subscribed)
    }

    @Test
    fun `详情未返回前电台名取自副标题`() {
        repository.radioDetail = { failure() }
        val player = player()

        playPodcast(radioId = 7, artist = "某电台 · 某主播")

        assertEquals("某电台", player.state.value.radioName)
        assertFalse(player.state.value.subscribed)
    }

    @Test
    fun `队列项没有电台id时无法订阅且不拉取详情`() {
        val player = player()

        playPodcast(radioId = 0)

        assertTrue(player.state.value.isPodcast)
        assertFalse(player.state.value.canSubscribe)
        assertEquals(0, repository.count("detail:"))

        player.toggleSubscribe { toasts += it }
        assertEquals(0, repository.count("subscribe:"))
    }

    @Test
    fun `未登录订阅被拦住`() {
        val player = player()
        playPodcast(radioId = 7)

        player.toggleSubscribe { toasts += it }

        assertEquals(0, repository.count("subscribe:"))
        assertEquals(listOf("登录后才能订阅电台"), toasts)
    }

    @Test
    fun `登录后订阅成功更新状态并提示`() {
        logIn()
        val player = player()
        playPodcast(radioId = 7)

        player.toggleSubscribe { toasts += it }

        assertEquals(1, repository.count("subscribe:7:true"))
        assertTrue(player.state.value.subscribed)
        assertFalse(player.state.value.isSubscribing)
        assertEquals(listOf("已订阅"), toasts)

        player.toggleSubscribe { toasts += it }
        assertEquals(1, repository.count("subscribe:7:false"))
        assertFalse(player.state.value.subscribed)
    }

    @Test
    fun `订阅失败保持原状态`() {
        logIn()
        repository.setSubscribed = { _, _ -> failure() }
        val player = player()
        playPodcast(radioId = 7)

        player.toggleSubscribe { toasts += it }

        assertFalse(player.state.value.subscribed)
        assertFalse(player.state.value.isSubscribing)
        assertEquals(1, toasts.size)
    }

    @Test
    fun `切换账号后旧订阅成功不会污染新账号缓存`() = runBlocking {
        logIn()
        val player = player()
        playPodcast(radioId = 7)
        val gate = CompletableDeferred<Result<Unit>>()
        repository.setSubscribed = { _, _ -> gate.await() }

        player.toggleSubscribe { toasts += it }
        assertTrue(player.state.value.isSubscribing)
        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        gate.complete(Result.success(Unit))

        assertFalse(player.state.value.subscribed)
        assertTrue(toasts.isEmpty())
        playPodcast(radioId = 8)
        playPodcast(radioId = 7)
        assertFalse(player.state.value.subscribed)
    }

    @Test
    fun `切换账号和电台后旧订阅结果不能写入缓存`() = runBlocking {
        logIn()
        val player = player()
        playPodcast(radioId = 7)
        val gate = CompletableDeferred<Result<Unit>>()
        repository.setSubscribed = { _, _ -> gate.await() }

        player.toggleSubscribe { toasts += it }
        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        playPodcast(radioId = 8)
        gate.complete(Result.success(Unit))
        playPodcast(radioId = 7)

        assertFalse(player.state.value.subscribed)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun `切换账号后旧订阅失败不会清除新请求状态`() = runBlocking {
        logIn()
        val player = player()
        playPodcast(radioId = 7)
        val old = CompletableDeferred<Result<Unit>>()
        val current = CompletableDeferred<Result<Unit>>()
        var calls = 0
        repository.setSubscribed = { _, _ -> if (calls++ == 0) old.await() else current.await() }

        player.toggleSubscribe { toasts += it }
        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        player.toggleSubscribe { toasts += it }
        assertTrue(player.state.value.isSubscribing)
        old.complete(failure())

        assertTrue(player.state.value.isSubscribing)
        assertTrue(toasts.isEmpty())
        current.complete(Result.success(Unit))
        assertTrue(player.state.value.subscribed)
        assertFalse(player.state.value.isSubscribing)
        assertEquals(listOf("已订阅"), toasts)
    }

    @Test
    fun `退出账号后忽略旧订阅结果`() = runBlocking {
        logIn()
        val player = player()
        playPodcast(radioId = 7)
        val gate = CompletableDeferred<Result<Unit>>()
        repository.setSubscribed = { _, _ -> gate.await() }

        player.toggleSubscribe { toasts += it }
        userPreferences.clearUserProfile()
        gate.complete(Result.success(Unit))

        assertFalse(player.state.value.subscribed)
        assertFalse(player.state.value.isSubscribing)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun `切回原账号也不能让旧订阅结果覆盖新请求`() = runBlocking {
        logIn()
        val player = player()
        playPodcast(radioId = 7)
        val old = CompletableDeferred<Result<Unit>>()
        val current = CompletableDeferred<Result<Unit>>()
        var calls = 0
        repository.setSubscribed = { _, _ -> if (calls++ == 0) old.await() else current.await() }

        player.toggleSubscribe { toasts += it }
        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        userPreferences.switchTo(1L)
        player.toggleSubscribe { toasts += it }
        assertTrue(player.state.value.isSubscribing)
        old.complete(failure())

        assertTrue(player.state.value.isSubscribing)
        assertTrue(toasts.isEmpty())
        current.complete(Result.success(Unit))
        assertTrue(player.state.value.subscribed)
        assertFalse(player.state.value.isSubscribing)
        assertEquals(listOf("已订阅"), toasts)
    }

    @Test
    fun `切到另一个电台的节目时重新拉取并缓存`() {
        repository.radioDetail = { id -> Result.success(testRadioDetail(id, subscribed = id == 8L)) }
        val player = player()

        playPodcast(radioId = 7)
        assertFalse(player.state.value.subscribed)
        playPodcast(radioId = 8)
        assertTrue(player.state.value.subscribed)
        // 切回已缓存的电台不再请求
        playPodcast(radioId = 7)
        assertEquals(1, repository.count("detail:7"))
    }

    @Test
    fun `退出播客上下文后状态复位`() {
        val player = player()
        playPodcast(radioId = 7)
        assertTrue(player.state.value.isPodcast)

        controller.mutablePlayContext.value = "搜索"

        assertEquals(PodcastPlayerState(), player.state.value)
    }

    @Test
    fun `progressMap实时同步播客进度存储`() = runBlocking {
        val player = player(withProgress = true)
        assertTrue(player.progressMap.value.isEmpty())

        val entry = PodcastProgressEntry(
            songId = 10L,
            title = "节目10",
            subtitle = "电台 · 主播",
            coverUrl = "",
            durationMs = 100_000L,
            positionMs = 45_000L,
            updatedAtMs = 123L,
            radioId = 7L
        )
        progressPreferences.upsert(entry)

        assertEquals(entry, player.progressMap.value[10L])
    }

    @Test
    fun `loadRadioContent按电台缓存不重复请求且id非法时不请求`() {
        repository.radioDetail = { id -> Result.success(testRadioDetail(id).copy(desc = "电台介绍$id")) }
        repository.radioPrograms = { _, _, _ -> Result.success(listOf(testProgram(2), testProgram(1))) }
        val player = player()

        player.loadRadioContent(0L, 10)
        player.loadRadioContent(-1L, 10)
        assertEquals(0, repository.count("programs:"))

        playPodcast(radioId = 7)
        // 未触发 loadRadioContent 前不自动拉取节目列表
        assertEquals(0, repository.count("programs:7"))

        player.loadRadioContent(7, 10)
        assertEquals(1, repository.count("programs:7:0:false"))
        assertEquals("电台介绍7", player.radioContent.value.radioDesc)
        assertEquals(2, player.radioContent.value.programs.size)
        assertTrue(player.radioContent.value.isSettled)

        player.loadRadioContent(7, 10)
        assertEquals(1, repository.count("programs:7"))
    }

    @Test
    fun `loadRadioContent失败时不缓存并允许重试`() {
        var shouldFail = true
        repository.radioPrograms = { _, _, _ ->
            if (shouldFail) failure() else Result.success(listOf(testProgram(1)))
        }
        val player = player()
        playPodcast(radioId = 7)

        player.loadRadioContent(7, 10)
        assertTrue(player.radioContent.value.isSettled)
        assertTrue(player.radioContent.value.programs.isEmpty())

        shouldFail = false
        player.loadRadioContent(7, 10)
        assertEquals(2, repository.count("programs:7"))
        assertEquals(1, player.radioContent.value.programs.size)
    }

    @Test
    fun `loadRadioContent换电台时丢弃晚到的旧结果`() {
        val gate7 = CompletableDeferred<Result<List<PodcastProgram>>>()
        repository.radioPrograms = { radioId, _, _ ->
            if (radioId == 7L) gate7.await() else Result.success(listOf(testProgram(8)))
        }
        val player = player()

        playPodcast(radioId = 7)
        player.loadRadioContent(7, 10)
        assertFalse(player.radioContent.value.isSettled)

        playPodcast(radioId = 8)
        player.loadRadioContent(8, 10)
        assertEquals(8L, player.radioContent.value.radioId)
        assertEquals(listOf(8L), player.radioContent.value.programs.map { it.id })

        gate7.complete(Result.success(listOf(testProgram(7))))
        assertEquals(8L, player.radioContent.value.radioId)
        assertEquals(listOf(8L), player.radioContent.value.programs.map { it.id })
    }

    @Test
    fun `换账号后清空缓存并重新取回正在展示的节目`() = runBlocking {
        repository.radioPrograms = { _, _, _ -> Result.success(listOf(testProgram(1))) }
        val player = player()

        playPodcast(radioId = 7)
        player.loadRadioContent(7, 10)
        assertEquals(1, repository.count("programs:7"))
        assertEquals(1, repository.count("detail:7"))

        repository.radioPrograms = { _, _, _ -> Result.success(listOf(testProgram(2))) }
        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        assertEquals(2, repository.count("detail:7"))
        assertEquals(2, repository.count("programs:7"))
        assertEquals(listOf(2L), player.radioContent.value.programs.map { it.id })
    }

    @Test
    fun `换账号时没展示过节目就不请求`() = runBlocking {
        val player = player()
        playPodcast(radioId = 7)

        userPreferences.saveUserProfile(UserProfile(2, "新用户", ""))
        assertEquals(0, repository.count("programs:7"))
        assertFalse(player.radioContent.value.isSettled)
    }

    @Test
    fun `缓存里没有正在播放的这一期时只补取一次`() {
        repository.radioPrograms = { _, _, _ -> Result.success(listOf(testProgram(1).copy(songId = 10))) }
        val player = player()
        playPodcast(radioId = 7)
        player.loadRadioContent(7, 10)
        assertEquals(1, repository.count("programs:7"))

        player.loadRadioContent(7, 11)
        player.loadRadioContent(7, 11)
        assertEquals(2, repository.count("programs:7"))
        assertTrue(player.radioContent.value.isSettled)
    }

    @Test
    fun `详情没取到时先订阅不影响之后补拉电台介绍`() {
        logIn()
        repository.radioDetail = { failure() }
        val player = player()
        playPodcast(radioId = 7)
        player.toggleSubscribe {}
        assertTrue(player.state.value.subscribed)

        repository.radioDetail = { id -> Result.success(testRadioDetail(id).copy(desc = "电台介绍$id")) }
        controller.mutableQueueItem.value = QueueItem(11, "下一期", "闲聊时间 · 小林", "http://p/1.jpg", radioId = 7)
        assertEquals("电台介绍7", player.radioContent.value.radioDesc)
    }

    @Test
    fun `补取失败后下次还会再取`() {
        repository.radioPrograms = { _, _, _ -> Result.success(listOf(testProgram(1).copy(songId = 10))) }
        val player = player()
        playPodcast(radioId = 7)
        player.loadRadioContent(7, 10)

        repository.radioPrograms = { _, _, _ -> failure() }
        player.loadRadioContent(7, 11)
        assertEquals(listOf(10L), player.radioContent.value.programs.map { it.songId })

        repository.radioPrograms = { _, _, _ ->
            Result.success(listOf(testProgram(2).copy(songId = 11), testProgram(1).copy(songId = 10)))
        }
        player.loadRadioContent(7, 11)
        assertEquals(3, repository.count("programs:7"))
        assertEquals(listOf(11L, 10L), player.radioContent.value.programs.map { it.songId })
    }

    @Test
    fun `晚到的电台详情不会盖掉刚点的订阅`() {
        logIn()
        repository.radioDetail = { failure() }
        val player = player()
        playPodcast(radioId = 7)

        val gate = CompletableDeferred<Unit>()
        repository.radioDetail = { id ->
            gate.await()
            Result.success(testRadioDetail(id, subscribed = false).copy(desc = "电台介绍$id"))
        }
        controller.mutableQueueItem.value = QueueItem(11, "下一期", "闲聊时间 · 小林", "http://p/1.jpg", radioId = 7)
        player.toggleSubscribe {}
        gate.complete(Unit)

        assertTrue(player.state.value.subscribed)
        assertEquals("电台介绍7", player.radioContent.value.radioDesc)
    }

    @Test
    fun `只有当前这一期且没有简介时没有卡片`() {
        val onlyCurrent = PodcastRadioContentState(radioId = 7, programs = listOf(testProgram(1).copy(songId = 10, description = "")))
        assertFalse(onlyCurrent.hasCards(10))
        assertTrue(onlyCurrent.hasCards(11))
        assertTrue(onlyCurrent.copy(radioDesc = "电台介绍").hasCards(10))
    }
}
