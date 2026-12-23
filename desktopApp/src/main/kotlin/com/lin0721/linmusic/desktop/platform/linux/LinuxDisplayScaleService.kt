package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.platform.DisplayScaleService
import java.awt.Toolkit
import java.awt.Window
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "LinuxDisplayScale"
private const val REFRESH_DEBOUNCE_MS = 120L

private data class MonitorSnapshot(
    val monitors: List<WaylandMonitor> = emptyList(),
    val forceZeroScaling: Boolean? = null
)

internal class LinuxDisplayScaleService(
    private val env: (String) -> String? = System::getenv,
    private val isXToolkit: () -> Boolean = ::isAwtXToolkit,
    private val providers: List<LinuxMonitorProvider> = listOf(
        HyprlandMonitorProvider(env),
        SwayMonitorProvider(env),
        MutterMonitorProvider()
    )
) : DisplayScaleService {

    private val enabled: Boolean =
        (isWaylandSession(env) || env("XDG_SESSION_TYPE").equals("wayland", ignoreCase = true)) && isXToolkit()

    private val started = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    private var snapshot = MonitorSnapshot()

    @Volatile
    private var activeProvider: LinuxMonitorProvider? = null

    @Volatile
    private var stopWatching: (() -> Unit)? = null

    @Volatile
    private var pendingRefresh: ScheduledFuture<*>? = null

    private val scheduler by lazy {
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "linux-display-scale").apply { isDaemon = true }
        }
    }

    override fun compensationFor(window: Window): Float {
        if (!enabled) return 1f
        ensureStarted()
        val current = snapshot
        if (current.monitors.isEmpty()) return 1f
        return runCatching {
            val gc = window.graphicsConfiguration ?: return@runCatching 1f
            val bounds = gc.bounds
            val xScreen = MonitorRect(bounds.x, bounds.y, bounds.width, bounds.height)
            val awtScale = gc.defaultTransform?.scaleX?.toFloat() ?: 1f
            val center = if (window.width > 0 && window.height > 0) {
                (window.x + window.width / 2) to (window.y + window.height / 2)
            } else {
                null
            }
            computeDisplayScaleCompensation(
                xScreen = xScreen,
                awtScale = awtScale,
                monitors = current.monitors,
                forceZeroScaling = current.forceZeroScaling,
                windowCenter = center
            )
        }.onFailure {
            AppLogger.w(TAG, "计算窗口缩放补偿失败", it)
        }.getOrDefault(1f)
    }

    override fun observe(onChanged: () -> Unit): () -> Unit {
        if (!enabled) return {}
        ensureStarted()
        listeners.add(onChanged)
        return { listeners.remove(onChanged) }
    }

    private fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        scheduler.execute {
            runCatching {
                val provider = providers.firstOrNull { candidate ->
                    runCatching { candidate.isAvailable() }.getOrDefault(false)
                }
                if (provider == null) {
                    AppLogger.d(TAG, "未检测到受支持的 Wayland 合成器，保持 1.0 缩放")
                    return@runCatching
                }
                activeProvider = provider
                refreshNow(provider)
                stopWatching = provider.startWatching { scheduleRefresh() }
            }.onFailure {
                AppLogger.w(TAG, "初始化显示器缩放监听失败", it)
            }
        }
    }

    private fun scheduleRefresh() {
        val provider = activeProvider ?: return
        pendingRefresh?.cancel(false)
        pendingRefresh = runCatching {
            scheduler.schedule({ refreshNow(provider) }, REFRESH_DEBOUNCE_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun refreshNow(provider: LinuxMonitorProvider) {
        val monitors = runCatching { provider.queryMonitors() }.getOrNull() ?: return
        val forceZero = runCatching { provider.forceZeroScaling() }.getOrNull()
        val next = MonitorSnapshot(monitors = monitors, forceZeroScaling = forceZero)
        if (next == snapshot) return
        snapshot = next
        listeners.forEach { listener ->
            runCatching { listener() }
        }
    }
}

private fun isAwtXToolkit(): Boolean =
    runCatching { Toolkit.getDefaultToolkit().javaClass.name == "sun.awt.X11.XToolkit" }.getOrDefault(false)
