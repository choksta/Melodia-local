package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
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
}
