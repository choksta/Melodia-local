package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.desktop.platform.WindowEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class HyprlandIpcTest {

    @Test
    fun `解析有效Hyprland环境与Socket路径`() {
        val expected = Path.of("/run/user/1000/hypr/sig_abc/.socket.sock")
        val resolved = HyprlandProtocol.resolveSocketPath(
            env = { key ->
                when (key) {
                    "HYPRLAND_INSTANCE_SIGNATURE" -> "sig_abc"
                    "XDG_RUNTIME_DIR" -> "/run/user/1000"
                    else -> null
                }
            },
            exists = { it == expected }
        )
        assertEquals(expected, resolved)
    }

    @Test
    fun `缺失环境变量或非法签名或Socket不存在时返回null`() {
        assertNull(
            HyprlandProtocol.resolveSocketPath(
                env = { if (it == "XDG_RUNTIME_DIR") "/run/user/1000" else null },
                exists = { true }
            )
        )
        assertNull(
            HyprlandProtocol.resolveSocketPath(
                env = { key ->
                    when (key) {
                        "HYPRLAND_INSTANCE_SIGNATURE" -> "../escape"
                        "XDG_RUNTIME_DIR" -> "/run/user/1000"
                        else -> null
                    }
                },
                exists = { true }
            )
        )
        assertNull(
            HyprlandProtocol.resolveSocketPath(
                env = { key ->
                    when (key) {
                        "HYPRLAND_INSTANCE_SIGNATURE" -> "sig_abc"
                        "XDG_RUNTIME_DIR" -> "/run/user/1000"
                        else -> null
                    }
                },
                exists = { false }
            )
        )
    }

    @Test
    fun `正确拼装各Lua调度命令并校验地址与参数`() {
        assertEquals("0x55ba1fa358b0", HyprlandProtocol.normalizeAddress("address:0x55ba1fa358b0"))
        assertEquals("0x55ba1fa358b0", HyprlandProtocol.normalizeAddress(" 0x55ba1fa358b0 "))
        assertNull(HyprlandProtocol.normalizeAddress("0x123'; os.execute('x')"))
        assertNull(HyprlandProtocol.normalizeAddress(""))

        assertEquals(
            "dispatch hl.dsp.window.move({ x = 150, y = 120, window = 'address:0xabc' })",
            HyprlandProtocol.buildMovePositionCommand("0xabc", 150, 120)
        )
        assertEquals(
            "dispatch hl.dsp.window.move({ workspace = 3, follow = false, window = 'address:0xabc' })",
            HyprlandProtocol.buildMoveWorkspaceCommand("address:0xabc", 3, follow = false)
        )
        assertEquals(
            "dispatch hl.dsp.window.move({ workspace = 'special:minimized', follow = false, window = 'address:0xabc' })",
            HyprlandProtocol.buildMoveWorkspaceCommand("0xabc", "special:minimized", follow = false)
        )
        assertEquals(
            "dispatch hl.dsp.window.move({ workspace = 'sp\\'name', follow = true, window = 'address:0xabc' })",
            HyprlandProtocol.buildMoveWorkspaceCommand("0xabc", "sp'name", follow = true)
        )
        assertNull(HyprlandProtocol.buildMoveWorkspaceCommand("0xabc", "bad\nname", follow = false))

        assertEquals(
            "dispatch hl.dsp.window.resize({ x = 1000, y = 700, window = 'address:0xabc' })",
            HyprlandProtocol.buildResizeCommand("0xabc", 1000, 700)
        )
        assertNull(HyprlandProtocol.buildResizeCommand("0xabc", 0, 700))

        assertEquals(
            "dispatch hl.dsp.window.fullscreen_state({ internal = 1, client = 1, window = 'address:0xabc' })",
            HyprlandProtocol.buildFullscreenStateCommand("0xabc", 1, 1)
        )
        assertEquals(
            "dispatch hl.dsp.window.set_prop({ prop = 'no_anim', value = '1', window = 'address:0xabc' })",
            HyprlandProtocol.buildNoAnimationCommand("0xabc", true)
        )
        assertEquals(
            "dispatch hl.dsp.window.set_prop({ prop = 'no_anim', value = 'unset', window = 'address:0xabc' })",
            HyprlandProtocol.buildNoAnimationCommand("0xabc", false)
        )
        assertNull(HyprlandProtocol.buildNoAnimationCommand("bad address", true))
        assertEquals(
            "dispatch hl.dsp.focus({ window = 'address:0xabc' })",
            HyprlandProtocol.buildFocusCommand("0xabc")
        )

        assertTrue(HyprlandProtocol.isDispatchSuccess("ok\n"))
        assertFalse(HyprlandProtocol.isDispatchSuccess("error: invalid"))
        assertFalse(HyprlandProtocol.isDispatchSuccess(null))
    }

    @Test
    fun `解析clients与monitors与cursorpos及容错`() {
        val clientsJson = """
            [
              {
                "address": "0x55ba1fa358b0",
                "mapped": true,
                "at": [446, 209],
                "size": [1100, 734],
                "workspace": { "id": 1, "name": "1", "extra": 123 },
                "title": "Melodia",
                "initialTitle": "Melodia",
                "pid": 1235015,
                "fullscreen": 1,
                "unknownField": "ignored"
              },
              {
                "address": "0x55ba1f0e5350",
                "workspace": { "name": "special:minimized" },
                "pid": 1235015
              }
            ]
        """.trimIndent()
        val clients = HyprlandProtocol.parseClients(clientsJson)
        assertNotNull(clients)
        assertEquals(2, clients!!.size)
        assertTrue(clients[0].isMaximized)
        assertFalse(clients[0].isSpecialWorkspace)
        assertEquals(HyprlandRect(446, 209, 1100, 734), clients[0].toRect())
        assertTrue(clients[1].isSpecialWorkspace)
        assertNull(clients[1].toRect())

        val monitorsJson = """
            [
              { "id": 0, "name": "HDMI-A-1", "scale": 1, "focused": false, "activeWorkspace": { "id": 3, "name": "3" } },
              { "id": 1, "name": "eDP-1", "scale": 1.25, "focused": true, "activeWorkspace": { "id": 11, "name": "11" } }
            ]
        """.trimIndent()
        val monitors = HyprlandProtocol.parseMonitors(monitorsJson)
        assertEquals(2, monitors?.size)
        assertEquals(11, monitors?.first { it.focused }?.activeWorkspace?.id)

        val cursor = HyprlandProtocol.parseCursorPos("""{"x": 2050, "y": 420}""")
        assertEquals(HyprlandPoint(2050, 420), cursor)

        assertNull(HyprlandProtocol.parseClients(""))
        assertNull(HyprlandProtocol.parseClients("{not-an-array"))
        assertNull(HyprlandProtocol.parseCursorPos("invalid"))
    }

    @Test
    fun `按PID与标题精确区分同进程多窗口`() {
        val clients = listOf(
            HyprlandClient(
                address = "0x1001",
                pid = 9999L,
                title = "Melodia",
                initialTitle = "Melodia",
                size = listOf(1280, 800)
            ),
            HyprlandClient(
                address = "0x2001",
                pid = 1001L,
                title = "Melodia",
                initialTitle = "Melodia",
                size = listOf(1280, 800)
            ),
            HyprlandClient(
                address = "0x2002",
                pid = 1001L,
                title = "Melodia 迷你播放器",
                initialTitle = "Melodia 迷你播放器",
                size = listOf(360, 72)
            ),
            HyprlandClient(
                address = "0x2003",
                pid = 1001L,
                title = "Melodia 桌面歌词",
                initialTitle = "Melodia 桌面歌词",
                size = listOf(600, 96)
            )
        )

        assertEquals(
            "0x2001",
            HyprlandProtocol.matchClientForWindow(clients, 1001L, "Melodia", 1280, 800)?.address
        )
        assertEquals(
            "0x2002",
            HyprlandProtocol.matchClientForWindow(clients, 1001L, "Melodia 迷你播放器", 360, 72)?.address
        )
        assertEquals(
            "0x2003",
            HyprlandProtocol.matchClientForWindow(clients, 1001L, "Melodia 桌面歌词", 600, 96)?.address
        )
        // 未映射新窗时，不能把同进程已有其他标题的窗口误判为目标窗口
        assertNull(HyprlandProtocol.matchClientForWindow(clients, 1001L, "未知新窗口", 400, 300))
    }

    @Test
    fun `计算边框缩放矩形保持对侧锚点并限制最小尺寸`() {
        val start = HyprlandRect(x = 300, y = 200, width = 1000, height = 700)

        assertEquals(
            HyprlandRect(x = 350, y = 200, width = 950, height = 700),
            HyprlandProtocol.computeResizedRect(start, 400, 300, WindowEdge.Left, dx = 50, dy = 40)
        )
        // 向右拖拽超过最小宽度限制时，左边缘应停在保持最小宽度的位置
        assertEquals(
            HyprlandRect(x = 900, y = 200, width = 400, height = 700),
            HyprlandProtocol.computeResizedRect(start, 400, 300, WindowEdge.Left, dx = 800, dy = 0)
        )
        assertEquals(
            HyprlandRect(x = 300, y = 240, width = 1100, height = 660),
            HyprlandProtocol.computeResizedRect(start, 400, 300, WindowEdge.TopRight, dx = 100, dy = 40)
        )
        assertEquals(
            HyprlandRect(x = 300, y = 200, width = 1080, height = 750),
            HyprlandProtocol.computeResizedRect(start, 400, 300, WindowEdge.BottomRight, dx = 80, dy = 50)
        )
    }

    @Test
    fun `高层IPC辅助方法与失败兜底`() {
        val commands = mutableListOf<String>()
        val ipc = HyprlandIpc { cmd ->
            commands += cmd
            when {
                cmd == "j/monitors" -> """
                    [{"id":0,"focused":false,"activeWorkspace":{"id":3,"name":"3"}},
                     {"id":1,"focused":true,"activeWorkspace":{"id":11,"name":"11"}}]
                """.trimIndent()
                cmd.startsWith("dispatch hl.dsp.window.move") -> "ok\n"
                cmd.startsWith("dispatch hl.dsp.focus") -> "warning: window not found\n"
                else -> null
            }
        }

        assertEquals(11, ipc.currentTargetWorkspaceId())
        assertTrue(ipc.moveToMinimizedWorkspace("0xabc"))
        assertFalse(ipc.focus("0xabc"))
        assertTrue(commands.any { it.contains("workspace = 'special:minimized'") && it.contains("follow = false") })
    }

    @Test
    fun `UnixDomainHyprlandTransport可完成真实Unix域Socket请求与响应`() {
        val dir = Files.createTempDirectory("hypr-ipc-test")
        val sockPath = dir.resolve(".socket.sock")
        try {
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
                server.bind(UnixDomainSocketAddress.of(sockPath))
                val serverThread = thread(isDaemon = true) {
                    server.accept().use { client ->
                        val req = ByteArrayOutputStream()
                        val buf = ByteBuffer.allocate(256)
                        while (true) {
                            buf.clear()
                            val n = client.read(buf)
                            if (n <= 0) break
                            req.write(buf.array(), 0, n)
                        }
                        val response = if (req.toString(Charsets.UTF_8) == "j/cursorpos") {
                            """{"x":123,"y":456}"""
                        } else {
                            "error: unexpected"
                        }
                        client.write(ByteBuffer.wrap(response.toByteArray(Charsets.UTF_8)))
                    }
                }
                val transport = UnixDomainHyprlandTransport(sockPath)
                val ipc = HyprlandIpc(transport)
                assertEquals(HyprlandPoint(123, 456), ipc.cursorPos())
                serverThread.join(2_000L)
            }
        } finally {
            Files.deleteIfExists(sockPath)
            Files.deleteIfExists(dir)
        }
    }

    @Test
    fun `Hyprland不响应时请求超时返回null`() {
        val dir = Files.createTempDirectory("hypr-ipc-timeout")
        val sockPath = dir.resolve(".socket.sock")
        val release = CountDownLatch(1)
        try {
            ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
                server.bind(UnixDomainSocketAddress.of(sockPath))
                val serverThread = thread(isDaemon = true) {
                    server.accept().use { client ->
                        val buf = ByteBuffer.allocate(256)
                        while (client.read(buf) > 0) buf.clear()
                        release.await(5, TimeUnit.SECONDS)
                    }
                }
                val startNanos = System.nanoTime()
                assertNull(UnixDomainHyprlandTransport(sockPath).request("j/cursorpos"))
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                assertTrue("应在超时后及时返回：${elapsedMs}ms", elapsedMs in 400L..3_000L)
                release.countDown()
                serverThread.join(2_000L)
            }
        } finally {
            release.countDown()
            Files.deleteIfExists(sockPath)
            Files.deleteIfExists(dir)
        }
    }
}
