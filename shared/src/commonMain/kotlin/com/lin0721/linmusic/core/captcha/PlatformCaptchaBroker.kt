package com.lin0721.linmusic.core.captcha

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

const val CAPTCHA_ERROR_NO_BROWSER = "NO_BROWSER"

sealed interface PlatformCaptchaRequest {
    val id: Long

    data class TencentSlider(
        override val id: Long,
        val eventId: String,
        val txAppId: String
    ) : PlatformCaptchaRequest

    class WebVerification(
        override val id: Long,
        val url: String
    ) : PlatformCaptchaRequest {
        // 验证链接含手机号，禁止默认 toString 输出
        override fun toString(): String = "WebVerification(id=$id)"

        override fun equals(other: Any?): Boolean =
            other is WebVerification && other.id == id && other.url == url

        override fun hashCode(): Int = 31 * id.hashCode() + url.hashCode()
    }
}

sealed interface PlatformCaptchaOutcome {
    data class Verified(val ticket: String, val randstr: String) : PlatformCaptchaOutcome
    data object WebPassed : PlatformCaptchaOutcome
    data object Cancelled : PlatformCaptchaOutcome
    data object Unsupported : PlatformCaptchaOutcome
    data object Timeout : PlatformCaptchaOutcome
    data class Failed(val message: String) : PlatformCaptchaOutcome
}

// 跨平台安全验证协程桥：按队列串行弹出，超时自真正弹出时起算，取消等待时通知宿主关窗
class PlatformCaptchaBroker(
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val cancelCooldownMs: Long = DEFAULT_CANCEL_COOLDOWN_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _requests = MutableSharedFlow<PlatformCaptchaRequest>(
        replay = 0,
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val requests: SharedFlow<PlatformCaptchaRequest> = _requests.asSharedFlow()

    private val _dismissEvents = MutableSharedFlow<Long>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val dismissEvents: SharedFlow<Long> = _dismissEvents.asSharedFlow()

    val hasSubscribers: Boolean
        get() = _requests.subscriptionCount.value > 0

    private val nextId = AtomicLong(0L)
    private val lastCancelAtMs = AtomicLong(Long.MIN_VALUE)
    private val flightMutex = Mutex()
    private val queueMutex = Mutex()
    private var inFlight: CompletableDeferred<Boolean>? = null

    private val pendingLock = Any()
    private var pendingId: Long? = null
    private var pendingResult: CompletableDeferred<PlatformCaptchaOutcome>? = null
    private var pendingUsesCooldown: Boolean = false

    // 同一时刻仅执行一次验证流程，并发进入的调用方共享同一结果
    suspend fun runExclusive(action: suspend () -> Boolean): Boolean {
        val (deferred, isLeader) = flightMutex.withLock {
            val current = inFlight
            if (current != null && !current.isCompleted) {
                current to false
            } else {
                val created = CompletableDeferred<Boolean>()
                inFlight = created
                created to true
            }
        }
        if (!isLeader) {
            return deferred.await()
        }
        return try {
            val result = action()
            deferred.complete(result)
            result
        } catch (e: CancellationException) {
            deferred.complete(false)
            throw e
        } catch (_: Throwable) {
            deferred.complete(false)
            false
        } finally {
            flightMutex.withLock {
                if (inFlight === deferred) {
                    inFlight = null
                }
            }
        }
    }

    // 用户刚关闭受冷却约束的弹窗时，后续请求不再立即弹出
    val isInCancelCooldown: Boolean
        get() {
            val last = lastCancelAtMs.get()
            return last != Long.MIN_VALUE && nowMs() - last < cancelCooldownMs
        }

    suspend fun requestVerification(eventId: String, txAppId: String): PlatformCaptchaOutcome =
        requestInternal(ignoreCooldown = false) { id ->
            PlatformCaptchaRequest.TencentSlider(
                id = id,
                eventId = eventId,
                txAppId = txAppId
            )
        }

    suspend fun requestWebVerification(url: String): PlatformCaptchaOutcome =
        requestInternal(ignoreCooldown = true) { id ->
            PlatformCaptchaRequest.WebVerification(
                id = id,
                url = url
            )
        }

    private suspend fun requestInternal(
        ignoreCooldown: Boolean,
        requestBuilder: (Long) -> PlatformCaptchaRequest
    ): PlatformCaptchaOutcome {
        if (!hasSubscribers) return PlatformCaptchaOutcome.Unsupported
        if (!ignoreCooldown && isInCancelCooldown) return PlatformCaptchaOutcome.Cancelled
        return queueMutex.withLock {
            if (!hasSubscribers) return@withLock PlatformCaptchaOutcome.Unsupported
            if (!ignoreCooldown && isInCancelCooldown) return@withLock PlatformCaptchaOutcome.Cancelled
            val id = nextId.incrementAndGet()
            val deferred = CompletableDeferred<PlatformCaptchaOutcome>()
            synchronized(pendingLock) {
                pendingId = id
                pendingResult = deferred
                pendingUsesCooldown = !ignoreCooldown
            }
            val emitted = _requests.tryEmit(requestBuilder(id))
            if (!emitted) {
                clearPending(id)
                return@withLock PlatformCaptchaOutcome.Failed("无法打开安全验证窗口")
            }
            var completedNormally = false
            try {
                val outcome = withTimeoutOrNull(timeoutMs) { deferred.await() }
                completedNormally = true
                outcome ?: PlatformCaptchaOutcome.Timeout
            } finally {
                val wasPending = clearPending(id)
                if (!completedNormally || wasPending) {
                    _dismissEvents.tryEmit(id)
                }
            }
        }
    }

    fun submitVerified(requestId: Long, ticket: String, randstr: String) {
        complete(requestId, PlatformCaptchaOutcome.Verified(ticket, randstr))
    }

    fun submitWebPassed(requestId: Long) {
        complete(requestId, PlatformCaptchaOutcome.WebPassed)
    }

    // 仅命中当前挂起且启用冷却的请求时计入冷却，迟到取消与网页验证不影响酷狗冷却
    fun cancel(requestId: Long) {
        if (complete(requestId, PlatformCaptchaOutcome.Cancelled)) {
            lastCancelAtMs.set(nowMs())
        }
    }

    fun fail(requestId: Long, message: String) {
        complete(requestId, PlatformCaptchaOutcome.Failed(message))
    }

    private fun complete(requestId: Long, outcome: PlatformCaptchaOutcome): Boolean {
        val pair = synchronized(pendingLock) {
            if (pendingId == requestId) {
                val result = pendingResult
                val usesCooldown = pendingUsesCooldown
                pendingId = null
                pendingResult = null
                pendingUsesCooldown = false
                result to usesCooldown
            } else {
                null
            }
        } ?: return false
        val completed = pair.first?.complete(outcome) == true
        return completed && pair.second
    }

    private fun clearPending(requestId: Long): Boolean = synchronized(pendingLock) {
        if (pendingId == requestId) {
            pendingId = null
            pendingResult = null
            pendingUsesCooldown = false
            true
        } else {
            false
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 3 * 60 * 1000L
        const val DEFAULT_CANCEL_COOLDOWN_MS = 60 * 1000L
    }
}
