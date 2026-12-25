package com.lin0721.linmusic.core.json

import com.lin0721.linmusic.core.log.AppLogger
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray

private const val TAG = "TolerantJson"

// 同一类型只提示一次，数据流每次更新都会重新解码
private val reportedTypes: MutableSet<String> = ConcurrentHashMap.newKeySet()

// 逐条解码，跳过当前版本认不出的条目（如更新版本写入的平台）；原文不是数组时照常抛出异常
class TolerantListSerializer<T : Any>(private val itemSerializer: KSerializer<T>) : KSerializer<List<T>> {
    private val delegate = ListSerializer(itemSerializer)
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<T>) = delegate.serialize(encoder, value)

    @OptIn(ExperimentalSerializationApi::class)
    override fun deserialize(decoder: Decoder): List<T> {
        if (decoder !is JsonDecoder) return delegate.deserialize(decoder)
        val elements = decoder.decodeJsonElement().jsonArray
        val items = elements.mapNotNull { decoder.json.decodeOrNull(itemSerializer, it) }
        val typeName = itemSerializer.descriptor.serialName
        if (items.size < elements.size && reportedTypes.add(typeName)) {
            // 原文可能含账号凭据，只记条数
            AppLogger.w(TAG, "跳过 ${elements.size - items.size} 条认不出的数据 type=$typeName")
        }
        return items
    }
}

// 写回列表，并带上旧原文里认不出的条目，避免旧版本写入时丢掉新版本的数据
fun <T : Any> Json.encodeKeepingUnknown(itemSerializer: KSerializer<T>, items: List<T>, previousRaw: String?): String {
    val known = encodeToJsonElement(ListSerializer(itemSerializer), items).jsonArray
    return JsonArray(known + unknownItems(itemSerializer, parseOrNull(previousRaw))).toString()
}

// 同上，按键分组；cleared 对应的键整体清空，不保留
fun <T : Any> Json.encodeKeepingUnknown(
    itemSerializer: KSerializer<T>,
    items: Map<String, List<T>>,
    previousRaw: String?,
    cleared: String? = null
): String {
    val result = LinkedHashMap<String, JsonElement>()
    items.forEach { (key, list) -> result[key] = encodeToJsonElement(ListSerializer(itemSerializer), list) }
    (parseOrNull(previousRaw) as? JsonObject)?.forEach { (key, element) ->
        if (key == cleared) return@forEach
        val unknown = unknownItems(itemSerializer, element)
        if (unknown.isNotEmpty()) result[key] = JsonArray((result[key] as? JsonArray).orEmpty() + unknown)
    }
    return JsonObject(result).toString()
}

private fun <T : Any> Json.unknownItems(itemSerializer: KSerializer<T>, element: JsonElement?): List<JsonElement> =
    (element as? JsonArray)?.filter { decodeOrNull(itemSerializer, it) == null }.orEmpty()

private fun <T : Any> Json.decodeOrNull(itemSerializer: KSerializer<T>, element: JsonElement): T? = try {
    decodeFromJsonElement(itemSerializer, element)
} catch (_: IllegalArgumentException) {
    // SerializationException 是其子类
    null
}

private fun Json.parseOrNull(raw: String?): JsonElement? {
    if (raw.isNullOrBlank()) return null
    return try {
        parseToJsonElement(raw)
    } catch (_: IllegalArgumentException) {
        null
    }
}
