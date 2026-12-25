package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.lanlink.ConnectedPeerInfo
import com.lin0721.linmusic.core.lanlink.PlaybackTarget

// 远程设备系统音量步进映射（0..100 百分比 <-> 0..20 系统音量格，每格 5%）
object LanLinkRemoteVolume {
    const val MAX_STEPS = 20
    const val STEP_PERCENT = 5

    fun percentToStep(percent: Int): Int =
        ((percent.coerceIn(0, 100) + 2) / STEP_PERCENT).coerceIn(0, MAX_STEPS)

    fun stepToPercent(step: Int): Int =
        step.coerceIn(0, MAX_STEPS) * STEP_PERCENT

    fun increaseStep(currentPercent: Int): Int =
        (percentToStep(currentPercent) + 1).coerceAtMost(MAX_STEPS)

    fun decreaseStep(currentPercent: Int): Int =
        (percentToStep(currentPercent) - 1).coerceAtLeast(0)

    fun unmutePercent(lastAudiblePercent: Int): Int =
        lastAudiblePercent.takeIf { it > 0 }?.coerceIn(0, 100) ?: 100
}

// 系统输出路由发布快照
data class LanLinkRouteSnapshot(
    val routeId: String,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val volumeStep: Int
)

fun lanLinkRouteIdFor(deviceId: String): String = "lanlink_route_$deviceId"

fun lanLinkSessionIdFor(deviceId: String): String = "lanlink_session_$deviceId"

fun resolvePublishedLanLinkRoute(
    lanLinkEnabled: Boolean,
    keepaliveEnabled: Boolean,
    connectedPeer: ConnectedPeerInfo?,
    volumePercent: Int
): LanLinkRouteSnapshot? {
    if (!lanLinkEnabled || !keepaliveEnabled || connectedPeer == null) return null
    val displayName = connectedPeer.deviceName.ifBlank { AppI18n.current.connectivity.defaultDesktopDeviceName }
    return LanLinkRouteSnapshot(
        routeId = lanLinkRouteIdFor(connectedPeer.deviceId),
        peerDeviceId = connectedPeer.deviceId,
        peerDeviceName = displayName,
        volumeStep = LanLinkRemoteVolume.percentToStep(volumePercent)
    )
}

fun shouldUseRemoteSessionPlayer(
    keepaliveEnabled: Boolean,
    target: PlaybackTarget
): Boolean = keepaliveEnabled && target is PlaybackTarget.Remote

// 追踪 Provider Session 与 MediaRouter2 控制器归属，过滤主动释放及过期会话的滞后回调
internal class LanLinkMediaRouteReleaseTracker(
    private val maxTrackedIds: Int = 32
) {
    private val capacity = maxTrackedIds.coerceAtLeast(1)

    private var sessionSeq = 0L
    private var activeSessionId: String? = null
    private val handledSessionIds = LinkedHashSet<String>()

    private var activeControllerId: String? = null
    private val handledControllerIds = LinkedHashSet<String>()

    @Synchronized
    fun allocateSessionId(peerDeviceId: String): String {
        val seq = ++sessionSeq
        val sessionId = "${lanLinkSessionIdFor(peerDeviceId)}_$seq"
        activeSessionId = sessionId
        return sessionId
    }

    @Synchronized
    fun markActiveSessionSelfReleased() {
        val current = activeSessionId ?: return
        recordHandled(handledSessionIds, current)
        activeSessionId = null
    }

    @Synchronized
    fun shouldSwitchToLocalOnProviderRelease(sessionId: String): Boolean {
        if (sessionId != activeSessionId || sessionId in handledSessionIds) return false
        recordHandled(handledSessionIds, sessionId)
        activeSessionId = null
        return true
    }

    @Synchronized
    fun onControllerActivated(controllerId: String) {
        if (controllerId in handledControllerIds) return
        activeControllerId = controllerId
    }

    @Synchronized
    fun isControllerHandled(controllerId: String): Boolean = controllerId in handledControllerIds

    @Synchronized
    fun markSelfReleasedController(controllerId: String) {
        recordHandled(handledControllerIds, controllerId)
        if (activeControllerId == controllerId) {
            activeControllerId = null
        }
    }

    @Synchronized
    fun clearActiveController() {
        activeControllerId = null
    }

    @Synchronized
    fun shouldSwitchToLocalOnControllerRelease(controllerId: String): Boolean {
        if (controllerId in handledControllerIds) return false
        recordHandled(handledControllerIds, controllerId)
        if (activeControllerId != null && activeControllerId != controllerId) {
            return false
        }
        if (activeControllerId == controllerId) {
            activeControllerId = null
        }
        return true
    }

    private fun recordHandled(target: LinkedHashSet<String>, id: String) {
        target.remove(id)
        target.add(id)
        while (target.size > capacity) {
            val iterator = target.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
    }
}
