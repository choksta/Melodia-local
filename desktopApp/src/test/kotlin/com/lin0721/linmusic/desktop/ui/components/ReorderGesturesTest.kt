package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReorderGesturesTest {

    private var clicks = 0
    private var starts = 0
    private var ends = 0
    private var dragged = 0f

    private fun gesture(holdMs: Long, moveY: Float) {
        val scene = ImageComposeScene(200, 200) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectLongPressReorder(
                        onDragStart = { starts++ },
                        onDrag = { dragged += it },
                        onDragEnd = { ends++ }
                    )
                }
            ) {
                Box(Modifier.fillMaxSize().clickable { clicks++ })
            }
        }
        try {
            scene.render()
            val start = Offset(100f, 100f)
            val end = start + Offset(0f, moveY)
            val pressed = PointerButtons(isPrimaryPressed = true)
            scene.sendPointerEvent(PointerEventType.Press, start, buttons = pressed, button = PointerButton.Primary)
            Thread.sleep(holdMs)
            scene.render()
            if (moveY != 0f) scene.sendPointerEvent(PointerEventType.Move, end, buttons = pressed)
            scene.sendPointerEvent(PointerEventType.Release, end, buttons = PointerButtons(), button = PointerButton.Primary)
            scene.render()
        } finally {
            scene.close()
        }
    }

    @Test
    fun shortPressStillClicks() {
        gesture(holdMs = 0, moveY = 0f)
        assertEquals(1, clicks)
        assertEquals(0, starts)
    }

    @Test
    fun longPressReleasedInPlaceDoesNotClick() {
        gesture(holdMs = 1_000, moveY = 0f)
        assertEquals(1, starts)
        assertEquals(1, ends)
        assertEquals(0, clicks)
    }

    @Test
    fun longPressDragReportsDeltaWithoutClick() {
        gesture(holdMs = 1_000, moveY = 30f)
        assertTrue(dragged == 30f)
        assertEquals(1, ends)
        assertEquals(0, clicks)
    }
}
