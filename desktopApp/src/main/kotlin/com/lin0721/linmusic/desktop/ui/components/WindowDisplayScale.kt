package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import com.lin0721.linmusic.desktop.platform.DisplayScaleService
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import javax.swing.SwingUtilities

@Composable
fun rememberWindowDisplayScale(window: Window, service: DisplayScaleService): Float {
    val scaleState = remember(window, service) { mutableFloatStateOf(service.compensationFor(window)) }
    DisposableEffect(window, service) {
        val update = Runnable {
            val next = service.compensationFor(window)
            if (scaleState.floatValue != next) {
                scaleState.floatValue = next
            }
        }
        val scheduleUpdate = {
            if (SwingUtilities.isEventDispatchThread()) {
                update.run()
            } else {
                SwingUtilities.invokeLater(update)
            }
        }
        val propertyListener = PropertyChangeListener { scheduleUpdate() }
        val componentListener = object : ComponentAdapter() {
            override fun componentMoved(e: ComponentEvent?) = scheduleUpdate()
            override fun componentResized(e: ComponentEvent?) = scheduleUpdate()
        }
        window.addPropertyChangeListener("graphicsConfiguration", propertyListener)
        window.addComponentListener(componentListener)
        val unsubscribe = service.observe(scheduleUpdate)
        scheduleUpdate()
        onDispose {
            unsubscribe()
            window.removePropertyChangeListener("graphicsConfiguration", propertyListener)
            window.removeComponentListener(componentListener)
        }
    }
    return scaleState.floatValue
}
