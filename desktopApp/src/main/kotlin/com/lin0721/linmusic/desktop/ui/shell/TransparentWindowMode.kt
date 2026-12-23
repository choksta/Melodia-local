package com.lin0721.linmusic.desktop.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.FrameWindowScope
import com.lin0721.linmusic.desktop.platform.linux.TransparencyRiskGuard
import com.lin0721.linmusic.desktop.platform.linux.TransparentWindowGuard
import com.lin0721.linmusic.desktop.platform.linux.X11WindowMapProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MAP_POLL_MS = 250L

// 附属窗口是否透明；高风险环境下走透明路径时 hangToken 非空，用于卡死检测
class TransparentWindowMode internal constructor(
    val transparent: Boolean,
    internal val hangToken: Any?
)

// 打开窗口时确定一次，打开期间切换开关下次开窗才生效
@Composable
fun rememberTransparentWindowMode(forceTransparent: Boolean): TransparentWindowMode {
    val mode = remember {
        val transparent = TransparencyRiskGuard.shouldUseTransparent(forceTransparent)
        val token = if (transparent && TransparencyRiskGuard.isHighRisk) Any() else null
        token?.let(TransparentWindowGuard::markOpening)
        TransparentWindowMode(transparent, token)
    }
    DisposableEffect(mode) {
        onDispose { mode.hangToken?.let(TransparentWindowGuard::completeWindow) }
    }
    return mode
}

@Composable
fun FrameWindowScope.TransparentWindowModeEffect(mode: TransparentWindowMode, windowBackground: Color) {
    mode.hangToken?.let { token ->
        LaunchedEffect(token) {
            while (!window.isDisplayable) delay(MAP_POLL_MS)
            val xid = X11WindowMapProbe.windowXid(window)
            val mapped = withContext(Dispatchers.IO) {
                while (true) {
                    val managed = xid?.let(X11WindowMapProbe::isManaged) ?: break
                    if (managed) return@withContext true
                    delay(MAP_POLL_MS)
                }
                false
            }
            // 探测不可用时退回按帧判断
            if (!mapped) withFrameNanos { }
            TransparentWindowGuard.completeWindow(token)
        }
    }
    if (!mode.transparent) {
        WindowBackgroundColorEffect(windowBackground)
    }
}
