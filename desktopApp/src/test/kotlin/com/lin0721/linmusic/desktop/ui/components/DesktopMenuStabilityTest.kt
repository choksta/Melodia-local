package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WINDOW_WIDTH = 900
private const val WINDOW_HEIGHT = 700
private const val ITEM_HEIGHT = 34
private const val SUB_ITEMS = 8

@OptIn(ExperimentalComposeUiApi::class)
class DesktopMenuStabilityTest {

    // 指针从下方停在触发条目的下边缘，二级菜单应保持展开且主菜单不动
    private fun assertStable(anchorX: Int, anchorY: Int, itemsBelow: Int) {
        val tops = HashMap<String, Offset>()
        lateinit var menu: MenuScope
        fun track(name: String) = Modifier.onGloballyPositioned { tops[name] = it.positionInWindow() }
        val scene = ImageComposeScene(WINDOW_WIDTH, WINDOW_HEIGHT, Density(1f)) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(anchorX.dp, anchorY.dp).size(120.dp, 60.dp)) {
                    DesktopMenu(expanded = true, onDismiss = {}, offset = DpOffset(40.dp, (-20).dp)) {
                        menu = this
                        SubMenuItem("sub", track("sub")) {
                            repeat(SUB_ITEMS) { SimpleMenuItem("q$it", {}, track("q$it")) }
                        }
                        repeat(itemsBelow) { MenuItem("item$it", {}) }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun frame() {
                time += 16_000_000L
                scene.render(time)
            }
            repeat(15) { frame() }
            val origin = tops.getValue("sub")
            val x = origin.x + 60
            val restY = origin.y + ITEM_HEIGHT - 1.5f
            scene.sendPointerEvent(PointerEventType.Enter, Offset(x, restY + ITEM_HEIGHT))
            frame()
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, restY))
            repeat(3) { frame() }
            repeat(60) {
                frame()
                assertTrue("二级菜单在第 $it 帧收起", menu.activeSub != null)
                assertEquals("主菜单在第 $it 帧移动", origin, tops.getValue("sub"))
            }
            assertTrue(tops.getValue("q0").y >= 0f)
            assertTrue(tops.getValue("q${SUB_ITEMS - 1}").y + ITEM_HEIGHT <= WINDOW_HEIGHT)

            scene.sendPointerEvent(PointerEventType.Move, Offset(x, restY + ITEM_HEIGHT))
            repeat(15) { frame() }
            assertEquals(null, menu.shownSub)
            assertEquals(origin, tops.getValue("sub"))
        } finally {
            scene.close()
        }
    }

    @Test
    fun `二级菜单展开时主菜单不移动`() {
        for (anchorX in listOf(50, 445, 760)) {
            for (anchorY in listOf(100, 400, 600)) {
                for (itemsBelow in listOf(1, 5, 9)) assertStable(anchorX, anchorY, itemsBelow)
            }
        }
    }

    @Test
    fun `鼠标移入二级菜单保持展开，移出后延迟收起`() {
        val tops = HashMap<String, Offset>()
        lateinit var menu: MenuScope
        fun track(name: String) = Modifier.onGloballyPositioned { tops[name] = it.positionInWindow() }
        val scene = ImageComposeScene(WINDOW_WIDTH, WINDOW_HEIGHT, Density(1f)) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(120.dp, 120.dp).size(120.dp, 60.dp)) {
                    DesktopMenu(expanded = true, onDismiss = {}, offset = DpOffset(40.dp, (-20).dp)) {
                        menu = this
                        SubMenuItem("sub", track("sub")) {
                            repeat(4) { SimpleMenuItem("q$it", {}, track("q$it")) }
                        }
                        MenuItem("other", {})
                    }
                }
            }
        }
        try {
            var time = 0L
            fun frame() {
                time += 16_000_000L
                scene.render(time)
            }
            fun waitAndRender(waitMs: Long) {
                repeat(3) { frame() }
                Thread.sleep(waitMs)
                repeat(15) { frame() }
            }
            repeat(15) { frame() }
            val subPos = tops.getValue("sub")
            scene.sendPointerEvent(PointerEventType.Enter, Offset(10f, 10f))
            frame()
            scene.sendPointerEvent(PointerEventType.Move, Offset(subPos.x + 40f, subPos.y + 10f))
            repeat(10) { frame() }
            assertNotNull("悬停触发项后应展开二级菜单", menu.activeSub)

            // 移入二级菜单面板，超过关闭延迟仍应保持展开
            val subItemPos = tops.getValue("q0")
            scene.sendPointerEvent(PointerEventType.Move, Offset(subItemPos.x + 40f, subItemPos.y + 10f))
            waitAndRender(SUB_HOVER_CLOSE_DELAY_MS + 100L)
            assertNotNull("鼠标停留在二级菜单内不应收起", menu.activeSub)

            // 移出到外部空白区域后，延迟内回到二级菜单应取消收起
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            repeat(2) { frame() }
            Thread.sleep(40L)
            frame()
            assertNotNull("宽限延迟内二级菜单不应提前收起", menu.activeSub)
            scene.sendPointerEvent(PointerEventType.Move, Offset(subItemPos.x + 40f, subItemPos.y + 10f))
            waitAndRender(SUB_HOVER_CLOSE_DELAY_MS + 100L)
            assertNotNull("宽限期内移回二级菜单应保持展开", menu.activeSub)

            // 再次移出到外部空白区域并超过延迟，二级菜单应收起消失
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            waitAndRender(SUB_HOVER_CLOSE_DELAY_MS + 100L)
            assertNull("鼠标移出超过延迟后 activeSub 应清空", menu.activeSub)
            assertNull("收起动画结束后 shownSub 应清空", menu.shownSub)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `二级菜单内输入框聚焦时鼠标移出保持展开，失焦后收起`() {
        val tops = HashMap<String, Offset>()
        lateinit var menu: MenuScope
        lateinit var focusManager: FocusManager
        val inputFocus = FocusRequester()
        var dismissed = false
        fun track(name: String) = Modifier.onGloballyPositioned { tops[name] = it.positionInWindow() }
        val scene = ImageComposeScene(WINDOW_WIDTH, WINDOW_HEIGHT, Density(1f)) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(120.dp, 120.dp).size(120.dp, 60.dp)) {
                    DesktopMenu(expanded = true, onDismiss = { dismissed = true }, offset = DpOffset(40.dp, (-20).dp)) {
                        menu = this
                        SubMenuItem("collect", track("collect")) {
                            focusManager = LocalFocusManager.current
                            BasicTextField(
                                state = rememberTextFieldState(),
                                modifier = Modifier.focusRequester(inputFocus)
                            )
                            SimpleMenuItem("playlist", {})
                        }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun frame() {
                time += 16_000_000L
                scene.render(time)
            }
            fun waitAndRender(waitMs: Long) {
                repeat(3) { frame() }
                Thread.sleep(waitMs)
                repeat(15) { frame() }
            }
            repeat(15) { frame() }
            val subPos = tops.getValue("collect")
            scene.sendPointerEvent(PointerEventType.Enter, Offset(10f, 10f))
            frame()
            scene.sendPointerEvent(PointerEventType.Move, Offset(subPos.x + 40f, subPos.y + 10f))
            repeat(10) { frame() }
            assertNotNull(menu.activeSub)

            // 聚焦二级菜单内输入框后移走鼠标，一二级菜单都应保持展开
            inputFocus.requestFocus()
            repeat(5) { frame() }
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertNotNull("输入框聚焦时鼠标移走不应收起二级菜单", menu.activeSub)
            assertFalse("输入框聚焦时鼠标移走不应关闭一级菜单", dismissed)

            // 失焦后鼠标仍在外部，等待延迟一二级菜单均应收起关闭
            focusManager.clearFocus()
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertNull("输入框失焦且鼠标在外部时应收起二级菜单", menu.activeSub)
            assertNull(menu.shownSub)
            assertTrue("输入框失焦且鼠标在外部超过延迟后应关闭一级菜单", dismissed)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `一级菜单未移入不自动关闭，移入再移出后延迟关闭`() {
        val tops = HashMap<String, Offset>()
        var dismissed = false
        fun track(name: String) = Modifier.onGloballyPositioned { tops[name] = it.positionInWindow() }
        val scene = ImageComposeScene(WINDOW_WIDTH, WINDOW_HEIGHT, Density(1f)) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(120.dp, 120.dp).size(120.dp, 60.dp)) {
                    DesktopMenu(expanded = true, onDismiss = { dismissed = true }, offset = DpOffset(40.dp, (-20).dp)) {
                        MenuItem("play", {}, track("play"))
                        MenuItem("next", {})
                    }
                }
            }
        }
        try {
            var time = 0L
            fun frame() {
                time += 16_000_000L
                scene.render(time)
            }
            fun waitAndRender(waitMs: Long) {
                repeat(3) { frame() }
                Thread.sleep(waitMs)
                repeat(15) { frame() }
            }
            repeat(15) { frame() }

            // 刚打开未进入过菜单面板，停在外部超过延迟也不应关闭
            scene.sendPointerEvent(PointerEventType.Enter, Offset(10f, 10f))
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertFalse("未移入菜单前不应自动关闭", dismissed)

            // 移入一级菜单后再移出，宽限期内移回则取消关闭
            val playPos = tops.getValue("play")
            scene.sendPointerEvent(PointerEventType.Move, Offset(playPos.x + 40f, playPos.y + 10f))
            repeat(5) { frame() }
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            repeat(2) { frame() }
            Thread.sleep(80L)
            frame()
            assertFalse("宽限延迟内不应提前关闭一级菜单", dismissed)
            scene.sendPointerEvent(PointerEventType.Move, Offset(playPos.x + 40f, playPos.y + 10f))
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertFalse("宽限期内移回一级菜单应保持打开", dismissed)

            // 再次移出超过延迟后进入退出动画，中途移回鼠标应打断退出且不关闭
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            repeat(3) { frame() }
            Thread.sleep(MAIN_HOVER_CLOSE_DELAY_MS + 30L)
            repeat(3) { frame() }
            assertFalse("退出动画进行中尚不应触发 onDismiss", dismissed)
            scene.sendPointerEvent(PointerEventType.Move, Offset(playPos.x + 40f, playPos.y + 10f))
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertFalse("退出动画中途移回鼠标应打断关闭并保持打开", dismissed)

            // 再次移出并完整播放退出动画后触发关闭
            scene.sendPointerEvent(PointerEventType.Move, Offset(10f, 10f))
            waitAndRender(MAIN_HOVER_CLOSE_DELAY_MS + 100L)
            assertTrue("鼠标移出一级菜单且退出动画结束后应自动关闭", dismissed)
        } finally {
            scene.close()
        }
    }
}
