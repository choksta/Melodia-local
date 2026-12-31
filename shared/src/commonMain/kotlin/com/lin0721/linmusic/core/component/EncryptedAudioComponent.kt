package com.lin0721.linmusic.core.component

const val ENCRYPTED_AUDIO_COMPONENT_ID = "encrypted-audio-decoder"
const val ENCRYPTED_AUDIO_ABI_VERSION = 1
const val ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES = 16L * 1024 * 1024

val ENCRYPTED_AUDIO_REQUIREMENT = ComponentRequirement(
    id = ENCRYPTED_AUDIO_COMPONENT_ID,
    abiVersion = ENCRYPTED_AUDIO_ABI_VERSION,
    maxBytes = ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES,
    notFoundReason = "目录中未找到加密音频解码组件",
    abiMismatchReason = "组件接口版本不兼容"
)

// 桌面端组件目录的平台键，取值来自 os.name 与 os.arch；Android 用当前进程的 ABI
fun desktopComponentPlatformKey(osName: String, osArch: String): String? {
    val os = osName.trim().lowercase()
    val arch = when (osArch.trim().lowercase()) {
        "amd64", "x86_64" -> "x64"
        "aarch64", "arm64" -> "arm64"
        else -> return null
    }
    return when {
        os.startsWith("windows") -> "windows-x64".takeIf { arch == "x64" }
        os.startsWith("linux") -> "linux-$arch"
        os.startsWith("mac") -> "macos-$arch"
        else -> null
    }
}
