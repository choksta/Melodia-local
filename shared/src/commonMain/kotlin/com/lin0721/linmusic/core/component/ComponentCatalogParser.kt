package com.lin0721.linmusic.core.component

import com.lin0721.linmusic.core.plugin.comparePluginVersions
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URISyntaxException

private const val EXPECTED_CATALOG_FORMAT = 1
private const val MAX_VERSION_LENGTH = 32
private const val MAX_URL_LENGTH = 2000
private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
private val catalogJson = Json { ignoreUnknownKeys = true }

// 宿主对某个组件的要求
data class ComponentRequirement(
    val id: String,
    val abiVersion: Int,
    val maxBytes: Long,
    val notFoundReason: String,
    val abiMismatchReason: String
)

data class ComponentFileSpec(
    // files 中命中的键：Android 为设备 ABI，桌面为平台键
    val abi: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long
)

data class ComponentManifest(
    val id: String,
    val version: String,
    val abiVersion: Int,
    val minAppVersion: String?,
    val file: ComponentFileSpec
)

sealed interface ComponentCatalogResult {
    data class Success(val manifest: ComponentManifest) : ComponentCatalogResult
    data class Failure(val reason: String) : ComponentCatalogResult
}

// 从目录 JSON 的顶层 components 数组中取指定组件，按 platformKeys 优先级选出文件
fun parseComponentCatalog(
    jsonText: String,
    requirement: ComponentRequirement,
    platformKeys: List<String>,
    appVersion: String?
): ComponentCatalogResult {
    val root = try {
        catalogJson.parseToJsonElement(jsonText) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return ComponentCatalogResult.Failure("目录不是有效的 JSON")

    if (root.containsKey("format")) {
        val format = (root["format"] as? JsonPrimitive)?.intOrNull
        if (format != EXPECTED_CATALOG_FORMAT) {
            return ComponentCatalogResult.Failure("目录格式版本不支持")
        }
    }

    val components = root["components"] as? JsonArray
        ?: return ComponentCatalogResult.Failure("目录中未提供解码组件信息")

    val entry = components
        .mapNotNull { it as? JsonObject }
        .firstOrNull { it.stringOrNull("id") == requirement.id }
        ?: return ComponentCatalogResult.Failure(requirement.notFoundReason)

    return resolveComponentEntry(entry, requirement, platformKeys, appVersion)
}

fun isValidHttpsUrl(url: String): Boolean {
    if (url.length > MAX_URL_LENGTH) return false
    return try {
        val uri = URI(url)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty()
    } catch (_: URISyntaxException) {
        false
    }
}

private fun resolveComponentEntry(
    entry: JsonObject,
    requirement: ComponentRequirement,
    platformKeys: List<String>,
    appVersion: String?
): ComponentCatalogResult {
    val version = entry.stringOrNull("version")?.trim()
    if (version.isNullOrEmpty() || version.length > MAX_VERSION_LENGTH) {
        return ComponentCatalogResult.Failure("组件版本号缺失或无效")
    }

    // ffmpeg 组件沿用旧字段 jniAbi
    val abiVersion = ((entry["jniAbi"] ?: entry["abi"]) as? JsonPrimitive)?.intOrNull
    if (abiVersion != requirement.abiVersion) {
        return ComponentCatalogResult.Failure(requirement.abiMismatchReason)
    }

    val rawMinApp = entry["minAppVersion"]
    val minAppVersion = if (rawMinApp != null && rawMinApp !is JsonNull) {
        (rawMinApp as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return ComponentCatalogResult.Failure("组件最低应用版本格式无效")
    } else {
        null
    }
    // 调试与开发构建不设宿主版本号，与插件一致跳过最低版本检查
    if (minAppVersion != null && appVersion != null && comparePluginVersions(appVersion, minAppVersion) < 0) {
        return ComponentCatalogResult.Failure("组件需要 Melodia $minAppVersion 或更新版本")
    }

    val filesObj = entry["files"] as? JsonObject
        ?: return ComponentCatalogResult.Failure("组件缺少文件列表")
    if (filesObj.isEmpty()) {
        return ComponentCatalogResult.Failure("组件文件列表为空")
    }

    val (platformKey, fileObj) = platformKeys.firstNotNullOfOrNull { key ->
        (filesObj[key] as? JsonObject)?.let { key to it }
    } ?: return ComponentCatalogResult.Failure("不支持当前设备架构")

    val url = fileObj.stringOrNull("url")?.trim()
        ?: return ComponentCatalogResult.Failure("组件缺少下载地址")
    if (!isValidHttpsUrl(url)) {
        return ComponentCatalogResult.Failure("组件下载地址必须使用 https")
    }

    val size = (fileObj["size"] as? JsonPrimitive)?.longOrNull
        ?: return ComponentCatalogResult.Failure("组件缺少文件大小信息")
    if (size <= 0L || size > requirement.maxBytes) {
        return ComponentCatalogResult.Failure("组件文件大小超出允许范围")
    }

    val sha256 = fileObj.stringOrNull("sha256")?.trim()?.lowercase()
        ?: return ComponentCatalogResult.Failure("组件缺少 SHA-256 校验值")
    if (!SHA256_HEX_REGEX.matches(sha256)) {
        return ComponentCatalogResult.Failure("组件 SHA-256 校验值无效")
    }

    return ComponentCatalogResult.Success(
        ComponentManifest(
            id = requirement.id,
            version = version,
            abiVersion = abiVersion,
            minAppVersion = minAppVersion,
            file = ComponentFileSpec(abi = platformKey, url = url, sha256 = sha256, sizeBytes = size)
        )
    )
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
