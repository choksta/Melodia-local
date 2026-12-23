package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.preferences.PreferencesStores
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiGuideCacheTest {

    @Test
    fun cacheSizeCountsEntriesAndClearRemovesThem() = runBlocking {
        val dir = Files.createTempDirectory("melodia-ai-guide-cache").toFile()
        try {
            val cache = MetadataCache.scoped(File(dir, "ai_guide")) { "global" }
            val repository = AiGuideRepository(
                configStore = AiGuideConfigStore(PreferencesStores.get(File(dir, "config.preferences_pb"))),
                client = AiGuideClient(),
                cache = cache
            )
            assertEquals(0L, repository.cacheSizeBytes())
            cache.write("ne_1_zh", String.serializer(), "导听")
            assertTrue(repository.cacheSizeBytes() > 0L)

            repository.clearCache()

            assertEquals(0L, repository.cacheSizeBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun failedWriteLeavesNoTempFile() = runBlocking {
        val dir = Files.createTempDirectory("melodia-guide-temp").toFile()
        try {
            val cache = MetadataCache.scoped(dir) { "global" }
            cache.write("ne_1_zh", String.serializer(), "正文", 1_600_000_000_000L)
            val target = File(dir, "global").listFiles()!!.single()
            // 用非空目录占住目标路径，使替换失败
            target.delete()
            File(target, "child").mkdirs()

            cache.write("ne_1_zh", String.serializer(), "正文", 1_600_000_000_000L)
            assertEquals(listOf(target.name), File(dir, "global").list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
