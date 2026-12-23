package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.io.BufferedReader
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "LinuxMonitorProvider"
private const val RECONNECT_INITIAL_MS = 500L
private const val RECONNECT_MAX_MS = 15_000L

internal const val I3_IPC_SUBSCRIBE = 2
internal const val I3_IPC_GET_OUTPUTS = 3
private val I3_IPC_MAGIC = "i3-ipc".toByteArray(StandardCharsets.US_ASCII)
private const val I3_IPC_HEADER_SIZE = 14
private const val MAX_I3_IPC_PAYLOAD_BYTES = 16 * 1024 * 1024

private val HYPRLAND_MONITOR_EVENTS = setOf(
    "monitoradded",
    "monitoraddedv2",
    "monitorremoved",
    "monitorremovedv2",
    "configreloaded"
)

private val monitorJson = Json { ignoreUnknownKeys = true }

internal interface LinuxMonitorProvider {
    val name: String
    fun isAvailable(): Boolean
    fun queryMonitors(): List<WaylandMonitor>?
    fun forceZeroScaling(): Boolean? = null
    fun startWatching(onChanged: () -> Unit): () -> Unit
}

internal fun parseHyprlandMonitorsJson(raw: String): List<WaylandMonitor>? =
    runCatching {
        val array = monitorJson.parseToJsonElement(raw).jsonArray
        array.mapNotNull { element ->
            val obj = element.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val width = obj["width"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val height = obj["height"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            WaylandMonitor(
                name = name,
                logicalX = obj["x"]?.jsonPrimitive?.intOrNull ?: 0,
                logicalY = obj["y"]?.jsonPrimitive?.intOrNull ?: 0,
                physicalWidth = width,
                physicalHeight = height,
                scale = obj["scale"]?.jsonPrimitive?.floatOrNull ?: 1f,
                transform = obj["transform"]?.jsonPrimitive?.intOrNull ?: 0,
                disabled = obj["disabled"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }
    }.onFailure {
        AppLogger.w(TAG, "解析 Hyprland 显示器 JSON 失败", it)
    }.getOrNull()

internal fun parseHyprlandForceZeroScaling(raw: String): Boolean? =
    runCatching {
        val obj = monitorJson.parseToJsonElement(raw).jsonObject
        val intValue = obj["int"]?.jsonPrimitive?.intOrNull
        if (intValue != null) return@runCatching intValue != 0
        obj["bool"]?.jsonPrimitive?.booleanOrNull
    }.getOrNull()

internal fun parseSwayOutputsJson(raw: String): List<WaylandMonitor>? =
    runCatching {
        val array = monitorJson.parseToJsonElement(raw).jsonArray
        array.mapNotNull { element ->
            val obj = element.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val active = obj["active"]?.jsonPrimitive?.booleanOrNull ?: true
            val scale = obj["scale"]?.jsonPrimitive?.floatOrNull ?: 1f
            val transform = parseSwayTransform(obj["transform"]?.jsonPrimitive?.content)
            val rect = obj["rect"] as? JsonObject
            val logicalX = rect?.get("x")?.jsonPrimitive?.intOrNull ?: 0
            val logicalY = rect?.get("y")?.jsonPrimitive?.intOrNull ?: 0
            val currentMode = obj["current_mode"] as? JsonObject
            val physicalWidth = currentMode?.get("width")?.jsonPrimitive?.intOrNull
                ?: ((rect?.get("width")?.jsonPrimitive?.intOrNull ?: 0) * scale).toInt()
            val physicalHeight = currentMode?.get("height")?.jsonPrimitive?.intOrNull
                ?: ((rect?.get("height")?.jsonPrimitive?.intOrNull ?: 0) * scale).toInt()
            WaylandMonitor(
                name = name,
                logicalX = logicalX,
                logicalY = logicalY,
                physicalWidth = physicalWidth,
                physicalHeight = physicalHeight,
                scale = scale,
                transform = transform,
                disabled = !active
            )
        }
    }.onFailure {
        AppLogger.w(TAG, "解析 Sway outputs JSON 失败", it)
    }.getOrNull()

private fun parseSwayTransform(raw: String?): Int = when (raw?.lowercase()) {
    "normal" -> 0
    "90" -> 1
    "180" -> 2
    "270" -> 3
    "flipped" -> 4
    "flipped-90" -> 5
    "flipped-180" -> 6
    "flipped-270" -> 7
    else -> 0
}

internal data class I3IpcPacket(val type: Int, val payload: String)

internal fun encodeI3IpcPacket(type: Int, payload: String = ""): ByteArray {
    val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
    val buffer = ByteBuffer.allocate(I3_IPC_HEADER_SIZE + payloadBytes.size).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put(I3_IPC_MAGIC)
    buffer.putInt(payloadBytes.size)
    buffer.putInt(type)
    buffer.put(payloadBytes)
    return buffer.array()
}

internal fun readI3IpcPacket(input: InputStream): I3IpcPacket {
    val header = readExactBytes(input, I3_IPC_HEADER_SIZE)
    for (i in I3_IPC_MAGIC.indices) {
        if (header[i] != I3_IPC_MAGIC[i]) {
            throw IllegalStateException("无效的 i3-ipc 协议头")
        }
    }
    val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    buffer.position(I3_IPC_MAGIC.size)
    val length = buffer.int
    val type = buffer.int
    if (length < 0 || length > MAX_I3_IPC_PAYLOAD_BYTES) {
        throw IllegalStateException("i3-ipc 载荷长度异常: $length")
    }
    val payloadBytes = readExactBytes(input, length)
    return I3IpcPacket(type = type, payload = String(payloadBytes, StandardCharsets.UTF_8))
}

private fun readExactBytes(input: InputStream, count: Int): ByteArray {
    val result = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = input.read(result, offset, count - offset)
        if (read < 0) throw EOFException("socket 连接提前结束")
        offset += read
    }
    return result
}

private fun writeFully(channel: SocketChannel, bytes: ByteArray) {
    val buffer = ByteBuffer.wrap(bytes)
    while (buffer.hasRemaining()) {
        channel.write(buffer)
    }
}

internal class HyprlandMonitorProvider(
    private val env: (String) -> String? = System::getenv
) : LinuxMonitorProvider {

    override val name: String = "Hyprland"

    private fun socketPath(): Path? = HyprlandProtocol.resolveSocketPath(env)

    override fun isAvailable(): Boolean = socketPath() != null

    override fun queryMonitors(): List<WaylandMonitor>? {
        val raw = request("j/monitors") ?: return null
        return parseHyprlandMonitorsJson(raw)
    }

    override fun forceZeroScaling(): Boolean? {
        val raw = request("j/getoption xwayland:force_zero_scaling") ?: return null
        return parseHyprlandForceZeroScaling(raw)
    }

    override fun startWatching(onChanged: () -> Unit): () -> Unit {
        val eventSocket = socketPath()?.resolveSibling(".socket2.sock") ?: return {}
        val stopped = AtomicBoolean(false)
        val activeChannel = AtomicReference<SocketChannel?>(null)

        val thread = Thread({
            var backoffMs = RECONNECT_INITIAL_MS
            while (!stopped.get()) {
                try {
                    SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                        activeChannel.set(channel)
                        channel.connect(UnixDomainSocketAddress.of(eventSocket))
                        backoffMs = RECONNECT_INITIAL_MS
                        BufferedReader(InputStreamReader(Channels.newInputStream(channel), StandardCharsets.UTF_8)).use { reader ->
                            while (!stopped.get()) {
                                val line = reader.readLine() ?: break
                                val eventName = line.substringBefore(">>")
                                if (eventName in HYPRLAND_MONITOR_EVENTS) {
                                    runCatching { onChanged() }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!stopped.get()) {
                        AppLogger.w(TAG, "Hyprland socket2 监听中断，${backoffMs}ms 后重连", e)
                    }
                } finally {
                    activeChannel.set(null)
                }
                if (stopped.get()) break
                runCatching { Thread.sleep(backoffMs) }
                backoffMs = (backoffMs * 2).coerceAtMost(RECONNECT_MAX_MS)
            }
        }, "hyprland-monitor-watch").apply { isDaemon = true }
        thread.start()

        return {
            if (stopped.compareAndSet(false, true)) {
                runCatching { activeChannel.get()?.close() }
                thread.interrupt()
            }
        }
    }

    private fun request(command: String): String? {
        val path = socketPath() ?: return null
        return UnixDomainHyprlandTransport(path).request(command)
    }
}

internal class SwayMonitorProvider(
    private val env: (String) -> String? = System::getenv
) : LinuxMonitorProvider {

    override val name: String = "Sway"

    private fun socketPath(): Path? {
        val raw = env("SWAYSOCK")?.takeIf { it.isNotBlank() } ?: return null
        return Path.of(raw)
    }

    override fun isAvailable(): Boolean {
        val path = socketPath() ?: return false
        return Files.exists(path)
    }

    override fun queryMonitors(): List<WaylandMonitor>? {
        val path = socketPath() ?: return null
        val response = runCatching {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                channel.connect(UnixDomainSocketAddress.of(path))
                writeFully(channel, encodeI3IpcPacket(I3_IPC_GET_OUTPUTS))
                readI3IpcPacket(Channels.newInputStream(channel)).payload
            }
        }.onFailure {
            AppLogger.w(TAG, "Sway GET_OUTPUTS 请求失败", it)
        }.getOrNull() ?: return null
        return parseSwayOutputsJson(response)
    }

    override fun startWatching(onChanged: () -> Unit): () -> Unit {
        val path = socketPath() ?: return {}
        val stopped = AtomicBoolean(false)
        val activeChannel = AtomicReference<SocketChannel?>(null)

        val thread = Thread({
            var backoffMs = RECONNECT_INITIAL_MS
            while (!stopped.get()) {
                try {
                    SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                        activeChannel.set(channel)
                        channel.connect(UnixDomainSocketAddress.of(path))
                        writeFully(channel, encodeI3IpcPacket(I3_IPC_SUBSCRIBE, """["output"]"""))
                        val input = Channels.newInputStream(channel)
                        // 首包为订阅结果，后续才是事件流
                        readI3IpcPacket(input)
                        backoffMs = RECONNECT_INITIAL_MS
                        while (!stopped.get()) {
                            readI3IpcPacket(input)
                            runCatching { onChanged() }
                        }
                    }
                } catch (e: Exception) {
                    if (!stopped.get()) {
                        AppLogger.w(TAG, "Sway IPC 监听中断，${backoffMs}ms 后重连", e)
                    }
                } finally {
                    activeChannel.set(null)
                }
                if (stopped.get()) break
                runCatching { Thread.sleep(backoffMs) }
                backoffMs = (backoffMs * 2).coerceAtMost(RECONNECT_MAX_MS)
            }
        }, "sway-monitor-watch").apply { isDaemon = true }
        thread.start()

        return {
            if (stopped.compareAndSet(false, true)) {
                runCatching { activeChannel.get()?.close() }
                thread.interrupt()
            }
        }
    }
}

internal const val MUTTER_DISPLAY_CONFIG_BUS = "org.gnome.Mutter.DisplayConfig"
internal const val MUTTER_DISPLAY_CONFIG_PATH = "/org/gnome/Mutter/DisplayConfig"

internal class MutterDisplayState(
    @field:Position(0) val serial: UInt32,
    @field:Position(1) val monitors: List<Any>,
    @field:Position(2) val logicalMonitors: List<Any>,
    @field:Position(3) val properties: Map<String, Variant<*>>
) : Tuple()

@DBusInterfaceName("org.gnome.Mutter.DisplayConfig")
internal interface MutterDisplayConfigInterface : DBusInterface {
    fun GetCurrentState(): MutterDisplayState

    class MonitorsChanged(path: String) : DBusSignal(path)
}

internal class MutterMonitorProvider : LinuxMonitorProvider {

    override val name: String = "Mutter"

    override fun isAvailable(): Boolean {
        val conn = openConnection() ?: return false
        return try {
            hasSessionBusName(conn, MUTTER_DISPLAY_CONFIG_BUS)
        } finally {
            runCatching { conn.close() }
        }
    }

    override fun queryMonitors(): List<WaylandMonitor>? {
        val conn = openConnection() ?: return null
        return try {
            val remote = conn.getRemoteObject(
                MUTTER_DISPLAY_CONFIG_BUS,
                MUTTER_DISPLAY_CONFIG_PATH,
                MutterDisplayConfigInterface::class.java
            )
            parseMutterDisplayState(remote.GetCurrentState())
        } catch (e: Exception) {
            AppLogger.w(TAG, "调用 Mutter GetCurrentState 失败", e)
            null
        } finally {
            runCatching { conn.close() }
        }
    }

    override fun startWatching(onChanged: () -> Unit): () -> Unit {
        val conn = openConnection() ?: return {}
        val handler = DBusSigHandler<MutterDisplayConfigInterface.MonitorsChanged> {
            runCatching { onChanged() }
        }
        val registered = runCatching {
            conn.addSigHandler(MutterDisplayConfigInterface.MonitorsChanged::class.java, handler)
        }.onFailure {
            AppLogger.w(TAG, "订阅 Mutter MonitorsChanged 失败", it)
        }.isSuccess
        if (!registered) {
            runCatching { conn.close() }
            return {}
        }
        val closed = AtomicBoolean(false)
        return {
            if (closed.compareAndSet(false, true)) {
                runCatching {
                    conn.removeSigHandler(MutterDisplayConfigInterface.MonitorsChanged::class.java, handler)
                }
                runCatching { conn.close() }
            }
        }
    }

    private fun openConnection(): DBusConnection? =
        runCatching { DBusConnectionBuilder.forSessionBus().build() }.getOrNull()
}

private fun parseMutterDisplayState(state: MutterDisplayState): List<WaylandMonitor> {
    val currentModes = mutableMapOf<String, Pair<Int, Int>>()
    for (rawMonitor in state.monitors) {
        val fields = extractTupleElements(rawMonitor) ?: continue
        if (fields.size < 2) continue
        val spec = extractTupleElements(fields[0]) ?: continue
        val connector = spec.getOrNull(0) as? String ?: continue
        val modes = fields[1] as? List<*> ?: continue
        for (rawMode in modes) {
            val modeFields = extractTupleElements(rawMode) ?: continue
            if (modeFields.size < 7) continue
            val props = modeFields[6] as? Map<*, *> ?: continue
            val isCurrent = (unwrapVariant(props["is-current"]) as? Boolean) == true
            if (isCurrent) {
                val width = (modeFields[1] as? Number)?.toInt() ?: continue
                val height = (modeFields[2] as? Number)?.toInt() ?: continue
                currentModes[connector] = width to height
                break
            }
        }
    }

    val result = mutableListOf<WaylandMonitor>()
    for (rawLogical in state.logicalMonitors) {
        val fields = extractTupleElements(rawLogical) ?: continue
        if (fields.size < 6) continue
        val logicalX = (fields[0] as? Number)?.toInt() ?: 0
        val logicalY = (fields[1] as? Number)?.toInt() ?: 0
        val scale = (fields[2] as? Number)?.toFloat() ?: 1f
        val transform = (fields[3] as? Number)?.toInt() ?: 0
        val linkedMonitors = fields[5] as? List<*> ?: continue
        val firstConnector = linkedMonitors.firstNotNullOfOrNull { item ->
            extractTupleElements(item)?.getOrNull(0) as? String
        } ?: continue
        val (width, height) = currentModes[firstConnector] ?: continue
        result.add(
            WaylandMonitor(
                name = firstConnector,
                logicalX = logicalX,
                logicalY = logicalY,
                physicalWidth = width,
                physicalHeight = height,
                scale = scale,
                transform = transform,
                disabled = false
            )
        )
    }
    return result
}

// dbus-java 对未显式声明子类的 Struct 仍返回 Object[]
private fun extractTupleElements(value: Any?): List<Any?>? = when (value) {
    is Array<*> -> value.toList()
    is Tuple -> value.getParameters()?.toList()
    else -> null
}
