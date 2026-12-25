package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.lanlink.ConnectedPeerInfo
import com.lin0721.linmusic.core.lanlink.PlaybackTarget
import com.lin0721.linmusic.feature.settings.ui.SettingsSearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanLinkMediaRouteStateTest {

    @Test
    fun volumePercentMapsToTwentyStepsAndBack() {
        assertEquals(0, LanLinkRemoteVolume.percentToStep(-10))
        assertEquals(0, LanLinkRemoteVolume.percentToStep(0))
        assertEquals(0, LanLinkRemoteVolume.percentToStep(2))
        assertEquals(1, LanLinkRemoteVolume.percentToStep(3))
        assertEquals(1, LanLinkRemoteVolume.percentToStep(5))
        assertEquals(10, LanLinkRemoteVolume.percentToStep(50))
        assertEquals(19, LanLinkRemoteVolume.percentToStep(97))
        assertEquals(20, LanLinkRemoteVolume.percentToStep(98))
        assertEquals(20, LanLinkRemoteVolume.percentToStep(100))
        assertEquals(20, LanLinkRemoteVolume.percentToStep(150))

        assertEquals(0, LanLinkRemoteVolume.stepToPercent(-1))
        assertEquals(0, LanLinkRemoteVolume.stepToPercent(0))
        assertEquals(25, LanLinkRemoteVolume.stepToPercent(5))
        assertEquals(100, LanLinkRemoteVolume.stepToPercent(20))
        assertEquals(100, LanLinkRemoteVolume.stepToPercent(25))
    }

    @Test
    fun volumeSteppingAndUnmuteRespectBounds() {
        assertEquals(1, LanLinkRemoteVolume.increaseStep(0))
        assertEquals(20, LanLinkRemoteVolume.increaseStep(98))
        assertEquals(20, LanLinkRemoteVolume.increaseStep(100))

        assertEquals(0, LanLinkRemoteVolume.decreaseStep(0))
        assertEquals(0, LanLinkRemoteVolume.decreaseStep(5))
        assertEquals(9, LanLinkRemoteVolume.decreaseStep(50))

        assertEquals(42, LanLinkRemoteVolume.unmutePercent(42))
        assertEquals(100, LanLinkRemoteVolume.unmutePercent(0))
        assertEquals(100, LanLinkRemoteVolume.unmutePercent(-5))
    }

    @Test
    fun publishedRouteRequiresLanLinkKeepaliveAndConnectedPeer() {
        val peer = ConnectedPeerInfo(deviceId = "pc-1", deviceName = "Workstation")

        assertNull(resolvePublishedLanLinkRoute(false, true, peer, 50))
        assertNull(resolvePublishedLanLinkRoute(true, false, peer, 50))
        assertNull(resolvePublishedLanLinkRoute(true, true, null, 50))

        val snapshot = resolvePublishedLanLinkRoute(true, true, peer, 65)
        assertNotNull(snapshot)
        assertEquals("lanlink_route_pc-1", snapshot?.routeId)
        assertEquals("pc-1", snapshot?.peerDeviceId)
        assertEquals("Workstation", snapshot?.peerDeviceName)
        assertEquals(13, snapshot?.volumeStep)

        val fallbackName = resolvePublishedLanLinkRoute(
            lanLinkEnabled = true,
            keepaliveEnabled = true,
            connectedPeer = ConnectedPeerInfo("pc-2", ""),
            volumePercent = 100
        )
        assertEquals("桌面端", fallbackName?.peerDeviceName)
    }

    @Test
    fun keepaliveGateControlsRemoteSession() {
        val remoteTarget = PlaybackTarget.Remote(ConnectedPeerInfo("pc-1", "PC"))

        assertTrue(shouldUseRemoteSessionPlayer(true, remoteTarget))
        assertFalse(shouldUseRemoteSessionPlayer(false, remoteTarget))
        assertFalse(shouldUseRemoteSessionPlayer(true, PlaybackTarget.Local))
        assertFalse(shouldUseRemoteSessionPlayer(false, PlaybackTarget.Local))
    }

    @Test
    fun settingsSearchIndexContainsBackgroundKeepaliveEntry() {
        val results = SettingsSearchIndex.search("后台保持连接").entries
        assertTrue(results.any { it.title == "后台保持连接" })
    }

    @Test
    fun selfReleasedControllerIgnoresDelayedTransferAndStopCallbacks() {
        val tracker = LanLinkMediaRouteReleaseTracker()
        tracker.onControllerActivated("ctrl-1")
        tracker.markSelfReleasedController("ctrl-1")

        // 先 onTransfer 后 onStop
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-1"))
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-1"))

        // 自释放后滞后激活不应恢复旧控制器，且应保持已处理标记避免复用释放中的控制器
        tracker.onControllerActivated("ctrl-1")
        assertTrue(tracker.isControllerHandled("ctrl-1"))
        assertFalse(tracker.isControllerHandled("ctrl-fresh"))
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-1"))
    }

    @Test
    fun reconnectProtectsNewControllerFromStaleControllerReleaseAndDeduplicates() {
        val tracker = LanLinkMediaRouteReleaseTracker()
        tracker.onControllerActivated("ctrl-old")
        tracker.markSelfReleasedController("ctrl-old")
        tracker.onControllerActivated("ctrl-new")

        // 旧控制器滞后回调不应影响新控制器
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-old"))

        // 用户主动释放新控制器应切回本机，且重复回调不再触发
        assertTrue(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-new"))
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-new"))

        // 未被主动标记的过期旧控制器在存在活跃新控制器时同样不得误切
        tracker.onControllerActivated("ctrl-latest")
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-untracked-old"))
        assertTrue(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-latest"))
    }

    @Test
    fun providerSessionIdsAreUniqueAndIgnoreStaleOrDuplicateReleases() {
        val tracker = LanLinkMediaRouteReleaseTracker()
        val firstSessionId = tracker.allocateSessionId("pc-1")
        tracker.markActiveSessionSelfReleased()
        val secondSessionId = tracker.allocateSessionId("pc-1")

        assertTrue(firstSessionId != secondSessionId)
        assertTrue(firstSessionId.startsWith("${lanLinkSessionIdFor("pc-1")}_"))
        assertTrue(secondSessionId.startsWith("${lanLinkSessionIdFor("pc-1")}_"))

        // 旧会话滞后回调不得影响新会话
        assertFalse(tracker.shouldSwitchToLocalOnProviderRelease(firstSessionId))
        // 活跃会话首次手动释放触发切换，重复回调忽略
        assertTrue(tracker.shouldSwitchToLocalOnProviderRelease(secondSessionId))
        assertFalse(tracker.shouldSwitchToLocalOnProviderRelease(secondSessionId))

        // 自身主动释放后无活跃会话，对应回调忽略
        val thirdSessionId = tracker.allocateSessionId("pc-1")
        tracker.markActiveSessionSelfReleased()
        assertFalse(tracker.shouldSwitchToLocalOnProviderRelease(thirdSessionId))
    }

    @Test
    fun releaseTrackerEvictsOldIdsWhenExceedingCapacity() {
        val tracker = LanLinkMediaRouteReleaseTracker(maxTrackedIds = 2)

        tracker.markSelfReleasedController("ctrl-1")
        tracker.markSelfReleasedController("ctrl-2")
        tracker.markSelfReleasedController("ctrl-3")

        // ctrl-1 已被淘汰，ctrl-2 与 ctrl-3 仍在记录中
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-2"))
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-3"))
        assertTrue(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-1"))

        val sessionIds = (1..4).map {
            tracker.allocateSessionId("pc-1").also {
                tracker.markActiveSessionSelfReleased()
            }
        }
        sessionIds.forEach { oldId ->
            assertFalse(tracker.shouldSwitchToLocalOnProviderRelease(oldId))
        }
        val activeId = tracker.allocateSessionId("pc-1")
        assertTrue(tracker.shouldSwitchToLocalOnProviderRelease(activeId))
    }

    @Test
    fun clearActiveControllerAllowsFreshExternalReleaseWithoutLeakingPreviousActive() {
        val tracker = LanLinkMediaRouteReleaseTracker()
        tracker.onControllerActivated("ctrl-1")
        tracker.clearActiveController()

        // 清除活跃控制器后，未标记自释放的外部释放仍可生效
        assertTrue(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-2"))
        assertFalse(tracker.shouldSwitchToLocalOnControllerRelease("ctrl-2"))
    }
}
