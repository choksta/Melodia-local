package com.lin0721.linmusic.feature.search.domain

import kotlinx.serialization.Serializable

// 热搜领域模型
@Serializable
data class HotSearch(
    val keyword: String,
    val score: Int,
    val description: String = "",
    val iconUrl: String? = null,
    val coverUrl: String? = null
)

@Serializable
data class HotSearchBoard(
    val name: String,
    val items: List<HotSearch>
)

// 歌单标签领域模型
@Serializable
data class PlaylistTag(
    val name: String,
    val coverUrl: String = ""
)
