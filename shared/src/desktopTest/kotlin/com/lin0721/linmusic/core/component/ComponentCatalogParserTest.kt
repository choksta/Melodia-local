package com.lin0721.linmusic.core.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComponentCatalogParserTest {

    private val sha = "a".repeat(64)

    private fun file(
        url: String = "https://example.com/mdc.so",
        sha256: String = sha,
        size: String = "1024"
    ) = """{"url":"$url","sha256":"$sha256","size":$size}"""

    private fun entry(
        abiField: String = "\"abi\":1",
        version: String = "1.0.0",
        files: String = """{"linux-x64":${file()},"arm64-v8a":${file("https://example.com/arm.so")}}""",
        extra: String = ""
    ) = """{"id":"$ENCRYPTED_AUDIO_COMPONENT_ID","version":"$version",$abiField,"files":$files$extra}"""

    private fun parse(
        entry: String,
        keys: List<String> = listOf("linux-x64"),
        appVersion: String? = "3.0.0"
    ) = parseComponentCatalog(
        """{"format":1,"components":[null,7,$entry]}""",
        ENCRYPTED_AUDIO_REQUIREMENT,
        keys,
        appVersion
    )

    @Test
    fun `abi 与旧字段 jniAbi 均可识别`() {
        listOf("\"abi\":1", "\"jniAbi\":1").forEach { field ->
            val manifest = (parse(entry(abiField = field)) as ComponentCatalogResult.Success).manifest
            assertEquals(1, manifest.abiVersion)
            assertEquals(ENCRYPTED_AUDIO_COMPONENT_ID, manifest.id)
            assertEquals(1024L, manifest.file.sizeBytes)
        }
    }

    @Test
    fun `按候选平台键顺序选择首个存在的文件`() {
        val result = parse(entry(), keys = listOf("x86_64", "arm64-v8a", "linux-x64"))
        val manifest = (result as ComponentCatalogResult.Success).manifest
        assertEquals("arm64-v8a", manifest.file.abi)
        assertEquals("https://example.com/arm.so", manifest.file.url)
    }

    @Test
    fun `非法条目全部拒绝`() {
        val invalid = listOf(
            entry(abiField = "\"abi\":2"),
            entry(abiField = "\"other\":1"),
            entry(version = ""),
            entry(version = "1".repeat(33)),
            entry(files = "{}"),
            entry(files = "[]"),
            entry(files = """{"linux-x64":"oops"}"""),
            entry(files = """{"linux-x64":${file(url = "http://example.com/a.so")}}"""),
            entry(files = """{"linux-x64":${file(url = "https:///a.so")}}"""),
            entry(files = """{"linux-x64":${file(url = "https://exa mple.com/a.so")}}"""),
            entry(files = """{"linux-x64":${file(sha256 = "xyz")}}"""),
            entry(files = """{"linux-x64":${file(size = "0")}}"""),
            entry(files = """{"linux-x64":${file(size = "${ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES + 1}")}}"""),
            entry(files = """{"linux-x64":${file(size = "null")}}"""),
            entry(extra = ",\"minAppVersion\":3"),
            entry(extra = ",\"minAppVersion\":\"9.0.0\"")
        )
        invalid.forEach { assertTrue(it, parse(it) is ComponentCatalogResult.Failure) }
        assertTrue(parse(entry(), keys = emptyList()) is ComponentCatalogResult.Failure)
    }

    @Test
    fun `大小上限按组件配置`() {
        val requirement = ENCRYPTED_AUDIO_REQUIREMENT.copy(maxBytes = 1023L)
        val result = parseComponentCatalog("""{"components":[${entry()}]}""", requirement, listOf("linux-x64"), null)
        assertTrue(result is ComponentCatalogResult.Failure)
    }

    @Test
    fun `目录整体非法或缺少组件时失败`() {
        listOf("", "{bad", "[]", """{"format":2,"components":[]}""", """{"components":{}}""").forEach {
            val result = parseComponentCatalog(it, ENCRYPTED_AUDIO_REQUIREMENT, listOf("linux-x64"), null)
            assertTrue(it, result is ComponentCatalogResult.Failure)
        }
        val missing = parseComponentCatalog("""{"components":[]}""", ENCRYPTED_AUDIO_REQUIREMENT, listOf("linux-x64"), null)
        assertEquals(
            ENCRYPTED_AUDIO_REQUIREMENT.notFoundReason,
            (missing as ComponentCatalogResult.Failure).reason
        )
    }

    @Test
    fun `桌面平台键映射`() {
        assertEquals("windows-x64", desktopComponentPlatformKey("Windows 11", "amd64"))
        assertEquals("linux-x64", desktopComponentPlatformKey("Linux", "amd64"))
        assertEquals("linux-arm64", desktopComponentPlatformKey("Linux", "aarch64"))
        assertEquals("macos-arm64", desktopComponentPlatformKey("Mac OS X", "aarch64"))
        assertEquals("macos-x64", desktopComponentPlatformKey("Mac OS X", "x86_64"))
        assertNull(desktopComponentPlatformKey("Windows 11", "aarch64"))
        assertNull(desktopComponentPlatformKey("Linux", "x86"))
        assertNull(desktopComponentPlatformKey("FreeBSD", "amd64"))
    }
}
