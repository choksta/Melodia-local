package com.lin0721.linmusic.feature.search.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchScreenStateHelpersTest {

    @Test
    fun `Success 态优先返回非空推荐词`() {
        val active = DiscoveryUiState.Success(
            defaultKeyword = "晴天",
            hotSearches = emptyList(),
            playlistTags = emptyList()
        )
        val fallback = DiscoveryUiState.Success(
            defaultKeyword = "七里香",
            hotSearches = emptyList(),
            playlistTags = emptyList()
        )

        assertEquals("晴天", resolveRemoteDefaultKeyword(active, fallback))
    }

    @Test
    fun `Error 态携带非空推荐词时保留展示`() {
        val active = DiscoveryUiState.Error(
            message = "加载失败",
            defaultKeyword = "夜曲"
        )

        assertEquals("夜曲", resolveRemoteDefaultKeyword(active, DiscoveryUiState.Loading))
    }

    @Test
    fun `主状态为空白推荐词或 Loading 时回退到兜底状态`() {
        val activeBlank = DiscoveryUiState.Error(
            message = "加载失败",
            defaultKeyword = "   "
        )
        val fallbackError = DiscoveryUiState.Error(
            message = "兜底失败",
            defaultKeyword = "稻香"
        )

        assertEquals("稻香", resolveRemoteDefaultKeyword(activeBlank, fallbackError))
        assertNull(resolveRemoteDefaultKeyword(DiscoveryUiState.Loading, DiscoveryUiState.Error("失败", "")))
    }
}
