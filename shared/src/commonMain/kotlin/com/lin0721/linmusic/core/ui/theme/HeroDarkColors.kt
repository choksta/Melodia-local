package com.lin0721.linmusic.core.ui.theme

import androidx.compose.ui.graphics.Color

// 封面墙 Hero 的固定暗色，双端共用；不随皮肤变化，避免带入皮肤色偏
object HeroDarkColors {
    val base = Color(0xFF121212)
    val control = Color(0xFF242424)
    val controlHover = Color(0xFF303030)
    val content = Color.White
    val contentMuted = Color.White.copy(alpha = 0.62f)
}
