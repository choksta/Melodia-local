package com.lin0721.linmusic.core.widget

import androidx.glance.appwidget.action.ActionCallback
import java.lang.reflect.Modifier
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetActionsContractTest {

    private val callbacks = listOf(
        TogglePlayCallback::class.java,
        PreviousCallback::class.java,
        NextCallback::class.java,
        ToggleLikeCallback::class.java,
        PlayDailyCallback::class.java,
        HeartModeCallback::class.java,
        StopRecognitionCallback::class.java,
        PlayRecognizedSongCallback::class.java
    )

    @Test
    fun `all widget action callbacks are public with public no-arg constructor`() {
        callbacks.forEach { clazz ->
            assertTrue(
                "${clazz.simpleName} 必须实现 ActionCallback",
                ActionCallback::class.java.isAssignableFrom(clazz)
            )
            assertTrue(
                "${clazz.simpleName} 必须为 public 类",
                Modifier.isPublic(clazz.modifiers)
            )
            val ctor = clazz.getDeclaredConstructor()
            assertTrue(
                "${clazz.simpleName} 必须提供 public 无参构造方法",
                Modifier.isPublic(ctor.modifiers)
            )
        }
    }
}
