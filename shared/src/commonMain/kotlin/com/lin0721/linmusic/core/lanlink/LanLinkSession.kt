package com.lin0721.linmusic.core.lanlink

import com.lin0721.linmusic.core.aiguide.AiGuideRepository
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.strings.ConnectivityStrings
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.net.Socket
import java.security.GeneralSecurityException

private const val TAG = "LanLinkSession"
private const val BYE_SEND_TIMEOUT_MS = 800L

// 管理认证后单条加密长连接的心跳、账号校验与歌单外部曲目/红心双向同步
@OptIn(FlowPreview::class)
internal class LanLinkSession(
    private val socket: Socket,
    sessionKey: ByteArray,
    isHost: Boolean,
    val peerDeviceId: String,
    val peerDeviceName: String,
    private val store: PlaylistExternalTrackStore,
    private val userPreferences: UserPreferences,
    private val onUnpairedByPeer: suspend () -> Unit,
    private val onSyncStateChanged: (LanLinkSyncState, String) -> Unit,
    private val onMessageReceived: (suspend (LanLinkMessage) -> Unit)? = null,
    private val onByeByPeer: (suspend (String) -> Unit)? = null,
    val peerProtocolVersion: Int = LanLinkConstants.PROTOCOL_VERSION_V1,
    aiGuideRepository: AiGuideRepository? = null
) {
    val negotiatedProtocolVersion: Int = minOf(
        LanLinkConstants.PROTOCOL_VERSION,
        peerProtocolVersion.coerceAtLeast(LanLinkConstants.PROTOCOL_VERSION_V1)
    )

    private val cipher = LanLinkSessionCipher(sessionKey, isHost)
    private val sendMutex = Mutex()
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()
    // 导听与账号无关，不受 canSync 限制
    private val aiGuideSync = aiGuideRepository?.let { LanLinkAiGuideSync(it, ::sendEncrypted) }

    @Volatile
    private var localUid: Long? = null

    @Volatile
    private var peerUid: Long? = null

    @Volatile
    private var localAccounts: Map<String, String> = emptyMap()

    @Volatile
    private var peerAccounts: Map<String, String> = emptyMap()

    @Volatile
    private var peerAccountKnown: Boolean = false

    @Volatile
    private var lastSyncedSignature: String? = null

    @Volatile
    private var closed: Boolean = false

    // 发送锁可能被导听批次占用，读循环不能等它；积压时只应答最新一次心跳
    private val pendingPong = Channel<Long>(Channel.CONFLATED)

    private val probeLock = Any()
    private var pendingProbe: CompletableDeferred<Boolean>? = null

    suspend fun run() {
        try {
            socket.soTimeout = LanLinkConstants.HEARTBEAT_TIMEOUT_MS.toInt()
            val initialUid = userPreferences.activeUid.first()
            val initialAccounts = userPreferences.activeAccountsByPlatform.first()
                .map { (platform, account) -> platform.key to account.accountId.canonical }
                .toMap()
            localUid = initialUid
            localAccounts = initialAccounts
            sendEncrypted(accountExchange(initialUid, initialAccounts))
            updateSyncStatus(initialPushIfNeeded = false)

            coroutineScope {
                val heartbeatJob = launch(Dispatchers.IO) {
                    while (!closed && !socket.isClosed) {
                        delay(LanLinkConstants.HEARTBEAT_INTERVAL_MS)
                        runCatching { sendEncrypted(LanLinkMessage.Ping(System.currentTimeMillis())) }
                            .onFailure {
                                close()
                                return@launch
                            }
                    }
                }

                val pongJob = launch(Dispatchers.IO) {
                    for (timestampMs in pendingPong) {
                        try {
                            sendEncrypted(LanLinkMessage.Pong(timestampMs))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // 失败时 sendEncrypted 已关闭连接
                            return@launch
                        }
                    }
                }

                val uidJob = launch(Dispatchers.IO) {
                    userPreferences.activeAccountsByPlatform
                        .distinctUntilChanged()
                        .drop(1)
                        .collect { accounts ->
                            val mapped = accounts
                                .map { (platform, account) -> platform.key to account.accountId.canonical }
                                .toMap()
                            val uid = accounts[com.lin0721.linmusic.core.source.MusicPlatform.NETEASE]?.uid
                            localUid = uid
                            localAccounts = mapped
                            lastSyncedSignature = null
                            runCatching {
                                sendEncrypted(accountExchange(uid, mapped))
                            }
                            updateSyncStatus(initialPushIfNeeded = true)
                        }
                }

                val snapshotJob = launch(Dispatchers.IO) {
                    // 跳过订阅首帧，首次同步由 AccountExchange 匹配触发；本地后续变更防抖 1s 推送
                    store.snapshotFlow
                        .drop(1)
                        .debounce(LanLinkConstants.SYNC_DEBOUNCE_MS)
                        .collect { snapshot ->
                            if (canSync()) {
                                runCatching {
                                    sendEncrypted(LanLinkMessage.SyncSnapshot(snapshot, System.currentTimeMillis()))
                                }
                            }
                        }
                }

                val aiGuideJobs = aiGuideSync?.start(this).orEmpty()

                try {
                    withContext(Dispatchers.IO) {
                        readLoop()
                    }
                } finally {
                    // 读循环结束后必须取消永不终止的流收集子协程，否则 coroutineScope 永久挂起导致会话对象泄漏
                    // 阻塞中的写出无法取消，须先关套接字
                    close()
                    heartbeatJob.cancel()
                    pongJob.cancel()
                    uidJob.cancel()
                    snapshotJob.cancel()
                    aiGuideJobs.forEach { it.cancel() }
                }
            }
        } finally {
            close()
        }
    }

    suspend fun sendUnpairedAndClose(reason: String = AppI18n.current.connectivity.lanLinkPeerUnpairedReason) {
        runCatching {
            if (!closed && !socket.isClosed) {
                sendEncrypted(LanLinkMessage.UnpairedNotice(reason))
            }
        }
        close()
    }

    // 正常关闭前尽力向对端发送 Bye，超时或失败均立即关闭底层连接
    suspend fun sendByeAndClose(reason: String = "normal_disconnect") {
        withTimeoutOrNull(BYE_SEND_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (!closed && !socket.isClosed) {
                        sendEncrypted(LanLinkMessage.Bye(reason))
                    }
                }
            }
        }
        close()
    }

    // 遥控协调器在主线程调度，Android 主线程写 socket 会抛 NetworkOnMainThreadException
    suspend fun sendMessage(message: LanLinkMessage) = withContext(Dispatchers.IO) {
        sendEncrypted(message)
    }

    // 主动发送 Ping 探活，收到任意非终止合法帧即视为存活；超时或已关闭时返回 false 并断开连接
    suspend fun probeAlive(timeoutMs: Long = LanLinkConstants.FOREGROUND_PROBE_TIMEOUT_MS): Boolean {
        if (closed || socket.isClosed) return false
        var shouldSendPing = false
        val deferred = synchronized(probeLock) {
            if (closed || socket.isClosed) return false
            val existing = pendingProbe
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                CompletableDeferred<Boolean>().also {
                    pendingProbe = it
                    shouldSendPing = true
                }
            }
        }
        // 发送与等待共同受 timeoutMs 约束，防止旧写阻塞占用 sendMutex 导致探活无限挂起
        val alive = try {
            withTimeoutOrNull(timeoutMs) {
                if (shouldSendPing) {
                    try {
                        withContext(Dispatchers.IO) {
                            sendEncrypted(LanLinkMessage.Ping(System.currentTimeMillis()))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        deferred.complete(false)
                        return@withTimeoutOrNull false
                    }
                }
                deferred.await()
            } == true
        } finally {
            synchronized(probeLock) {
                if ((shouldSendPing || deferred.isCompleted) && pendingProbe === deferred) {
                    pendingProbe = null
                }
            }
        }
        if (!alive && (shouldSendPing || deferred.isCompleted)) {
            close()
        }
        return alive
    }

    fun close() {
        closed = true
        val probe = synchronized(probeLock) {
            pendingProbe.also { pendingProbe = null }
        }
        probe?.complete(false)
        runCatching { socket.close() }
    }

    private fun accountExchange(uid: Long?, accounts: Map<String, String>) =
        LanLinkMessage.AccountExchange(uid = uid, activeAccounts = accounts, aiGuideSync = aiGuideSync != null)

    private suspend fun readLoop() {
        while (!closed && !socket.isClosed) {
            val frame = try {
                LanLinkFrameCodec.readFrame(input)
            } catch (_: IOException) {
                break
            } ?: break

            val plaintext = try {
                cipher.decryptFrame(frame)
            } catch (e: GeneralSecurityException) {
                AppLogger.w(TAG, "收到无法通过 AEAD 校验的帧，断开连接", e)
                break
            }

            val message = try {
                LanLinkJson.decodeFromString<LanLinkMessage>(plaintext.decodeToString())
            } catch (e: Exception) {
                AppLogger.w(TAG, "收到非法 JSON 控制消息，忽略", e)
                continue
            }

            if (message !is LanLinkMessage.Bye &&
                message !is LanLinkMessage.UnpairedNotice &&
                message !is LanLinkMessage.ErrorMessage
            ) {
                val probe = synchronized(probeLock) {
                    pendingProbe.also { pendingProbe = null }
                }
                probe?.complete(true)
            }

            when (message) {
                is LanLinkMessage.AccountExchange -> {
                    peerUid = message.uid
                    peerAccounts = message.activeAccounts
                    peerAccountKnown = true
                    if (!canSync()) {
                        lastSyncedSignature = null
                    }
                    updateSyncStatus(initialPushIfNeeded = true)
                    if (message.aiGuideSync) aiGuideSync?.onPeerSupported()
                }

                is LanLinkMessage.AiGuideManifest -> aiGuideSync?.onPeerManifest(message.entries)

                is LanLinkMessage.AiGuideEntries -> aiGuideSync?.onPeerEntries(message.entries)

                is LanLinkMessage.SyncSnapshot -> {
                    if (canSync()) {
                        store.applyMergedRemoteSnapshot(message.snapshot)
                    }
                }

                is LanLinkMessage.Ping -> {
                    pendingPong.trySend(message.timestampMs)
                }

                is LanLinkMessage.Pong -> Unit

                is LanLinkMessage.Bye -> {
                    AppLogger.i(TAG, "收到对端断开通知: ${message.reason}")
                    onByeByPeer?.invoke(message.reason)
                    onMessageReceived?.invoke(message)
                    break
                }

                is LanLinkMessage.UnpairedNotice -> {
                    onUnpairedByPeer()
                    break
                }

                is LanLinkMessage.ErrorMessage -> {
                    AppLogger.w(TAG, "对端返回错误: ${message.code} - ${message.message}")
                    break
                }

                else -> {
                    onMessageReceived?.invoke(message)
                }
            }
        }
    }

    private fun canSync(): Boolean {
        if (!peerAccountKnown) return false
        val currentLocal = localUid
        if (currentLocal != null && peerUid == currentLocal) return true
        if (negotiatedProtocolVersion >= LanLinkConstants.PROTOCOL_VERSION) {
            return localAccounts.any { (platformKey, canonical) ->
                peerAccounts[platformKey] == canonical
            }
        }
        return false
    }

    private fun syncSignature(): String {
        val matched = localAccounts.entries
            .filter { (k, v) -> peerAccounts[k] == v }
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }
        return if (matched.isNotEmpty()) matched else "uid:${localUid ?: ""}"
    }

    private suspend fun updateSyncStatus(initialPushIfNeeded: Boolean) {
        val currentLocal = localUid
        val currentPeer = peerUid
        val hasAnyLocal = currentLocal != null || localAccounts.isNotEmpty()
        val hasAnyPeer = currentPeer != null || peerAccounts.isNotEmpty()
        val c = AppI18n.current.connectivity
        when {
            !peerAccountKnown -> {
                onSyncStateChanged(LanLinkSyncState.IDLE, c.syncStatusLabel(LanLinkSyncState.IDLE))
            }
            !hasAnyLocal || !hasAnyPeer -> {
                onSyncStateChanged(LanLinkSyncState.NOT_LOGGED_IN, c.syncStatusLabel(LanLinkSyncState.NOT_LOGGED_IN))
            }
            !canSync() -> {
                onSyncStateChanged(LanLinkSyncState.ACCOUNT_MISMATCH, c.syncStatusLabel(LanLinkSyncState.ACCOUNT_MISMATCH))
            }
            else -> {
                onSyncStateChanged(LanLinkSyncState.SYNCED, c.syncStatusLabel(LanLinkSyncState.SYNCED))
                val signature = syncSignature()
                if (initialPushIfNeeded && lastSyncedSignature != signature) {
                    lastSyncedSignature = signature
                    val snapshot = store.snapshot()
                    runCatching {
                        sendEncrypted(LanLinkMessage.SyncSnapshot(snapshot, System.currentTimeMillis()))
                    }
                }
            }
        }
    }

    private suspend fun sendEncrypted(message: LanLinkMessage) {
        val outbound = message.projectForProtocol(negotiatedProtocolVersion) ?: return
        try {
            val encoded = LanLinkJson.encodeToString<LanLinkMessage>(outbound).encodeToByteArray()
            // 加密与写出同在锁内，保证帧序号与线上顺序一致，否则对端按递增校验会拒收
            sendMutex.withLock {
                if (closed || socket.isClosed) throw IOException(AppI18n.current.connectivity.lanLinkSessionClosed)
                LanLinkFrameCodec.writeFrame(output, cipher.encryptFrame(encoded))
            }
        } catch (t: Throwable) {
            if (t !is CancellationException) {
                close()
            }
            throw t
        }
    }
}

internal fun ConnectivityStrings.syncStatusLabel(state: LanLinkSyncState): String = when (state) {
    LanLinkSyncState.IDLE -> lanLinkCheckingAccount
    LanLinkSyncState.NOT_LOGGED_IN -> lanLinkNotLoggedInNoSync
    LanLinkSyncState.ACCOUNT_MISMATCH -> lanLinkAccountMismatchNoSync
    LanLinkSyncState.SYNCED -> lanLinkSynced
}
