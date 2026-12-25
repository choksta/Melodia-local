package com.lin0721.linmusic.desktop.app

import com.lin0721.linmusic.core.log.AppLogger
import java.io.File

private const val TAG = "AotCache"
private const val TRAINING_PROPERTY = "compose.aot.training-run"
private const val JAR_TIME_PROPERTY = "melodia.aot.jarTime"
private const val RESOURCES_PROPERTY = "compose.application.resources.dir"

// 打包后以严格模式启动一次，只验证 AOT 缓存能否加载
const val AOT_PROBE_ARG = "--aot-probe"

object AotCache {
    // 打包任务为生成 AOT 缓存而启动的训练运行
    val isTraining: Boolean = System.getProperty(TRAINING_PROPERTY) == "true"

    // 解压或安装会改写 jar 的修改时间，缓存随之失效；改回后下次启动生效
    fun repairJarTimes(
        appDir: File? = System.getProperty(RESOURCES_PROPERTY)?.let { File(it).parentFile },
        jarTimeSeconds: Long? = System.getProperty(JAR_TIME_PROPERTY)?.toLongOrNull()
    ): Int {
        if (jarTimeSeconds == null) return 0
        val stale = appDir?.listFiles { file -> file.isFile && file.extension == "jar" }
            ?.filter { it.lastModified() / 1_000 != jarTimeSeconds }
            .orEmpty()
        if (stale.isEmpty()) return 0
        val repaired = stale.count { it.setLastModified(jarTimeSeconds * 1_000) }
        AppLogger.i(TAG, "jar 修改时间不一致 ${stale.size} 个，已修复 $repaired 个")
        return repaired
    }
}
