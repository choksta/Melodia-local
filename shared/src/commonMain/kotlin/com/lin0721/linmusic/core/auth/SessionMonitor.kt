package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "SessionMonitor"
private const val CONFIRM_DELAY_MS = 1_500L
private const val REFRESH_INTERVAL_MS = 6L * 60 * 60 * 1000
private const val PLATFORM_UNAUTHORIZED_COOLDOWN_MS = 10_000L
private const val SESSION_COOKIE = "MUSIC_U"

// 会话过期后的本地状态通知，供壳层区分“还有剩余账户已自动切换”与“已无登录账户”
data class ExpiredAccountNotice(
    val expiredProfile: UserProfile,
    val nextProfile: UserProfile?,
    // 为 false 时失效的是后台账号，未发生切换
    val wasActive: Boolean
)

// 跨平台账号过期通知（如酷狗会话失效回退/清理通知）
data class PlatformExpiredAccountNotice(
    val platform: MusicPlatform,
    val expiredAccount: StoredAccount,
    val nextAccount: StoredAccount?,
    val wasActive: Boolean
)

// 登录会话守护：启动、切号和遇到 301 时校验，按间隔续期；只移除确认失效的账户
class SessionMonitor(
    private val userPreferences: UserPreferences,
    private val authRepository: AuthRepository,
    private val playbackControllerProvider: () -> PlaybackController? = { null },
    private val metadataCache: MetadataCache? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val platformSessionRegistry: PlatformSessionRegistry? = null,
    private val isKugouEnabled: suspend () -> Boolean = { true },
    private val isPlatformEnabled: suspend (MusicPlatform) -> Boolean = { platform ->
        if (platform == MusicPlatform.KUGOU) isKugouEnabled() else true
    },
    private val ensureKugouModeSynced: suspend () -> Unit = {}
) {
    constructor(
        userPreferences: UserPreferences,
        authRepository: AuthRepository,
        nowMs: () -> Long
    ) : this(
        userPreferences = userPreferences,
        authRepository = authRepository,
        playbackControllerProvider = { null },
        metadataCache = null,
        nowMs = nowMs,
        platformSessionRegistry = null,
        isKugouEnabled = { true },
        ensureKugouModeSynced = {}
    )

    private val checkMutex = Mutex()
    private val platformMutexes = HashMap<MusicPlatform, Mutex>()
    private val platformMutexGuard = Mutex()
    private val lastPlatformUnauthorizedCheckMs = ConcurrentHashMap<MusicPlatform, Long>()

    private val _expiredNotices = MutableSharedFlow<ExpiredAccountNotice>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val expiredNotices: SharedFlow<ExpiredAccountNotice> = _expiredNotices.asSharedFlow()

    private val _platformExpiredNotices = MutableSharedFlow<PlatformExpiredAccountNotice>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val platformExpiredNotices: SharedFlow<PlatformExpiredAccountNotice> = _platformExpiredNotices.asSharedFlow()

    @Volatile
    private var registeredOnExpired: (suspend () -> Unit)? = null

    // 常驻收集 301 与跨平台未授权事件；onExpired 在本地登录态清理/切换之后回调
    suspend fun watch(onExpired: suspend () -> Unit): Unit = coroutineScope {
        registeredOnExpired = onExpired
        launch { verifyAtStartup(onExpired) }
        launch {
            AuthEvents.platformUnauthorized.collect { platform ->
                if (platform != MusicPlatform.NETEASE) {
                    handlePlatformUnauthorized(platform)
                }
            }
        }
        AuthEvents.unauthorized.collect { handleUnauthorized(onExpired) }
    }

    suspend fun verifyAtStartup(onExpired: suspend () -> Unit) = coroutineScope {
        launch {
            checkMutex.withLock {
                verifyActiveLocked(onExpired, checkFallbackChain = true)
            }
        }
        val extraPlatforms = platformSessionRegistry
            ?.supportedPlatforms()
            ?.filter { it != MusicPlatform.NETEASE }
            .orEmpty()
        extraPlatforms.forEach { platform ->
            launch {
                platformMutexFor(platform).withLock {
                    verifyPlatformAtStartupLocked(platform)
                }
            }
        }
    }

    // 切到新账户后主动校验当前活跃会话，复用 watch 时注册的过期回调
    suspend fun verifyActiveAccount() {
        val onExpired = registeredOnExpired ?: suspend {}
        checkMutex.withLock {
            verifyActiveLocked(onExpired, checkFallbackChain = false)
        }
    }

    // 未登录时的 301 只是功能需要登录，不是过期
    suspend fun handleUnauthorized(onExpired: suspend () -> Unit) {
        checkMutex.withLock {
            if (userPreferences.currentPlatform.first() == MusicPlatform.LOCAL) return@withLock
            val account = userPreferences.activeAccountOf(MusicPlatform.NETEASE).first() ?: return@withLock
            if (isSessionInvalid(account)) expireLocked(account, onExpired)
        }
    }

    // 运行期酷狗业务接口返回显式 token 失效码时触发：兼容现有调用入口
    suspend fun handleKugouUnauthorized() = handlePlatformUnauthorized(MusicPlatform.KUGOU)

    // 运行期多平台业务接口返回显式凭证失效码时触发：先尝试静默续期，仅明确失效才踢号
    suspend fun handlePlatformUnauthorized(platform: MusicPlatform) {
        if (platform == MusicPlatform.NETEASE) return
        platformMutexFor(platform).withLock {
            if (userPreferences.currentPlatform.first() == MusicPlatform.LOCAL) return@withLock
            val now = nowMs()
            val lastCheck = lastPlatformUnauthorizedCheckMs[platform] ?: 0L
            if (lastCheck > 0L && now - lastCheck < PLATFORM_UNAUTHORIZED_COOLDOWN_MS) {
                return@withLock
            }
            if (!isPlatformEnabled(platform)) return@withLock
            val activeAccount = userPreferences.activeAccountOf(platform).first() ?: return@withLock
            val provider = platformSessionRegistry?.providerOf(platform) ?: return@withLock
            lastPlatformUnauthorizedCheckMs[platform] = now

            val refreshResult = provider.refreshSession(activeAccount)
            val refreshErr = refreshResult.exceptionOrNull()
            if (refreshErr == null) {
                saveRefreshed(activeAccount, refreshResult.getOrThrow().account)
                return@withLock
            }
            if (provider.isSessionInvalid(refreshErr)) {
                expirePlatformLocked(platform, activeAccount, provider, "运行期续期", refreshErr)
            } else {
                AppLogger.w(TAG, "${platform.displayName}运行期续期遇到非致命异常，保留当前账号 accountId=${activeAccount.accountId.canonical}", refreshErr)
            }
        }
    }

    // 业务接口因凭据失去权限被拒时主动续期；返回可用于重试的账号，账号已更换或续期失败返回 null
    suspend fun renewPlatformSession(rejected: StoredAccount): StoredAccount? =
        platformMutexFor(rejected.platform).withLock {
            val current = userPreferences.activeAccountOf(rejected.platform).first()
                ?.takeIf { it.isSameLogin(rejected) }
                ?: return@withLock null
            // 等锁期间凭据已被其他流程续期
            if (current.credentials != rejected.credentials) return@withLock current
            val provider = platformSessionRegistry?.providerOf(rejected.platform) ?: return@withLock null
            provider.refreshSession(current).fold(
                onSuccess = { saveRefreshed(current, it.account) },
                onFailure = {
                    AppLogger.w(TAG, "${rejected.platform.displayName}凭据被拒后续期失败 accountId=${current.accountId.canonical}", it)
                    null
                }
            )
        }

    private suspend fun platformMutexFor(platform: MusicPlatform): Mutex =
        platformMutexGuard.withLock {
            platformMutexes.getOrPut(platform) { Mutex() }
        }

    private suspend fun verifyActiveLocked(
        onExpired: suspend () -> Unit,
        checkFallbackChain: Boolean
    ) {
        if (userPreferences.currentPlatform.first() == MusicPlatform.LOCAL) return
        val visited = HashSet<AccountId>()
        repeat(UserPreferences.MAX_ACCOUNTS) {
            val account = userPreferences.activeAccountOf(MusicPlatform.NETEASE).first() ?: return
            if (!visited.add(account.accountId)) return
            if (!isSessionInvalid(account)) {
                refreshIfDue(account)
                return
            }
            expireLocked(account, onExpired)
            if (!checkFallbackChain) return
        }
    }

    // 启动时校验非网易云平台活跃账号：超 6 小时或首次校验刷新凭证并拉取最新资料；仅明确失效时移除该平台账号
    private suspend fun verifyPlatformAtStartupLocked(platform: MusicPlatform) {
        if (userPreferences.currentPlatform.first() == MusicPlatform.LOCAL) return
        if (!isPlatformEnabled(platform)) return
        if (platform == MusicPlatform.KUGOU) {
            ensureKugouModeSynced()
        }
        val provider = platformSessionRegistry?.providerOf(platform) ?: return
        val visited = HashSet<String>()
        repeat(UserPreferences.MAX_ACCOUNTS) {
            val activeAccount = userPreferences.activeAccountOf(platform).first() ?: return
            if (!visited.add(activeAccount.accountId.canonical)) return

            var currentAccount = activeAccount
            val refreshDue = currentAccount.lastLoginRefreshAt <= 0L ||
                (nowMs() - currentAccount.lastLoginRefreshAt) >= REFRESH_INTERVAL_MS

            if (refreshDue) {
                val refreshResult = provider.refreshSession(currentAccount)
                val refreshErr = refreshResult.exceptionOrNull()
                if (refreshErr != null) {
                    if (provider.isSessionInvalid(refreshErr)) {
                        expirePlatformLocked(platform, currentAccount, provider, "启动续期", refreshErr)
                        return@repeat
                    }
                    AppLogger.w(TAG, "${platform.displayName}会话续期遇到非致命异常，保留当前账号 accountId=${currentAccount.accountId.canonical}", refreshErr)
                    return
                }
                // 续期期间账号已退出或重新登录时不再继续
                currentAccount = saveRefreshed(currentAccount, refreshResult.getOrThrow().account) ?: return
            }

            val detailResult = provider.fetchUserDetail(currentAccount)
            val detailErr = detailResult.exceptionOrNull()
            if (detailErr != null) {
                if (provider.isSessionInvalid(detailErr)) {
                    expirePlatformLocked(platform, currentAccount, provider, "启动拉取资料", detailErr)
                    return@repeat
                }
                AppLogger.w(TAG, "${platform.displayName}拉取用户资料失败，保留当前账号 accountId=${currentAccount.accountId.canonical}", detailErr)
                return
            }

            val detail = detailResult.getOrNull() ?: return
            userPreferences.updateAccount(currentAccount) { it.withDetail(detail) }
            return
        }
    }

    // 续期结果只写回发起续期的那次登录，期间已退出或重新登录则丢弃
    private suspend fun saveRefreshed(snapshot: StoredAccount, refreshed: StoredAccount): StoredAccount? =
        userPreferences.updateAccount(snapshot) {
            it.copy(
                nickname = refreshed.nickname,
                avatarUrl = refreshed.avatarUrl,
                cookies = refreshed.cookies,
                credentials = it.credentials + refreshed.credentials,
                lastLoginRefreshAt = nowMs()
            )
        }

    private suspend fun expirePlatformLocked(
        platform: MusicPlatform,
        expiredAccount: StoredAccount,
        provider: PlatformAuthProvider,
        stage: String,
        reason: Throwable
    ) {
        val wasActive =
            userPreferences.activeAccountOf(platform).first()?.accountId == expiredAccount.accountId
        // 请求期间账号已退出或重新登录，结果作废
        if (!userPreferences.removeAccountIfCurrent(expiredAccount)) return
        val reasonDesc = (reason as? AppError.BizError)
            ?.let { "BizError(code=${it.code}, msg=${it.rawMsg})" }
            ?: reason::class.simpleName
        AppLogger.w(
            TAG,
            "${platform.displayName}会话已明确失效，已移除账号 accountId=${expiredAccount.accountId.canonical} stage=$stage reason=$reasonDesc",
            reason
        )
        metadataCache?.clearScope(platform.key)
        metadataCache?.clearScope(expiredAccount.accountId.canonical)
        val nextAccount = userPreferences.activeAccountOf(platform).first()
        if (wasActive) {
            AccountEvents.notifyPlatformSwitched(
                platform = platform,
                previousAccountId = expiredAccount.accountId,
                currentAccountId = nextAccount?.accountId,
                reason = AccountSwitchReason.EXPIRED
            )
        }
        // 当前平台已无账号时回落到网易（有活跃账号用账号，否则为游客）
        if (nextAccount == null && userPreferences.currentPlatform.first() == platform) {
            playbackControllerProvider()?.stopAndClearForAccountChange()
            userPreferences.setCurrentPlatform(MusicPlatform.NETEASE)
            val netease = userPreferences.activeAccountOf(MusicPlatform.NETEASE).first()?.accountId
            AccountEvents.notifyPlatformSwitched(
                platform = MusicPlatform.NETEASE,
                previousAccountId = netease,
                currentAccountId = netease,
                reason = AccountSwitchReason.EXPIRED
            )
        }
        _platformExpiredNotices.tryEmit(
            PlatformExpiredAccountNotice(
                platform = platform,
                expiredAccount = expiredAccount,
                nextAccount = nextAccount,
                wasActive = wasActive
            )
        )
        runCatching { provider.logout(expiredAccount) }
    }

    // 服务端明确答复未登录才算失效，并隔一小段时间复核一次防止偶发返回；网络错误等无法判断时按仍有效处理
    private suspend fun isSessionInvalid(account: StoredAccount): Boolean {
        if (!queryInvalid(account)) return false
        delay(CONFIRM_DELAY_MS)
        return queryInvalid(account)
    }

    private suspend fun queryInvalid(account: StoredAccount): Boolean =
        authRepository.getAccountInfo(account.cookies).first().fold(
            onSuccess = { it.profile == null },
            onFailure = { it is AppError.Unauthorized }
        )

    private suspend fun expireLocked(expired: StoredAccount, onExpired: suspend () -> Unit) {
        val wasActive =
            userPreferences.activeAccountOf(MusicPlatform.NETEASE).first()?.accountId == expired.accountId
        // 校验期间账号已退出或重新登录，结果作废
        if (!userPreferences.removeAccountIfCurrent(expired)) return
        AppLogger.w(TAG, "账户会话已失效，已移除 uid=${expired.uid}")
        val nextAccount = userPreferences.activeAccountOf(MusicPlatform.NETEASE).first()
        // 后台网易账号失效不打断其他平台的播放
        if (wasActive && userPreferences.currentPlatform.first() == MusicPlatform.NETEASE) {
            playbackControllerProvider()?.stopAndClearForAccountChange()
        }
        clearNeteaseCacheScopes(expired.uid, nextAccount?.uid.takeIf { wasActive })
        if (wasActive) {
            AccountEvents.notifySwitched(
                previousUid = expired.uid,
                currentUid = nextAccount?.uid,
                reason = AccountSwitchReason.EXPIRED
            )
            AccountEvents.notifyPlatformSwitched(
                platform = MusicPlatform.NETEASE,
                previousAccountId = expired.accountId,
                currentAccountId = nextAccount?.accountId,
                reason = AccountSwitchReason.EXPIRED
            )
        }
        _expiredNotices.tryEmit(
            ExpiredAccountNotice(
                expiredProfile = expired.toUserProfile(),
                nextProfile = nextAccount?.toUserProfile(),
                wasActive = wasActive
            )
        )
        _platformExpiredNotices.tryEmit(
            PlatformExpiredAccountNotice(
                platform = MusicPlatform.NETEASE,
                expiredAccount = expired,
                nextAccount = nextAccount,
                wasActive = wasActive
            )
        )
        onExpired()
        runCatching { authRepository.logout(expired.cookies).first() }
    }

    private suspend fun refreshIfDue(account: StoredAccount) {
        if (nowMs() - account.lastLoginRefreshAt < REFRESH_INTERVAL_MS) return
        authRepository.refreshLogin(account.cookies).first()
            .onSuccess { headers ->
                userPreferences.updateAccount(account) {
                    val merged = mergeCookies(it.cookies, headers)
                    // 刷新响应异常时不覆盖现有会话
                    if (merged.contains("$SESSION_COOKIE=")) {
                        it.copy(cookies = merged, lastLoginRefreshAt = nowMs())
                    } else {
                        it
                    }
                }
            }
            .onFailure { AppLogger.w(TAG, "登录续期失败", it) }
    }

    private suspend fun clearNeteaseCacheScopes(vararg uids: Long?) {
        val cache = metadataCache ?: return
        cache.clearScope(MusicPlatform.NETEASE.key)
        cache.clearScope("0")
        uids.filterNotNull().distinct().forEach { uid ->
            cache.clearScope(uid.toString())
            cache.clearScope(AccountId.netease(uid).canonical)
        }
    }
}
