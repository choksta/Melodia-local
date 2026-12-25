package com.lin0721.linmusic.desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val JAR_TIME = 1_577_836_800L

class AotCacheTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun onlyJarsWithDifferentTimeAreRepaired() {
        val fresh = folder.newFile("fresh.jar").apply { setLastModified(JAR_TIME * 1_000) }
        val stale = folder.newFile("stale.jar")
        val config = folder.newFile("Melodia.cfg")
        val configTime = config.lastModified()

        assertEquals(1, AotCache.repairJarTimes(folder.root, JAR_TIME))
        assertEquals(JAR_TIME, stale.lastModified() / 1_000)
        assertEquals(JAR_TIME, fresh.lastModified() / 1_000)
        assertEquals(configTime, config.lastModified())
    }

    @Test
    fun nothingHappensOutsidePackagedApp() {
        folder.newFile("any.jar")

        assertEquals(0, AotCache.repairJarTimes(folder.root, null))
        assertEquals(0, AotCache.repairJarTimes(null, JAR_TIME))
    }

    @Test
    fun trainingPathsStayUnderTheirOwnRoot() {
        val paths = trainingDesktopPaths(folder.root)

        listOf(paths.dataDir, paths.configDir, paths.cacheRoot, paths.runtimeDir).forEach {
            assertTrue(it.startsWith(folder.root))
        }
    }
}
