package com.lin0721.linmusic.core.librarystore

import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class AccountCacheScopeTest {

    @Test
    fun `网易沿用数字目录，其他平台使用规范账号 ID`() {
        assertEquals("1", accountCacheScope(MusicPlatform.NETEASE, AccountId.netease(1L)))
        assertEquals("0", accountCacheScope(MusicPlatform.NETEASE, null))
        assertEquals("kugou:123", accountCacheScope(MusicPlatform.KUGOU, AccountId.kugou("123")))
        assertEquals("qq", accountCacheScope(MusicPlatform.QQ, null))
    }

    @Test
    fun `按账号写入的缓存能被该账号的清理命中`() = runTest {
        val dir = Files.createTempDirectory("melodia-cache-scope-test").toFile()
        try {
            val cache = testMetadataCache(dir) { 999L }
            val account = AccountId.kugou("123")
            val scope = accountCacheScope(MusicPlatform.KUGOU, account)
            cache.write("k", String.serializer(), "v", scope = scope)
            assertEquals("v", cache.read("k", String.serializer(), scope = scope))
            assertNull(cache.read("k", String.serializer()))

            cache.clearScope(account.canonical)
            assertNull(cache.read("k", String.serializer(), scope = scope))
        } finally {
            dir.deleteRecursively()
        }
    }
}
