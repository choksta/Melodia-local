package com.lin0721.linmusic.core.player.component

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File

// 64 位设备也可能装 32 位包，组件架构须跟随进程而非设备
internal fun processSupportedAbis(): List<String> =
    (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).toList()

// 两种位数分目录存放，互相覆盖安装后不会加载到另一架构的组件
internal fun nativeComponentRoot(context: Context): File =
    File(context.filesDir, if (Process.is64Bit()) "components" else "components32")
