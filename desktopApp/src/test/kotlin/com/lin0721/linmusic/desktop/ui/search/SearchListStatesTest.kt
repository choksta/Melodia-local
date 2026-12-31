package com.lin0721.linmusic.desktop.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.PlatformSearchType
import com.lin0721.linmusic.feature.search.ui.SearchListStates
import com.lin0721.linmusic.feature.search.ui.rememberSearchListStates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

private const val ITEM_COUNT = 100
private const val ITEM_HEIGHT = 50

class SearchListStatesTest {

    private var sessionId by mutableStateOf(1L)
    private var showSearch by mutableStateOf(true)
    private var type by mutableStateOf(SearchType.PLAYLIST)
    private lateinit var states: SearchListStates
    private var time = 0L

    private val scene = ImageComposeScene(300, 400, Density(1f)) {
        val holder = rememberSaveableStateHolder()
        if (showSearch) {
            holder.SaveableStateProvider("search") {
                states = rememberSearchListStates(sessionId)
                LazyColumn(state = states.netease.getValue(type)) {
                    items(ITEM_COUNT, key = { it }) { Box(Modifier.fillMaxWidth().height(ITEM_HEIGHT.dp)) }
                }
            }
        }
    }

    @After
    fun tearDown() = scene.close()

    private fun render() = repeat(3) {
        time += 16_000_000L
        scene.render(time)
    }

    private fun scrollTo(state: LazyListState, index: Int, offset: Int) {
        state.requestScrollToItem(index, offset)
        render()
    }

    private fun assertPosition(index: Int, offset: Int, state: LazyListState) {
        assertEquals(index to offset, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
    }

    private fun leaveAndReturn(whileAway: () -> Unit = {}) {
        showSearch = false
        render()
        whileAway()
        showSearch = true
        render()
    }

    @Test
    fun `从详情页返回后恢复离开前的位置`() {
        render()
        scrollTo(states.netease.getValue(SearchType.PLAYLIST), 40, 12)

        leaveAndReturn()

        assertPosition(40, 12, states.netease.getValue(SearchType.PLAYLIST))
    }

    @Test
    fun `未显示的分类与外部平台各自恢复位置`() {
        render()
        scrollTo(states.netease.getValue(SearchType.ALBUM), 7, 3)
        scrollTo(states.platforms.getValue(MusicPlatform.QQ).getValue(PlatformSearchType.PLAYLIST), 21, 5)
        scrollTo(states.external.getValue(MusicPlatform.KUWO), 9, 1)

        leaveAndReturn()

        assertPosition(0, 0, states.netease.getValue(SearchType.PLAYLIST))
        assertPosition(21, 5, states.platforms.getValue(MusicPlatform.QQ).getValue(PlatformSearchType.PLAYLIST))
        assertPosition(0, 0, states.platforms.getValue(MusicPlatform.KUGOU).getValue(PlatformSearchType.PLAYLIST))
        assertPosition(9, 1, states.external.getValue(MusicPlatform.KUWO))
        type = SearchType.ALBUM
        render()
        assertPosition(7, 3, states.netease.getValue(SearchType.ALBUM))
    }

    @Test
    fun `停留在结果页发起新搜索时回到顶部`() {
        render()
        scrollTo(states.netease.getValue(SearchType.PLAYLIST), 40, 12)

        sessionId = 2L
        render()

        assertPosition(0, 0, states.netease.getValue(SearchType.PLAYLIST))
    }

    @Test
    fun `离开期间换过关键词时不恢复旧位置`() {
        render()
        scrollTo(states.netease.getValue(SearchType.PLAYLIST), 40, 12)

        leaveAndReturn { sessionId = 2L }

        assertPosition(0, 0, states.netease.getValue(SearchType.PLAYLIST))
    }

    @Test
    fun `返回后再搜索仍回到顶部且之后的位置可继续恢复`() {
        render()
        scrollTo(states.netease.getValue(SearchType.PLAYLIST), 40, 12)
        leaveAndReturn()

        sessionId = 2L
        render()
        assertPosition(0, 0, states.netease.getValue(SearchType.PLAYLIST))

        scrollTo(states.netease.getValue(SearchType.PLAYLIST), 15, 8)
        leaveAndReturn()
        assertPosition(15, 8, states.netease.getValue(SearchType.PLAYLIST))
    }
}
