package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.api.AccountInfoResponse
import com.lin0721.linmusic.core.api.QrCheckResponse
import com.lin0721.linmusic.core.api.QrKeyResponse
import com.lin0721.linmusic.core.kugou.isExplicitKugouTokenInvalid
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 请求返回前账号已退出、重新登录或切换时，旧结果不得影响现有账号
class SessionRaceTest {

    private val now = 1_000_000_000L
    private val prefs = UserPreferences(InMemoryPreferencesStore(), nowMs = { now })

    private fun kugouAccount(token: String) = StoredAccount(
        uid = 201L,
        nickname = "酷狗号",
        platform = MusicPlatform.KUGOU,
        platformUid = "201",
        credentials = mapOf("token" to token)
    )

    private fun kugouMonitor(provider: PlatformAuthProvider) = SessionMonitor(
        userPreferences = prefs,
        authRepository = FakeAuthRepository(),
        nowMs = { now },
        platformSessionRegistry = PlatformSessionRegistry(listOf(provider))
    )

    private suspend fun storedKugouToken(): String? =
        prefs.activeAccountOf(MusicPlatform.KUGOU).first()?.credentials?.get("token")

    @Test
    fun `续期途中退出的账号不会被写回`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val provider = GatedKugouProvider { account ->
            Result.success(PlatformAuthResult(account.copy(credentials = mapOf("token" to "refreshed"))))
        }

        val job = launch { kugouMonitor(provider).handlePlatformUnauthorized(MusicPlatform.KUGOU) }
        provider.requestSent.await()
        prefs.removePlatformAccount(AccountId.kugou("201"))
        provider.release.complete(Unit)
        job.join()

        assertTrue(prefs.accountsOf(MusicPlatform.KUGOU).first().isEmpty())
    }

    @Test
    fun `业务接口被拒后主动续期，凭据已更新时直接复用`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val rejected = prefs.activeAccountOf(MusicPlatform.KUGOU).first()!!
        var refreshCount = 0
        val provider = GatedKugouProvider { account ->
            refreshCount++
            Result.success(PlatformAuthResult(account.copy(credentials = mapOf("token" to "refreshed"))))
        }
        provider.release.complete(Unit)
        val monitor = kugouMonitor(provider)

        assertEquals("refreshed", monitor.renewPlatformSession(rejected)?.credentials?.get("token"))
        assertEquals("refreshed", storedKugouToken())
        assertEquals("refreshed", monitor.renewPlatformSession(rejected)?.credentials?.get("token"))
        assertEquals(1, refreshCount)
    }

    @Test
    fun `主动续期失败时保留账号`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val provider = GatedKugouProvider {
            Result.failure(AppError.BizError(code = 20018, rawMsg = "token invalid"))
        }
        provider.release.complete(Unit)
        val rejected = prefs.activeAccountOf(MusicPlatform.KUGOU).first()!!

        assertEquals(null, kugouMonitor(provider).renewPlatformSession(rejected))
        assertEquals("old", storedKugouToken())
    }

    @Test
    fun `续期途中重新登录后旧续期失败不会移除新账号`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val provider = GatedKugouProvider {
            Result.failure(AppError.BizError(code = 20018, rawMsg = "token invalid"))
        }

        val job = launch { kugouMonitor(provider).handlePlatformUnauthorized(MusicPlatform.KUGOU) }
        provider.requestSent.await()
        prefs.upsertPlatformAccount(kugouAccount("new"))
        provider.release.complete(Unit)
        job.join()

        assertEquals("new", storedKugouToken())
        assertTrue(provider.logoutAccounts.isEmpty())
    }

    @Test
    fun `续期途中重新登录后旧续期结果不会覆盖新凭据`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val provider = GatedKugouProvider { account ->
            Result.success(PlatformAuthResult(account.copy(credentials = mapOf("token" to "refreshed"))))
        }

        val job = launch { kugouMonitor(provider).handlePlatformUnauthorized(MusicPlatform.KUGOU) }
        provider.requestSent.await()
        prefs.upsertPlatformAccount(kugouAccount("new"))
        provider.release.complete(Unit)
        job.join()

        assertEquals("new", storedKugouToken())
    }

    @Test
    fun `登录后补资料途中退出的账号不会被写回`() = runTest {
        val saved = (prefs.upsertPlatformAccount(kugouAccount("new")) as UpsertAccountResult.Added).account
        val provider = GatedKugouProvider()
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = FakeAuthRepository(),
            platformSessionRegistry = PlatformSessionRegistry(listOf(provider))
        )

        val job = launch { switcher.onPlatformAccountLoggedIn(saved, previousAccountId = null) }
        provider.requestSent.await()
        prefs.removePlatformAccount(saved.accountId)
        provider.release.complete(Unit)
        job.join()

        assertTrue(prefs.accountsOf(MusicPlatform.KUGOU).first().isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `续期途中切换账号后原账号失效不算切换`() = runTest {
        prefs.upsertPlatformAccount(kugouAccount("other").copy(uid = 202L, platformUid = "202"))
        prefs.upsertPlatformAccount(kugouAccount("old"))
        val provider = GatedKugouProvider {
            Result.failure(AppError.BizError(code = 20018, rawMsg = "token invalid"))
        }
        val monitor = kugouMonitor(provider)
        val events = mutableListOf<PlatformAccountChangeEvent>()
        val notices = mutableListOf<PlatformExpiredAccountNotice>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            AccountEvents.platformSwitched.collect { events += it }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            monitor.platformExpiredNotices.collect { notices += it }
        }

        val job = launch { monitor.handlePlatformUnauthorized(MusicPlatform.KUGOU) }
        provider.requestSent.await()
        prefs.switchPlatformAccount(AccountId.kugou("202"))
        provider.release.complete(Unit)
        job.join()

        assertEquals(listOf("202"), prefs.accountsOf(MusicPlatform.KUGOU).first().map { it.platformUid })
        assertTrue(events.isEmpty())
        assertEquals(listOf("201" to false), notices.map { it.expiredAccount.platformUid to it.wasActive })
    }

    private suspend fun loginNeteaseAccounts(lastLoginRefreshAt: Long) {
        for ((uid, token) in listOf(2L to "tokenB", 1L to "tokenA")) {
            prefs.upsertAccount(
                StoredAccount(
                    uid = uid,
                    nickname = "网易$uid",
                    cookies = "MUSIC_U=$token; os=pc",
                    lastLoginRefreshAt = lastLoginRefreshAt
                )
            )
        }
    }

    private suspend fun neteaseCookies(): Map<Long, String> =
        prefs.accountsOf(MusicPlatform.NETEASE).first().associate { it.uid to it.cookies }

    @Test
    fun `网易续期途中切换账号只更新原账号`() = runTest {
        loginNeteaseAccounts(lastLoginRefreshAt = 0L)
        val repo = GatedAuthRepository(gateRefresh = true)
        val monitor = SessionMonitor(prefs, repo, nowMs = { now })

        val job = launch { monitor.verifyAtStartup {} }
        repo.requestSent.await()
        assertTrue(AccountSwitcher(prefs, repo).switchTo(2L))
        repo.release.complete(Unit)
        job.join()

        assertEquals(
            mapOf(1L to "MUSIC_U=tokenA-fresh; os=pc", 2L to "MUSIC_U=tokenB; os=pc"),
            neteaseCookies()
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `网易校验途中切换账号只移除失效的原账号`() = runTest {
        loginNeteaseAccounts(lastLoginRefreshAt = now)
        val repo = GatedAuthRepository(gateAccountInfo = true, expiredTokens = setOf("tokenA"))
        val player = RecordingPlaybackController()
        val monitor = SessionMonitor(
            userPreferences = prefs,
            authRepository = repo,
            playbackControllerProvider = { player },
            nowMs = { now }
        )
        val reasons = mutableListOf<AccountSwitchReason>()
        val notices = mutableListOf<ExpiredAccountNotice>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            AccountEvents.switched.collect { reasons += it.reason }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            monitor.expiredNotices.collect { notices += it }
        }

        val job = launch { monitor.verifyAtStartup {} }
        repo.requestSent.await()
        assertTrue(AccountSwitcher(prefs, repo).switchTo(2L))
        repo.release.complete(Unit)
        job.join()

        assertEquals(mapOf(2L to "MUSIC_U=tokenB; os=pc"), neteaseCookies())
        assertEquals(2L, prefs.activeUid.first())
        assertEquals(listOf("MUSIC_U=tokenA; os=pc"), repo.logoutCookies)
        assertEquals(0, player.stopAndClearCalls)
        // 只有手动切换那一次，失效的后台账号不触发页面刷新
        assertEquals(listOf(AccountSwitchReason.SWITCHED), reasons)
        assertEquals(listOf(1L to false), notices.map { it.expiredProfile.uid to it.wasActive })
    }

    @Test
    fun `退出途中重新登录的账号不会被删除`() = runTest {
        prefs.upsertAccount(StoredAccount(uid = 1L, cookies = "MUSIC_U=old"))
        val repo = GatedAuthRepository(gateLogout = true)

        val job = launch { AccountSwitcher(prefs, repo).logout(AccountId.netease(1L)) }
        repo.requestSent.await()
        prefs.upsertAccount(StoredAccount(uid = 1L, cookies = "MUSIC_U=new"))
        repo.release.complete(Unit)
        job.join()

        assertEquals(mapOf(1L to "MUSIC_U=new"), neteaseCookies())
        assertEquals(listOf("MUSIC_U=old"), repo.logoutCookies)
    }
}

// 指定的请求发出后停住，等测试放行才返回；按 Cookie 区分账号
private class GatedAuthRepository(
    private val gateRefresh: Boolean = false,
    private val gateAccountInfo: Boolean = false,
    private val gateLogout: Boolean = false,
    private val expiredTokens: Set<String> = emptySet()
) : AuthRepository {
    val requestSent = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val logoutCookies = mutableListOf<String>()

    override fun getAccountInfo(cookies: String): Flow<Result<AccountInfoResponse>> = flow {
        if (gateAccountInfo) hold()
        emit(Result.success(if (tokenOf(cookies) in expiredTokens) anonymousAccount() else loggedInAccount()))
    }

    override fun refreshLogin(cookies: String): Flow<Result<List<String>>> = flow {
        if (gateRefresh) hold()
        emit(Result.success(listOf("MUSIC_U=${tokenOf(cookies)}-fresh; Max-Age=1296000; Path=/")))
    }

    override fun logout(cookies: String): Flow<Result<Unit>> = flow {
        logoutCookies += cookies
        if (gateLogout) hold()
        emit(Result.success(Unit))
    }

    override fun getQrKey(): Flow<Result<QrKeyResponse>> = flow { emit(Result.failure(AppError.NetworkError)) }

    override fun checkQrStatus(key: String): Flow<Result<QrCheckResponse>> =
        flow { emit(Result.failure(AppError.NetworkError)) }

    private suspend fun hold() {
        requestSent.complete(Unit)
        release.await()
    }

    private fun tokenOf(cookies: String): String = cookies.substringAfter("MUSIC_U=").substringBefore(";")
}

// 续期或拉取资料的请求发出后停住，等测试放行才返回
private class GatedKugouProvider(
    private val refreshResult: (StoredAccount) -> Result<PlatformAuthResult> = {
        Result.failure(UnsupportedOperationException())
    }
) : PlatformAuthProvider {
    override val platform: MusicPlatform = MusicPlatform.KUGOU
    val requestSent = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val logoutAccounts = mutableListOf<StoredAccount>()

    override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> =
        Result.failure(UnsupportedOperationException())

    override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> =
        Result.failure(UnsupportedOperationException())

    override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> {
        hold()
        return refreshResult(account)
    }

    override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> {
        hold()
        return Result.success(PlatformUserDetail(account.accountId, nickname = "新昵称"))
    }

    override suspend fun logout(account: StoredAccount): Result<Unit> {
        logoutAccounts += account
        return Result.success(Unit)
    }

    override fun isSessionInvalid(error: Throwable): Boolean = isExplicitKugouTokenInvalid(error)

    private suspend fun hold() {
        requestSent.complete(Unit)
        release.await()
    }
}
