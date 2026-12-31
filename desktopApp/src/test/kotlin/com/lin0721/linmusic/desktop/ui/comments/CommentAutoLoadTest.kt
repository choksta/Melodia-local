package com.lin0721.linmusic.desktop.ui.comments

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import com.lin0721.linmusic.core.comment.commentAutoLoad
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentAutoLoadTest {

    private var listKey by mutableStateOf("推荐")
    private var visibleCount by mutableIntStateOf(1)
    private var loading by mutableStateOf(false)
    private var loads = 0
    private var needsManualLoad = false
    private var time = 0L

    private val scene = ImageComposeScene(10, 10) {
        needsManualLoad = commentAutoLoad(listKey, nearEnd = true, visibleCount = visibleCount, canLoadMore = !loading) {
            loads++
            loading = true
        }
    }

    @After
    fun tearDown() = scene.close()

    private fun render() = repeat(3) {
        time += 16_000_000L
        scene.render(time).close()
    }

    private fun finishPage(added: Int) {
        visibleCount += added
        loading = false
        render()
    }

    @Test
    fun `有新增可见评论时继续翻页，整页被屏蔽后停下`() {
        render()
        assertEquals(1, loads)

        finishPage(added = 2)
        assertEquals(2, loads)

        finishPage(added = 0)
        assertEquals(2, loads)
        assertTrue(needsManualLoad)
    }

    @Test
    fun `切换排序后恢复自动翻页`() {
        render()
        finishPage(added = 0)
        assertTrue(needsManualLoad)

        listKey = "最新"
        render()
        assertEquals(2, loads)
        assertFalse(needsManualLoad)
    }
}
