package com.lin0721.linmusic.core.player.ffmpeg

import com.lin0721.linmusic.core.component.ComponentCatalogResult
import com.lin0721.linmusic.core.component.ComponentFileSpec
import com.lin0721.linmusic.core.component.ComponentRequirement
import com.lin0721.linmusic.core.component.parseComponentCatalog
import com.lin0721.linmusic.core.plugin.PluginHostInfo

const val FFMPEG_COMPONENT_ID = "ffmpeg-decoder"
const val FFMPEG_EXPECTED_JNI_ABI = 1
const val FFMPEG_MAX_COMPONENT_BYTES = 16L * 1024 * 1024
const val FFMPEG_MAX_CATALOG_BYTES = 4L * 1024 * 1024

internal val FFMPEG_REQUIREMENT = ComponentRequirement(
    id = FFMPEG_COMPONENT_ID,
    abiVersion = FFMPEG_EXPECTED_JNI_ABI,
    maxBytes = FFMPEG_MAX_COMPONENT_BYTES,
    notFoundReason = "目录中未找到 ffmpeg 解码组件",
    abiMismatchReason = "组件 JNI 接口版本不兼容"
)

data class FfmpegComponentManifest(
    val id: String,
    val version: String,
    val jniAbi: Int,
    val minAppVersion: String?,
    val file: ComponentFileSpec
)

sealed interface ComponentResolveResult {
    data class Success(val manifest: FfmpegComponentManifest) : ComponentResolveResult
    data class Failure(val reason: String) : ComponentResolveResult
}

fun parseFfmpegComponentCatalog(
    jsonText: String,
    supportedAbis: List<String>,
    appVersion: String? = PluginHostInfo.appVersion
): ComponentResolveResult =
    when (val result = parseComponentCatalog(jsonText, FFMPEG_REQUIREMENT, supportedAbis, appVersion)) {
        is ComponentCatalogResult.Success -> ComponentResolveResult.Success(
            FfmpegComponentManifest(
                id = result.manifest.id,
                version = result.manifest.version,
                jniAbi = result.manifest.abiVersion,
                minAppVersion = result.manifest.minAppVersion,
                file = result.manifest.file
            )
        )
        is ComponentCatalogResult.Failure -> ComponentResolveResult.Failure(result.reason)
    }
