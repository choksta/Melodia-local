package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.AppEnvironment
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.app.DesktopPaths
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.HeadlessException
import java.awt.Window
import java.io.File

private const val TAG = "TransparencyRisk"
private const val NVIDIA_VERSION_PATH = "/proc/driver/nvidia/version"
private const val GLX_VENDOR_ENV = "__GLX_VENDOR_LIBRARY_NAME"
private const val GLX_VENDOR_MESA = "mesa"
private const val OPENGL_API = "OPENGL"
private const val TRANSPARENT_MARKER = "transparent_window.marker"
// gradle run 被 IDE 直接结束时不会走退出流程，与安装版分开记录
private const val DEBUG_TRANSPARENT_MARKER = "transparent_window_debug.marker"

internal fun isTransparentWindowHighRisk(
    osName: String = System.getProperty("os.name").orEmpty(),
    effectiveApi: String,
    env: (String) -> String? = System::getenv,
    fileExists: (String) -> Boolean = { path -> runCatching { File(path).exists() }.getOrDefault(false) }
): Boolean {
    if (!osName.startsWith("Linux", ignoreCase = true)) return false
    if (!effectiveApi.trim().equals(OPENGL_API, ignoreCase = true)) return false
    if (!isWaylandSession(env)) return false
    if (env(GLX_VENDOR_ENV)?.trim().equals(GLX_VENDOR_MESA, ignoreCase = true)) return false
    return runCatching { fileExists(NVIDIA_VERSION_PATH) }
        .onFailure { AppLogger.w(TAG, "检测 NVIDIA 驱动状态失败", it) }
        .getOrDefault(false)
}

internal fun shouldUseTransparentWindow(isHighRisk: Boolean, forceTransparent: Boolean): Boolean =
    !isHighRisk || forceTransparent

// NVIDIA + XWayland + OpenGL 下透明窗口可能卡在首帧 swapBuffers，靠残留标记在下次启动自动关闭强制透明
internal class TransparentWindowMarker(private val marker: File) {
    private val pendingWindows = mutableSetOf<Any>()

    @Synchronized
    fun hasStale(): Boolean = runCatching { marker.isFile }
        .onFailure { AppLogger.w(TAG, "读取透明窗口标记失败", it) }
        .getOrDefault(false)

    @Synchronized
    fun markOpening(token: Any) {
        pendingWindows += token
        runCatching {
            marker.parentFile?.mkdirs()
            marker.writeText(System.currentTimeMillis().toString())
        }.onFailure { AppLogger.w(TAG, "写入透明窗口标记失败", it) }
    }

    @Synchronized
    fun completeWindow(token: Any) {
        if (!pendingWindows.remove(token)) return
        if (pendingWindows.isEmpty()) {
            deleteMarker()
        }
    }

    @Synchronized
    fun clearAll() {
        pendingWindows.clear()
        deleteMarker()
    }

    private fun deleteMarker() {
        runCatching {
            if (marker.exists()) marker.delete()
        }.onFailure { AppLogger.w(TAG, "删除透明窗口标记失败", it) }
    }

    fun consumeAutoDisable(
        isHighRisk: Boolean,
        forceTransparent: Boolean,
        persistDisable: () -> Unit
    ): Boolean {
        val hadStale = hasStale()
        if (!hadStale) return false
        clearAll()
        if (!isHighRisk || !forceTransparent) return false
        AppLogger.w(TAG, "检测到上次透明窗口未完成首帧，自动关闭强制透明")
        runCatching(persistDisable)
            .onFailure { AppLogger.w(TAG, "保存关闭强制透明设置失败", it) }
        return true
    }
}

object TransparencyRiskGuard {
    @Volatile
    var isHighRisk: Boolean = false
        private set

    fun initialize(effectiveApi: String, osName: String) {
        isHighRisk = isTransparentWindowHighRisk(osName = osName, effectiveApi = effectiveApi)
        AppLogger.i(TAG, "透明窗口风险检测：highRisk=$isHighRisk, api=$effectiveApi")
    }

    fun shouldUseTransparent(forceTransparent: Boolean): Boolean =
        shouldUseTransparentWindow(isHighRisk, forceTransparent)
}

object TransparentWindowGuard {
    private val marker by lazy {
        val name = if (AppEnvironment.isDebug) DEBUG_TRANSPARENT_MARKER else TRANSPARENT_MARKER
        TransparentWindowMarker(File(DesktopPaths.dataDir, name))
    }

    fun consumeAutoDisable(forceTransparent: Boolean, persistDisable: () -> Unit): Boolean =
        marker.consumeAutoDisable(
            isHighRisk = TransparencyRiskGuard.isHighRisk,
            forceTransparent = forceTransparent,
            persistDisable = persistDisable
        )

    fun hasStale(): Boolean = marker.hasStale()

    fun markOpening(token: Any) = marker.markOpening(token)

    fun completeWindow(token: Any) = marker.completeWindow(token)

    fun clearAll() = marker.clearAll()
}

// 卡住时 Compose 帧照常推进，Hyprland 也已写入 WM_STATE；只有真正映射后窗口才会进入 _NET_CLIENT_LIST
object X11WindowMapProbe {
    private const val SUCCESS = 0
    private const val ANY_PROPERTY_TYPE = 0L
    private const val MAX_CLIENTS = 4096L

    private val lock = Any()
    private val x11: LibX11? by lazy { LibX11.loadOrNull() }
    private var display: Pointer? = null
    private var displayAttempted = false
    private var clientListAtom: NativeLong? = null

    fun windowXid(window: Window): Long? {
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

    // 返回 null 表示无法探测
    fun isManaged(xid: Long): Boolean? = synchronized(lock) {
        val lib = x11 ?: return null
        val dpy = openDisplay(lib) ?: return null
        val atom = clientListAtom ?: lib.XInternAtom(dpy, "_NET_CLIENT_LIST", false).also { clientListAtom = it }
        val actualType = NativeLongByReference()
        val actualFormat = IntByReference()
        val itemCount = NativeLongByReference()
        val prop = PointerByReference()
        try {
            val status = lib.XGetWindowProperty(
                dpy, lib.XDefaultRootWindow(dpy), atom, NativeLong(0), NativeLong(MAX_CLIENTS), false,
                NativeLong(ANY_PROPERTY_TYPE), actualType, actualFormat, itemCount, NativeLongByReference(), prop
            )
            val data = prop.value
            try {
                when {
                    status != SUCCESS || actualType.value.toLong() == 0L -> null
                    actualFormat.value != 32 || data == null -> null
                    // format 32 的属性在客户端内存中按 C long 存放
                    else -> (0 until itemCount.value.toInt()).any { i ->
                        data.getNativeLong(i.toLong() * Native.LONG_SIZE).toLong() == xid
                    }
                }
            } finally {
                data?.let(lib::XFree)
            }
        } catch (e: LinkageError) {
            AppLogger.w(TAG, "读取 _NET_CLIENT_LIST 失败", e)
            null
        } catch (e: RuntimeException) {
            AppLogger.w(TAG, "读取 _NET_CLIENT_LIST 失败", e)
            null
        }
    }

    private fun openDisplay(lib: LibX11): Pointer? {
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
        }
        return display
    }
}
