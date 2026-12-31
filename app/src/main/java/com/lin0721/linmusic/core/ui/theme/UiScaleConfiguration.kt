package com.lin0721.linmusic.core.ui.theme

import android.content.res.Configuration
import kotlin.math.roundToInt

// 界面缩放直接落在 Activity 的资源配置上：弹层、对话框、菜单这类独立窗口的 Compose 根会按自己的上下文重新取密度，
// 只在主题里覆盖 LocalDensity 进不去这些窗口；配置层的密度对所有窗口一致。
// dp 尺寸同步换算，窗口断点与方向判断读的是 screenWidthDp/screenHeightDp
// 只覆盖缩放相关字段。复制整份配置会把创建时的 uiMode 固定下来，使夜间模式无法跟随系统。
fun Configuration.scaledBy(factor: Float): Configuration = Configuration().also { scaled ->
    scaled.densityDpi = (densityDpi * factor).roundToInt()
    scaled.screenWidthDp = (screenWidthDp / factor).roundToInt()
    scaled.screenHeightDp = (screenHeightDp / factor).roundToInt()
    scaled.smallestScreenWidthDp = (smallestScreenWidthDp / factor).roundToInt()
}
