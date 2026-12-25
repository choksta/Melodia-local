package com.lin0721.linmusic.core.json

import com.lin0721.linmusic.core.auth.StoredAccount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TolerantJsonTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val itemSerializer = StoredAccount.serializer()
    private val known = """{"uid":1,"nickname":"网易"}"""
    private val unknown = """{"uid":2,"nickname":"新平台","platform":"YTMUSIC","extra":{"k":"v"}}"""

    @Test
    fun `读取时跳过认不出的条目`() {
        val items = json.decodeFromString(TolerantListSerializer(itemSerializer), "[$known,$unknown]")
        assertEquals(listOf(1L), items.map { it.uid })
    }

    @Test
    fun `原文不是数组时抛出异常`() {
        assertThrows(IllegalArgumentException::class.java) {
            json.decodeFromString(TolerantListSerializer(itemSerializer), known)
        }
    }

    @Test
    fun `写回列表时原样保留认不出的条目`() {
        val encoded = json.encodeKeepingUnknown(
            itemSerializer,
            listOf(StoredAccount(uid = 3L)),
            previousRaw = "[$known,$unknown]"
        )
        val elements = json.parseToJsonElement(encoded).jsonArray
        assertEquals(2, elements.size)
        assertEquals(json.parseToJsonElement(unknown), elements.last())
    }

    @Test
    fun `旧原文损坏时只写入新列表`() {
        val encoded = json.encodeKeepingUnknown(
            itemSerializer,
            listOf(StoredAccount(uid = 3L)),
            previousRaw = "{broken"
        )
        val items = json.decodeFromString(TolerantListSerializer(itemSerializer), encoded)
        assertEquals(listOf(3L), items.map { it.uid })
    }

    @Test
    fun `按键分组写回时保留各组认不出的条目并清空指定键`() {
        val encoded = json.encodeKeepingUnknown(
            itemSerializer,
            mapOf("a" to listOf(StoredAccount(uid = 3L))),
            previousRaw = """{"a":[$known,$unknown],"b":[$unknown],"c":[$unknown]}""",
            cleared = "c"
        )
        val result = json.parseToJsonElement(encoded).jsonObject
        val unknownElement = json.parseToJsonElement(unknown)
        assertEquals(setOf("a", "b"), result.keys)
        assertEquals(2, result.getValue("a").jsonArray.size)
        assertEquals(unknownElement, result.getValue("a").jsonArray.last())
        assertEquals(JsonArray(listOf(unknownElement)), result["b"])
    }
}
