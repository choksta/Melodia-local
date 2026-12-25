package com.lin0721.linmusic.feature.home.domain

import com.lin0721.linmusic.feature.home.data.PersonalizedPlaylist

// 首页「私人雷达」入口对应的歌单：优先推荐歌单，其次首页货架歌单卡片
fun pickRadarPlaylist(
    recommendPlaylists: List<PersonalizedPlaylist>,
    shelves: List<HomeShelf>
): PersonalizedPlaylist? {
    recommendPlaylists.firstOrNull { it.name.contains("雷达") }?.let { return it }
    return shelves.asSequence()
        .flatMap { it.cards.asSequence() }
        .filterIsInstance<HomeCard.Playlist>()
        .firstOrNull { it.title.contains("雷达") }
        ?.let { PersonalizedPlaylist(id = it.id, name = it.title, picUrl = it.coverUrl) }
}
