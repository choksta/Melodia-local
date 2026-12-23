package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.platform.BorderlessFullscreenRestore
import com.lin0721.linmusic.desktop.platform.NativeWindowGesture
import com.lin0721.linmusic.desktop.platform.WindowEdge
import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import java.awt.Dialog
import java.awt.Frame
import java.awt.HeadlessException
import java.awt.Point
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.event.WindowStateListener
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "LinuxWindowEffects"
private const val HYPRLAND_REFRESH_DEBOUNCE_MS = 80L
private const val MIN_LOGICAL_SIZE = 100

private data class HyprlandCachedState(
    val maximized: Boolean = false,
    val minimized: Boolean = false
)

// 指针事件只负责标记有新位置，IPC 在专用线程上按最新指针位置执行，不阻塞界面线程也不积压
internal class CoalescedGesture(
    private val executor: Executor,
    private val step: () -> Boolean,
    private val cleanup: () -> Unit
) : NativeWindowGesture {
    private val pending = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    @Volatile
    private var healthy = true

    private val finished = AtomicBoolean(false)

    override fun update(): Boolean {
        if (!healthy) return false
        pending.set(true)
        schedule()
        return true
    }

    override fun finish() {
        if (finished.compareAndSet(false, true)) executor.execute(cleanup)
    }

    private fun schedule() {
        if (running.compareAndSet(false, true)) executor.execute(::drain)
    }

    private fun drain() {
        try {
            while (!finished.get() && pending.getAndSet(false)) {
                if (!step()) {
                    healthy = false
                    return
                }
            }
        } finally {
            running.set(false)
            if (healthy && !finished.get() && pending.get()) schedule()
        }
    }
}

// 手势期间窗口地址可能被重新匹配，no_anim 需随之转移，结束时才能还原到最新地址
private class GestureTarget(private val hypr: HyprlandIpc, initial: String) {
    @Volatile
    var address: String = initial
        private set

    fun switchTo(newAddress: String) {
        address = newAddress
        hypr.setNoAnimation(newAddress, true)
    }
}

private class InstalledWindowHook(
    val componentListener: ComponentAdapter,
    val focusListener: WindowAdapter,
    val stateListener: WindowStateListener
)

// Linux X11 / Hyprland 窗口能力：普通 X11 走 EWMH 协议，Hyprland 走原生 IPC；深浅色取自 Portal
internal class LinuxWindowEffects(
    private val portal: LinuxPortalSettings,
    private val hyprlandProvider: () -> HyprlandIpc? = { HyprlandIpc.detectOrNull() }
) : WindowEffects {

    private val lock = Any()
    private val x11: LibX11? by lazy { LibX11.loadOrNull() }
    private val xext: LibXext? by lazy { LibXext.loadOrNull() }
    private val hyprland: HyprlandIpc? by lazy { hyprlandProvider() }
    private val currentPid: Long by lazy { ProcessHandle.current().pid() }

    private var display: Pointer? = null
    private var displayAttempted = false
    private var moveResizeAtom: NativeLong = NativeLong(X11Constants.NONE)
    private var shapeSupported: Boolean? = null

    private val addressCache = WeakHashMap<Window, String>()
    private val stateCache = WeakHashMap<Window, HyprlandCachedState>()
    private val stateListeners = WeakHashMap<Window, CopyOnWriteArrayList<() -> Unit>>()
    private val installedHooks = WeakHashMap<Window, InstalledWindowHook>()
    private val pendingRefreshes = WeakHashMap<Window, ScheduledFuture<*>>()
    private val activeGestures: MutableSet<Window> = Collections.newSetFromMap(IdentityHashMap())
    private val gestureExecutor by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hyprland-window-gesture").apply { isDaemon = true }
        }
    }
    private val refreshExecutor by lazy {
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "hyprland-window-sync").apply { isDaemon = true }
        }
    }

    override val supportsClickThrough: Boolean
        get() = withDisplay { dpy ->
            val cached = shapeSupported
            if (cached != null) return@withDisplay cached
            val ext = xext ?: run {
                shapeSupported = false
                return@withDisplay false
            }
            val supported = try {
                ext.XShapeQueryExtension(dpy, IntByReference(), IntByReference())
            } catch (e: LinkageError) {
                AppLogger.w(TAG, "探测 XShape 扩展失败", e)
                false
            }
            shapeSupported = supported
            supported
        } ?: false

    override val supportsBorderlessFullscreen: Boolean = false

    override fun install(window: Window) {
        val hypr = hyprland ?: return
        synchronized(lock) {
            if (installedHooks.containsKey(window)) return
            val componentListener = object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    scheduleStateRefresh(window)
                }
            }
            val focusListener = object : WindowAdapter() {
                override fun windowGainedFocus(e: WindowEvent) {
                    scheduleStateRefresh(window)
                }
            }
            val stateListener = WindowStateListener {
                scheduleStateRefresh(window)
            }
            window.addComponentListener(componentListener)
            window.addWindowFocusListener(focusListener)
            window.addWindowStateListener(stateListener)
            installedHooks[window] = InstalledWindowHook(componentListener, focusListener, stateListener)
        }
        // 首次挂载后延迟拉取一次真实状态，待 XWayland 完成映射后再匹配窗口
        if (window.isDisplayable) {
            scheduleStateRefresh(window, hypr = hypr)
        }
    }

    override fun uninstall(window: Window) {
        val hook = synchronized(lock) {
            pendingRefreshes.remove(window)?.cancel(false)
            addressCache.remove(window)
            stateCache.remove(window)
            stateListeners.remove(window)
            activeGestures.remove(window)
            installedHooks.remove(window)
        } ?: return
        window.removeComponentListener(hook.componentListener)
        window.removeWindowFocusListener(hook.focusListener)
        window.removeWindowStateListener(hook.stateListener)
    }

    override fun applyFrame(window: Window, maximized: Boolean, borderRgb: Int) = Unit

    override fun systemBorderAccent(): Int? = portal.accentRgb()

    override fun systemAppsUseLightTheme(): Boolean = portal.appsUseLightTheme()

    override fun observeSystemTheme(onChanged: () -> Unit): () -> Unit = portal.observe(onChanged)

    override fun setClickThrough(window: Window, enabled: Boolean) {
        val xid = windowXid(window) ?: return
        val ext = xext ?: return
        withDisplay { dpy ->
            if (!isShapeSupported(dpy, ext)) return@withDisplay
            try {
                if (enabled) {
                    ext.XShapeCombineRectangles(
                        dpy,
                        NativeLong(xid),
                        X11Constants.SHAPE_INPUT,
                        0,
                        0,
                        null,
                        0,
                        X11Constants.SHAPE_SET,
                        X11Constants.UNSORTED
                    )
                } else {
                    // 传入 None 重置输入区域为整个窗口
                    ext.XShapeCombineMask(
                        dpy,
                        NativeLong(xid),
                        X11Constants.SHAPE_INPUT,
                        0,
                        0,
                        NativeLong(X11Constants.NONE),
                        X11Constants.SHAPE_SET
                    )
                }
                x11?.XFlush(dpy)
            } catch (e: LinkageError) {
                AppLogger.w(TAG, "设置鼠标穿透失败", e)
            } catch (e: RuntimeException) {
                AppLogger.w(TAG, "设置鼠标穿透失败", e)
            }
        }
    }

    override fun enterBorderlessFullscreen(window: Window): BorderlessFullscreenRestore? = null

    override fun exitBorderlessFullscreen(window: Window, restore: BorderlessFullscreenRestore) = Unit

    override fun beginSystemMove(window: Window): Boolean {
        // Hyprland 不响应 X11 _NET_WM_MOVERESIZE，返回 false 交由交互式移动接管
        if (hyprland != null) return false
        return sendMoveResize(window, X11Constants.NET_WM_MOVERESIZE_MOVE)
    }

    override fun beginSystemResize(window: Window, edge: WindowEdge): Boolean {
        if (hyprland != null) return false
        return sendMoveResize(window, edge.toMoveResizeDirection())
    }

    override fun beginInteractiveMove(window: Window): NativeWindowGesture? {
        val hypr = hyprland ?: return null
        if (!window.isDisplayable) return null
        val client = resolveClient(hypr, window) ?: return null
        val startRect = client.toRect() ?: run {
            AppLogger.w(TAG, "读取 Hyprland 窗口起始矩形失败：address=${client.address}")
            return null
        }
        val startCursor = hypr.cursorPos() ?: return null
        var lastX = startRect.x
        var lastY = startRect.y

        return startGesture(hypr, window, client.address) { target ->
            val now = hypr.cursorPos() ?: return@startGesture false
            val targetX = startRect.x + (now.x - startCursor.x)
            val targetY = startRect.y + (now.y - startCursor.y)
            if (targetX == lastX && targetY == lastY) return@startGesture true

            var moved = hypr.movePosition(target.address, targetX, targetY)
            if (!moved) {
                val refreshed = resolveClient(hypr, window, forceRefresh = true)?.address
                if (refreshed != null && refreshed != target.address) {
                    target.switchTo(refreshed)
                    moved = hypr.movePosition(target.address, targetX, targetY)
                }
            }
            if (moved) {
                lastX = targetX
                lastY = targetY
            }
            moved
        }
    }

    override fun beginInteractiveResize(window: Window, edge: WindowEdge): NativeWindowGesture? {
        val hypr = hyprland ?: return null
        if (!window.isDisplayable) return null
        val client = resolveClient(hypr, window) ?: return null
        val startRect = client.toRect() ?: run {
            AppLogger.w(TAG, "读取 Hyprland 窗口起始矩形失败：address=${client.address}")
            return null
        }
        val startCursor = hypr.cursorPos() ?: return null
        val awtMin = window.minimumSize
        val ratioX = if (window.width > 0) startRect.width.toDouble() / window.width.toDouble() else 1.0
        val ratioY = if (window.height > 0) startRect.height.toDouble() / window.height.toDouble() else 1.0
        val computedMinW = (awtMin.width * ratioX).roundToInt().coerceAtLeast(MIN_LOGICAL_SIZE)
        val computedMinH = (awtMin.height * ratioY).roundToInt().coerceAtLeast(MIN_LOGICAL_SIZE)
        val minWidth = min(startRect.width, computedMinW)
        val minHeight = min(startRect.height, computedMinH)
        var lastRect = startRect

        // Hyprland window.resize 以窗口中心为锚点，尺寸变化后须重写左上角以固定对侧边
        fun applyResize(address: String, target: HyprlandRect, sizeChanged: Boolean, posChanged: Boolean): Boolean {
            if (sizeChanged && !hypr.resize(address, target.width, target.height)) return false
            if ((sizeChanged || posChanged) && !hypr.movePosition(address, target.x, target.y)) return false
            return true
        }

        return startGesture(hypr, window, client.address) { gestureTarget ->
            val now = hypr.cursorPos() ?: return@startGesture false
            val target = HyprlandProtocol.computeResizedRect(
                start = startRect,
                minWidth = minWidth,
                minHeight = minHeight,
                edge = edge,
                dx = now.x - startCursor.x,
                dy = now.y - startCursor.y
            )
            if (target == lastRect) return@startGesture true

            val sizeChanged = target.width != lastRect.width || target.height != lastRect.height
            val posChanged = target.x != lastRect.x || target.y != lastRect.y
            var applied = applyResize(gestureTarget.address, target, sizeChanged, posChanged)
            if (!applied) {
                val refreshed = resolveClient(hypr, window, forceRefresh = true)?.address
                if (refreshed != null && refreshed != gestureTarget.address) {
                    gestureTarget.switchTo(refreshed)
                    applied = applyResize(gestureTarget.address, target, sizeChanged, posChanged)
                }
            }
            if (applied) lastRect = target
            applied
        }
    }

    // 拖动期间临时关闭该窗口的 Hyprland 动画，否则逐次定位会各自滑向目标而明显拖尾
    private fun startGesture(
        hypr: HyprlandIpc,
        window: Window,
        address: String,
        step: (GestureTarget) -> Boolean
    ): NativeWindowGesture {
        synchronized(lock) { activeGestures.add(window) }
        val target = GestureTarget(hypr, address)
        gestureExecutor.execute { hypr.setNoAnimation(address, true) }
        return CoalescedGesture(gestureExecutor, { step(target) }) {
            hypr.setNoAnimation(target.address, false)
            synchronized(lock) { activeGestures.remove(window) }
        }
    }

    override fun minimize(window: Window): Boolean {
        val hypr = hyprland ?: return false
        if (!window.isDisplayable) return false
        val ok = dispatchWithWindowAddress(hypr, window) { address ->
            hypr.moveToMinimizedWorkspace(address)
        }
        if (ok) {
            updateWindowState(window) { prev -> prev.copy(minimized = true) }
        }
        return ok
    }

    override fun restoreWindow(window: Window): Boolean {
        val hypr = hyprland ?: return false
        if (!window.isDisplayable) return false
        val client = resolveClient(hypr, window) ?: return false
        if (client.isSpecialWorkspace) {
            val targetWorkspace = hypr.currentTargetWorkspaceId() ?: run {
                AppLogger.w(TAG, "读取 Hyprland 当前工作区失败，无法恢复窗口：address=${client.address}")
                return false
            }
            if (!hypr.moveToWorkspace(client.address, targetWorkspace, follow = false)) return false
        }
        if (!hypr.focus(client.address)) return false
        updateWindowState(window) { HyprlandCachedState(maximized = client.isMaximized, minimized = false) }
        return true
    }

    override fun toggleMaximize(window: Window): Boolean {
        val hypr = hyprland ?: return false
        if (!window.isDisplayable) return false
        val client = resolveClient(hypr, window) ?: return false
        val targetMaximized = !client.isMaximized
        if (!hypr.setMaximized(client.address, targetMaximized)) return false
        updateWindowState(window) { HyprlandCachedState(maximized = targetMaximized, minimized = client.isSpecialWorkspace) }
        return true
    }

    override fun setMaximized(window: Window, maximized: Boolean): Boolean {
        val hypr = hyprland ?: return false
        if (!window.isDisplayable) return false
        val client = resolveClient(hypr, window) ?: return false
        if (client.isMaximized == maximized) {
            updateWindowState(window) { HyprlandCachedState(maximized = maximized, minimized = client.isSpecialWorkspace) }
            return true
        }
        if (!hypr.setMaximized(client.address, maximized)) return false
        updateWindowState(window) { HyprlandCachedState(maximized = maximized, minimized = client.isSpecialWorkspace) }
        return true
    }

    override fun isWindowMaximized(window: Window): Boolean? {
        if (hyprland == null) return null
        return synchronized(lock) { stateCache[window]?.maximized }
    }

    override fun isWindowMinimized(window: Window): Boolean? {
        if (hyprland == null) return null
        return synchronized(lock) { stateCache[window]?.minimized }
    }

    override fun observeWindowState(window: Window, onChanged: () -> Unit): () -> Unit {
        if (hyprland == null) return {}
        val list = synchronized(lock) {
            stateListeners.getOrPut(window) { CopyOnWriteArrayList() }
        }
        list.add(onChanged)
        return {
            synchronized(lock) {
                stateListeners[window]?.remove(onChanged)
            }
        }
    }

    override fun cursorPhysicalPosition(): Point? = withDisplay { dpy ->
        val lib = x11 ?: return@withDisplay null
        queryPointer(lib, dpy)
    }

    private fun resolveClient(hypr: HyprlandIpc, window: Window, forceRefresh: Boolean = false): HyprlandClient? {
        val clients = hypr.clients() ?: return null
        val cached = if (forceRefresh) null else synchronized(lock) { addressCache[window] }
        if (cached != null) {
            val matched = clients.firstOrNull {
                HyprlandProtocol.normalizeAddress(it.address) == cached && it.pid == currentPid
            }
            if (matched != null) return matched
        }
        val title = awtWindowTitle(window)
        val expectedW = window.width.takeIf { it > 0 }
        val expectedH = window.height.takeIf { it > 0 }
        val resolved = HyprlandProtocol.matchClientForWindow(clients, currentPid, title, expectedW, expectedH)
        val norm = resolved?.address?.let(HyprlandProtocol::normalizeAddress)
        synchronized(lock) {
            if (norm != null) {
                addressCache[window] = norm
            } else {
                addressCache.remove(window)
            }
        }
        if (resolved == null) {
            AppLogger.w(TAG, "未在 Hyprland clients 中匹配到窗口：pid=$currentPid, title=$title")
        }
        return resolved
    }

    private fun dispatchWithWindowAddress(hypr: HyprlandIpc, window: Window, action: (String) -> Boolean): Boolean {
        val firstAddress = synchronized(lock) { addressCache[window] }
            ?: resolveClient(hypr, window)?.address
            ?: return false
        if (action(firstAddress)) return true
        val refreshed = resolveClient(hypr, window, forceRefresh = true)?.address ?: return false
        if (refreshed == firstAddress) return false
        return action(refreshed)
    }

    private fun scheduleStateRefresh(
        window: Window,
        hypr: HyprlandIpc? = hyprland
    ) {
        val targetHypr = hypr ?: return
        synchronized(lock) {
            if (activeGestures.contains(window)) return
            pendingRefreshes.remove(window)?.cancel(false)
            pendingRefreshes[window] = refreshExecutor.schedule(
                { refreshWindowStateFromHyprland(targetHypr, window) },
                HYPRLAND_REFRESH_DEBOUNCE_MS,
                TimeUnit.MILLISECONDS
            )
        }
    }

    private fun refreshWindowStateFromHyprland(hypr: HyprlandIpc, window: Window) {
        if (!window.isDisplayable) return
        val inGesture = synchronized(lock) { activeGestures.contains(window) }
        if (inGesture) return
        val client = resolveClient(hypr, window) ?: return
        updateWindowState(window) { HyprlandCachedState(maximized = client.isMaximized, minimized = client.isSpecialWorkspace) }
    }

    private fun updateWindowState(window: Window, transform: (HyprlandCachedState) -> HyprlandCachedState) {
        val listeners = synchronized(lock) {
            val prev = stateCache[window] ?: HyprlandCachedState()
            val next = transform(prev)
            val hadEntry = stateCache.containsKey(window)
            stateCache[window] = next
            if (hadEntry && prev == next) null else stateListeners[window]?.toList()
        } ?: return
        if (listeners.isEmpty()) return
        val notify = { listeners.forEach { it.invoke() } }
        if (SwingUtilities.isEventDispatchThread()) {
            notify()
        } else {
            SwingUtilities.invokeLater(notify)
        }
    }

    private fun awtWindowTitle(window: Window): String? = when (window) {
        is Frame -> window.title
        is Dialog -> window.title
        else -> null
    }?.takeIf { it.isNotBlank() }

    private fun sendMoveResize(window: Window, direction: Long): Boolean {
        val xid = windowXid(window) ?: return false
        return withDisplay { dpy ->
            val lib = x11 ?: return@withDisplay false
            val atom = resolveMoveResizeAtom(lib, dpy) ?: return@withDisplay false
            val cursor = queryPointer(lib, dpy) ?: return@withDisplay false
            val root = lib.XDefaultRootWindow(dpy)
            val event = XClientMessageEvent().apply {
                type = X11Constants.CLIENT_MESSAGE
                this.display = dpy
                this.window = NativeLong(xid)
                message_type = atom
                format = 32
                data0 = NativeLong(cursor.x.toLong())
                data1 = NativeLong(cursor.y.toLong())
                data2 = NativeLong(direction)
                data3 = NativeLong(1L)
                data4 = NativeLong(1L)
            }
            try {
                // 先释放 AWT 的指针抓取，否则窗口管理器不会接管移动/缩放
                lib.XUngrabPointer(dpy, NativeLong(X11Constants.CURRENT_TIME))
                val mask = NativeLong(X11Constants.SUBSTRUCTURE_REDIRECT_MASK or X11Constants.SUBSTRUCTURE_NOTIFY_MASK)
                val sent = lib.XSendEvent(dpy, root, false, mask, event) != 0
                lib.XFlush(dpy)
                sent
            } catch (e: LinkageError) {
                AppLogger.w(TAG, "发送 _NET_WM_MOVERESIZE 失败", e)
                false
            } catch (e: RuntimeException) {
                AppLogger.w(TAG, "发送 _NET_WM_MOVERESIZE 失败", e)
                false
            }
        } ?: false
    }

    private fun queryPointer(lib: LibX11, dpy: Pointer): Point? = try {
        val root = lib.XDefaultRootWindow(dpy)
        val rootX = IntByReference()
        val rootY = IntByReference()
        val ok = lib.XQueryPointer(
            dpy,
            root,
            NativeLongByReference(),
            NativeLongByReference(),
            rootX,
            rootY,
            IntByReference(),
            IntByReference(),
            IntByReference()
        )
        if (ok) Point(rootX.value, rootY.value) else null
    } catch (e: LinkageError) {
        AppLogger.w(TAG, "读取光标位置失败", e)
        null
    } catch (e: RuntimeException) {
        AppLogger.w(TAG, "读取光标位置失败", e)
        null
    }

    private fun resolveMoveResizeAtom(lib: LibX11, dpy: Pointer): NativeLong? {
        if (moveResizeAtom.toLong() != X11Constants.NONE) return moveResizeAtom
        val atom = lib.XInternAtom(dpy, "_NET_WM_MOVERESIZE", false)
        if (atom.toLong() == X11Constants.NONE) return null
        moveResizeAtom = atom
        return atom
    }

    private fun isShapeSupported(dpy: Pointer, ext: LibXext): Boolean {
        shapeSupported?.let { return it }
        val supported = try {
            ext.XShapeQueryExtension(dpy, IntByReference(), IntByReference())
        } catch (e: LinkageError) {
            AppLogger.w(TAG, "探测 XShape 扩展失败", e)
            false
        }
        shapeSupported = supported
        return supported
    }

    private fun <T> withDisplay(block: (Pointer) -> T): T? = synchronized(lock) {
        val lib = x11 ?: return null
        if (!displayAttempted) {
            displayAttempted = true
            display = try {
                lib.XOpenDisplay(null)
            } catch (e: LinkageError) {
                AppLogger.w(TAG, "打开 X11 Display 失败", e)
                null
            } catch (e: RuntimeException) {
                AppLogger.w(TAG, "打开 X11 Display 失败", e)
                null
            }
            if (display == null) {
                AppLogger.w(TAG, "当前环境无可用 X11 Display，窗口原生增强已禁用")
            }
        }
        val dpy = display ?: return null
        block(dpy)
    }

    // 通过 JNA 内置 JAWT 获取 XID，无需开放 sun.awt.X11
    private fun windowXid(window: Window): Long? {
        if (!window.isDisplayable) return null
        return try {
            Native.getWindowID(window).takeIf { it != 0L }
        } catch (e: HeadlessException) {
            AppLogger.w(TAG, "获取窗口 XID 失败", e)
            null
        } catch (e: LinkageError) {
            AppLogger.w(TAG, "获取窗口 XID 失败", e)
            null
        } catch (e: RuntimeException) {
            AppLogger.w(TAG, "获取窗口 XID 失败", e)
            null
        }
    }

    private fun WindowEdge.toMoveResizeDirection(): Long = when (this) {
        WindowEdge.Left -> X11Constants.NET_WM_MOVERESIZE_SIZE_LEFT
        WindowEdge.Right -> X11Constants.NET_WM_MOVERESIZE_SIZE_RIGHT
        WindowEdge.Top -> X11Constants.NET_WM_MOVERESIZE_SIZE_TOP
        WindowEdge.Bottom -> X11Constants.NET_WM_MOVERESIZE_SIZE_BOTTOM
        WindowEdge.TopLeft -> X11Constants.NET_WM_MOVERESIZE_SIZE_TOPLEFT
        WindowEdge.TopRight -> X11Constants.NET_WM_MOVERESIZE_SIZE_TOPRIGHT
        WindowEdge.BottomLeft -> X11Constants.NET_WM_MOVERESIZE_SIZE_BOTTOMLEFT
        WindowEdge.BottomRight -> X11Constants.NET_WM_MOVERESIZE_SIZE_BOTTOMRIGHT
    }
}
