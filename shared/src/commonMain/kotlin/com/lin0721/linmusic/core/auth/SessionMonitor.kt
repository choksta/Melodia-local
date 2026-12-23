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
    val nextProfile: UserProfile?
)

// 跨平台账号过期通知（如酷狗会话失效回退/清理通知）
data class PlatformExpiredAccountNotice(
    val platform: MusicPlatform,
    val expiredAccount: StoredAccount,
    val nextAccount: StoredAccount?
)

// 登录会话的守护：启动与切号时校验并按间隔续期，运行中遇到 301 再核对一次，确认失效时仅移除当前失效账户并回退到最近账户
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
            if (!isLoggedInLocally()) return@withLock
            if (isSessionInvalid()) {
                expireLocked(onExpired)
            }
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
                val refreshed = refreshResult.getOrNull()?.account
                if (refreshed != null) {
                    userPreferences.upsertPlatformAccount(refreshed, activate = false)
                }
                return@withLock
            }
            if (provider.isSessionInvalid(refreshErr)) {
                expirePlatformLocked(platform, activeAccount, provider, "运行期续期", refreshErr)
            } else {
                AppLogger.w(TAG, "${platform.displayName}运行期续期遇到非致命异常，保留当前账号 accountId=${activeAccount.accountId.canonical}", refreshErr)
            }
        }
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
        val visited = HashSet<Long>()
        repeat(UserPreferences.MAX_ACCOUNTS) {
            val activeUid = userPreferences.activeUid.first() ?: return
            if (!visited.add(activeUid)) return
            if (isSessionInvalid()) {
                val nextProfile = expireLocked(onExpired)
                if (!checkFallbackChain || nextProfile == null) return
            } else {
                refreshIfDue()
                return
            }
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
                currentAccount = refreshResult.getOrNull()?.account
                    ?: userPreferences.activeAccountOf(platform).first()
                    ?: currentAccount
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
            val updated = currentAccount.copy(
                nickname = detail.nickname.ifBlank { currentAccount.nickname },
                avatarUrl = detail.avatarUrl.ifBlank { currentAccount.avatarUrl },
                vipLabel = detail.vipLabel,
                lastLoginRefreshAt = if (currentAccount.lastLoginRefreshAt <= 0L) nowMs() else currentAccount.lastLoginRefreshAt
            )
            if (updated != currentAccount) {
                userPreferences.upsertPlatformAccount(updated, activate = false)
            }
            return
        }
    }

    private suspend fun expirePlatformLocked(
        platform: MusicPlatform,
        expiredAccount: StoredAccount,
        provider: PlatformAuthProvider,
        stage: String,
        reason: Throwable
    ) {
        val reasonDesc = (reason as? AppError.BizError)
            ?.let { "BizError(code=${it.code}, msg=${it.rawMsg})" }
            ?: reason::class.simpleName
        AppLogger.w(
            TAG,
            "${platform.displayName}会话已明确失效，移除失效账号 accountId=${expiredAccount.accountId.canonical} stage=$stage reason=$reasonDesc",
            reason
        )
        runCatching { provider.logout(expiredAccount) }
        val nextId = userPreferences.removePlatformAccount(expiredAccount.accountId)
        metadataCache?.clearScope(platform.key)
        metadataCache?.clearScope(expiredAccount.accountId.canonical)
        val nextAccount = if (nextId != null) {
            userPreferences.accountsOf(platform).first().firstOrNull { it.accountId == nextId }
        } else {
            null
        }
        AccountEvents.notifyPlatformSwitched(
            platform = platform,
            previousAccountId = expiredAccount.accountId,
            currentAccountId = nextAccount?.accountId,
            reason = AccountSwitchReason.EXPIRED
        )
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
                nextAccount = nextAccount
            )
        )
    }

    private suspend fun isLoggedInLocally(): Boolean = userPreferences.userProfile.first() != null

    // 服务端明确答复未登录才算失效，并隔一小段时间复核一次防止偶发返回；网络错误等无法判断时按仍有效处理
    private suspend fun isSessionInvalid(): Boolean {
        if (!queryInvalid()) return false
        delay(CONFIRM_DELAY_MS)
        return queryInvalid()
    }

    private suspend fun queryInvalid(): Boolean = authRepository.getAccountInfo().first().fold(
        onSuccess = { it.profile == null },
        onFailure = { it is AppError.Unauthorized }
    )

    private suspend fun expireLocked(onExpired: suspend () -> Unit): UserProfile? {
        val activeUid = userPreferences.activeUid.first() ?: return null
        val expiredAccount = userPreferences.storedAccounts.first()
            .firstOrNull { it.uid == activeUid }
        val expiredProfile = expiredAccount?.toUserProfile()
            ?: userPreferences.userProfile.first()
            ?: UserProfile(uid = activeUid, nickname = "", avatarUrl = "")

        AppLogger.w(TAG, "账户会话已失效，移除失效账户 uid=$activeUid")
        // 后台网易账号失效不打断其他平台的播放
        if (userPreferences.currentPlatform.first() == MusicPlatform.NETEASE) {
            playbackControllerProvider()?.stopAndClearForAccountChange()
        }
        // 必须在 removeAccount 前调用 logout，保证请求仍携带即将失效的账户凭据且不误注销回落账户
        runCatching { authRepository.logout().first() }
        val nextUid = userPreferences.removeAccount(activeUid)
        clearNeteaseCacheScopes(activeUid, nextUid)

        val nextAccount = if (nextUid != null) {
            userPreferences.storedAccounts.first().firstOrNull { it.uid == nextUid }
        } else {
            null
        }
        val nextProfile = nextAccount?.toUserProfile()
        AccountEvents.notifySwitched(
            previousUid = activeUid,
            currentUid = nextProfile?.uid,
            reason = AccountSwitchReason.EXPIRED
        )
        AccountEvents.notifyPlatformSwitched(
            platform = MusicPlatform.NETEASE,
            previousAccountId = AccountId.netease(activeUid),
            currentAccountId = nextProfile?.uid?.let { AccountId.netease(it) },
            reason = AccountSwitchReason.EXPIRED
        )
        _expiredNotices.tryEmit(
            ExpiredAccountNotice(
                expiredProfile = expiredProfile,
                nextProfile = nextProfile
            )
        )
        if (expiredAccount != null) {
            _platformExpiredNotices.tryEmit(
                PlatformExpiredAccountNotice(
                    platform = MusicPlatform.NETEASE,
                    expiredAccount = expiredAccount,
                    nextAccount = nextAccount
                )
            )
        }
        onExpired()
        return nextProfile
    }

    private suspend fun refreshIfDue() {
        if (nowMs() - userPreferences.lastLoginRefreshAt.first() < REFRESH_INTERVAL_MS) return
        authRepository.refreshLogin().first()
            .onSuccess { headers ->
                val merged = mergeCookies(userPreferences.cookies.first(), headers)
                // 刷新响应异常时不覆盖现有会话
                if (merged.contains("$SESSION_COOKIE=")) {
                    userPreferences.saveCookies(merged)
                    userPreferences.saveLastLoginRefreshAt(nowMs())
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
