package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.platform.WindowEdge
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val TAG = "HyprlandIpc"
private const val SOCKET_BUFFER_BYTES = 8192
private const val SOCKET_TIMEOUT_MS = 500L
private const val SPECIAL_MINIMIZED_WORKSPACE = "special:minimized"

@Serializable
internal data class HyprlandWorkspaceRef(
    val id: Int = 0,
    val name: String = ""
)

@Serializable
internal data class HyprlandClient(
    val address: String = "",
    val at: List<Int> = emptyList(),
    val size: List<Int> = emptyList(),
    val workspace: HyprlandWorkspaceRef? = null,
    val title: String = "",
    val initialTitle: String = "",
    val pid: Long = -1L,
    val fullscreen: Int = 0
) {
    val x: Int? get() = at.getOrNull(0)
    val y: Int? get() = at.getOrNull(1)
    val width: Int? get() = size.getOrNull(0)
    val height: Int? get() = size.getOrNull(1)
    val workspaceName: String get() = workspace?.name.orEmpty()
    val workspaceId: Int? get() = workspace?.id
    val isSpecialWorkspace: Boolean get() = workspaceName.startsWith("special:")
    val isMaximized: Boolean get() = fullscreen == 1

    fun toRect(): HyprlandRect? {
        val rx = x ?: return null
        val ry = y ?: return null
        val rw = width?.takeIf { it > 0 } ?: return null
        val rh = height?.takeIf { it > 0 } ?: return null
        return HyprlandRect(rx, ry, rw, rh)
    }
}

@Serializable
internal data class HyprlandMonitor(
    val focused: Boolean = false,
    val activeWorkspace: HyprlandWorkspaceRef? = null
)

@Serializable
internal data class HyprlandWorkspace(
    val id: Int = 0,
    val name: String = ""
)

@Serializable
internal data class HyprlandPoint(
    val x: Int = 0,
    val y: Int = 0
)

internal data class HyprlandRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

internal fun interface HyprlandSocketTransport {
    fun request(command: String): String?
}

internal class UnixDomainHyprlandTransport(private val socketPath: Path) : HyprlandSocketTransport {

    // 请求常在界面线程发起，读写统一带截止时间，Hyprland 卡住时超时返回 null 走兜底
    override fun request(command: String): String? = try {
        val address = UnixDomainSocketAddress.of(socketPath)
        SocketChannel.open(address).use { channel ->
            channel.configureBlocking(false)
            Selector.open().use { selector ->
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SOCKET_TIMEOUT_MS)
                val key = channel.register(selector, SelectionKey.OP_WRITE)
                val payload = ByteBuffer.wrap(command.toByteArray(Charsets.UTF_8))
                while (payload.hasRemaining()) {
                    awaitReady(selector, deadline)
                    channel.write(payload)
                }
                // 半关闭写端以通知 Hyprland 命令结束并等待响应
                channel.shutdownOutput()
                key.interestOps(SelectionKey.OP_READ)
                val out = ByteArrayOutputStream()
                val buffer = ByteBuffer.allocate(SOCKET_BUFFER_BYTES)
                while (true) {
                    awaitReady(selector, deadline)
                    buffer.clear()
                    val read = channel.read(buffer)
                    if (read < 0) break
                    out.write(buffer.array(), 0, read)
                }
                out.toString(Charsets.UTF_8)
            }
        }
    } catch (e: IOException) {
        AppLogger.w(TAG, "Hyprland Socket 通信失败：$command", e)
        null
    } catch (e: RuntimeException) {
        AppLogger.w(TAG, "Hyprland Socket 通信异常：$command", e)
        null
    }

    private fun awaitReady(selector: Selector, deadlineNanos: Long) {
        while (true) {
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
            if (remainingMs <= 0) throw SocketTimeoutException("Hyprland Socket 响应超时")
            selector.select(remainingMs)
            val ready = selector.selectedKeys().isNotEmpty()
            selector.selectedKeys().clear()
            if (ready) return
        }
    }
}

internal object HyprlandProtocol {

    private val addressRegex = Regex("^0x[0-9a-fA-F]+$")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun resolveSocketPath(
        env: (String) -> String? = System::getenv,
        exists: (Path) -> Boolean = { Files.exists(it) }
    ): Path? {
        val signature = env("HYPRLAND_INSTANCE_SIGNATURE")?.trim().orEmpty()
        if (signature.isEmpty() || '/' in signature || '\\' in signature || ".." in signature) return null
        val runtimeDir = env("XDG_RUNTIME_DIR")?.trim().orEmpty()
        if (runtimeDir.isEmpty()) return null
        val path = Path.of(runtimeDir, "hypr", signature, ".socket.sock")
        return path.takeIf(exists)
    }

    fun normalizeAddress(address: String): String? {
        val raw = address.trim().removePrefix("address:")
        return raw.takeIf { addressRegex.matches(it) }
    }

    fun buildMovePositionCommand(address: String, x: Int, y: Int): String? {
        val norm = normalizeAddress(address) ?: return null
        return "dispatch hl.dsp.window.move({ x = $x, y = $y, window = 'address:$norm' })"
    }

    fun buildMoveWorkspaceCommand(address: String, workspaceId: Int, follow: Boolean = false): String? {
        val norm = normalizeAddress(address) ?: return null
        return "dispatch hl.dsp.window.move({ workspace = $workspaceId, follow = $follow, window = 'address:$norm' })"
    }

    fun buildMoveWorkspaceCommand(address: String, workspaceName: String, follow: Boolean = false): String? {
        val norm = normalizeAddress(address) ?: return null
        val escaped = escapeLuaSingleQuoted(workspaceName) ?: return null
        return "dispatch hl.dsp.window.move({ workspace = '$escaped', follow = $follow, window = 'address:$norm' })"
    }

    fun buildResizeCommand(address: String, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val norm = normalizeAddress(address) ?: return null
        return "dispatch hl.dsp.window.resize({ x = $width, y = $height, window = 'address:$norm' })"
    }

    fun buildFullscreenStateCommand(address: String, internal: Int, client: Int): String? {
        val norm = normalizeAddress(address) ?: return null
        return "dispatch hl.dsp.window.fullscreen_state({ internal = $internal, client = $client, window = 'address:$norm' })"
    }

    fun buildNoAnimationCommand(address: String, enabled: Boolean): String? {
        val norm = normalizeAddress(address) ?: return null
        val value = if (enabled) "1" else "unset"
        return "dispatch hl.dsp.window.set_prop({ prop = 'no_anim', value = '$value', window = 'address:$norm' })"
    }

    fun buildFocusCommand(address: String): String? {
        val norm = normalizeAddress(address) ?: return null
        return "dispatch hl.dsp.focus({ window = 'address:$norm' })"
    }

    fun isDispatchSuccess(response: String?): Boolean = response?.trim() == "ok"

    fun parseClients(raw: String): List<HyprlandClient>? = decode(raw, "clients")

    fun parseMonitors(raw: String): List<HyprlandMonitor>? = decode(raw, "monitors")

    fun parseActiveWorkspace(raw: String): HyprlandWorkspace? = decode(raw, "activeworkspace")

    fun parseCursorPos(raw: String): HyprlandPoint? = decode(raw, "cursorpos")

    private inline fun <reified T> decode(raw: String, what: String): T? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            json.decodeFromString<T>(trimmed)
        } catch (e: SerializationException) {
            AppLogger.w(TAG, "解析 Hyprland $what JSON 失败", e)
            null
        } catch (e: IllegalArgumentException) {
            AppLogger.w(TAG, "解析 Hyprland $what JSON 失败", e)
            null
        }
    }

    // 避免同进程多窗口误匹配：先按标题/初始标题锁定，仅无标题且唯一时放宽
    fun matchClientForWindow(
        clients: List<HyprlandClient>,
        pid: Long,
        windowTitle: String?,
        expectedWidth: Int?,
        expectedHeight: Int?
    ): HyprlandClient? {
        if (pid <= 0L) return null
        val samePid = clients.filter { it.pid == pid && normalizeAddress(it.address) != null }
        if (samePid.isEmpty()) return null

        val targetTitle = windowTitle?.takeIf { it.isNotBlank() }
        if (targetTitle != null) {
            val byTitle = samePid.filter { it.title == targetTitle }
            if (byTitle.isNotEmpty()) return pickClosestSize(byTitle, expectedWidth, expectedHeight)

            val byInitialTitle = samePid.filter { it.initialTitle == targetTitle }
            if (byInitialTitle.isNotEmpty()) return pickClosestSize(byInitialTitle, expectedWidth, expectedHeight)

            val single = samePid.singleOrNull()
            return if (single != null && single.title.isBlank() && single.initialTitle.isBlank()) single else null
        }

        return pickClosestSize(samePid, expectedWidth, expectedHeight)
    }

    fun computeResizedRect(
        start: HyprlandRect,
        minWidth: Int,
        minHeight: Int,
        edge: WindowEdge,
        dx: Int,
        dy: Int
    ): HyprlandRect {
        val boundMinW = minWidth.coerceAtLeast(1)
        val boundMinH = minHeight.coerceAtLeast(1)
        var x = start.x
        var y = start.y
        var w = start.width
        var h = start.height
        if (edge.hasRight()) w = (start.width + dx).coerceAtLeast(boundMinW)
        if (edge.hasBottom()) h = (start.height + dy).coerceAtLeast(boundMinH)
        if (edge.hasLeft()) {
            w = (start.width - dx).coerceAtLeast(boundMinW)
            x = start.x + start.width - w
        }
        if (edge.hasTop()) {
            h = (start.height - dy).coerceAtLeast(boundMinH)
            y = start.y + start.height - h
        }
        return HyprlandRect(x, y, w, h)
    }

    private fun pickClosestSize(
        candidates: List<HyprlandClient>,
        expectedWidth: Int?,
        expectedHeight: Int?
    ): HyprlandClient? {
        if (candidates.size <= 1 || expectedWidth == null || expectedHeight == null) {
            return candidates.firstOrNull()
        }
        return candidates.minByOrNull { client ->
            val cw = client.width ?: return@minByOrNull Long.MAX_VALUE
            val ch = client.height ?: return@minByOrNull Long.MAX_VALUE
            abs(cw.toLong() - expectedWidth.toLong()) + abs(ch.toLong() - expectedHeight.toLong())
        }
    }

    private fun escapeLuaSingleQuoted(value: String): String? {
        if (value.isBlank()) return null
        if (value.any { it == '\n' || it == '\r' || it == '\u0000' }) return null
        return buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '\'' -> append("\\'")
                    else -> append(ch)
                }
            }
        }
    }

    private fun WindowEdge.hasLeft(): Boolean =
        this == WindowEdge.Left || this == WindowEdge.TopLeft || this == WindowEdge.BottomLeft

    private fun WindowEdge.hasRight(): Boolean =
        this == WindowEdge.Right || this == WindowEdge.TopRight || this == WindowEdge.BottomRight

    private fun WindowEdge.hasTop(): Boolean =
        this == WindowEdge.Top || this == WindowEdge.TopLeft || this == WindowEdge.TopRight

    private fun WindowEdge.hasBottom(): Boolean =
        this == WindowEdge.Bottom || this == WindowEdge.BottomLeft || this == WindowEdge.BottomRight
}

internal class HyprlandIpc(private val transport: HyprlandSocketTransport) {

    fun clients(): List<HyprlandClient>? {
        val raw = transport.request("j/clients") ?: return null
        return HyprlandProtocol.parseClients(raw)
    }

    fun monitors(): List<HyprlandMonitor>? {
        val raw = transport.request("j/monitors") ?: return null
        return HyprlandProtocol.parseMonitors(raw)
    }

    fun activeWorkspace(): HyprlandWorkspace? {
        val raw = transport.request("j/activeworkspace") ?: return null
        return HyprlandProtocol.parseActiveWorkspace(raw)
    }

    fun cursorPos(): HyprlandPoint? {
        val raw = transport.request("j/cursorpos") ?: return null
        return HyprlandProtocol.parseCursorPos(raw)
    }

    fun currentTargetWorkspaceId(): Int? {
        val focusedMonitorWs = monitors()
            ?.firstOrNull { it.focused }
            ?.activeWorkspace
            ?.id
            ?.takeIf { it > 0 }
        if (focusedMonitorWs != null) return focusedMonitorWs
        return activeWorkspace()?.id?.takeIf { it > 0 }
    }

    fun movePosition(address: String, x: Int, y: Int): Boolean =
        dispatch(HyprlandProtocol.buildMovePositionCommand(address, x, y))

    fun resize(address: String, width: Int, height: Int): Boolean =
        dispatch(HyprlandProtocol.buildResizeCommand(address, width, height))

    fun setMaximized(address: String, maximized: Boolean): Boolean {
        val mode = if (maximized) 1 else 0
        return dispatch(HyprlandProtocol.buildFullscreenStateCommand(address, mode, mode))
    }

    fun moveToMinimizedWorkspace(address: String): Boolean =
        dispatch(HyprlandProtocol.buildMoveWorkspaceCommand(address, SPECIAL_MINIMIZED_WORKSPACE, follow = false))

    fun moveToWorkspace(address: String, workspaceId: Int, follow: Boolean = false): Boolean =
        dispatch(HyprlandProtocol.buildMoveWorkspaceCommand(address, workspaceId, follow = follow))

    fun setNoAnimation(address: String, enabled: Boolean): Boolean =
        dispatch(HyprlandProtocol.buildNoAnimationCommand(address, enabled))

    fun focus(address: String): Boolean =
        dispatch(HyprlandProtocol.buildFocusCommand(address))

    private fun dispatch(command: String?): Boolean {
        if (command == null) {
            AppLogger.w(TAG, "构造 Hyprland dispatch 命令失败")
            return false
        }
        val response = transport.request(command)
        if (!HyprlandProtocol.isDispatchSuccess(response)) {
            AppLogger.w(TAG, "Hyprland dispatch 失败：cmd=$command, resp=${response?.trim()}")
            return false
        }
        return true
    }

    companion object {
        fun detectOrNull(): HyprlandIpc? {
            val socketPath = HyprlandProtocol.resolveSocketPath() ?: return null
            return HyprlandIpc(UnixDomainHyprlandTransport(socketPath))
        }
    }
}
