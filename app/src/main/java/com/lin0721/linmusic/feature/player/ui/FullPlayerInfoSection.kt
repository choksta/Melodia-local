package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.preferences.PlayerCardEntry
import com.lin0721.linmusic.core.preferences.PlayerCardEntries
import com.lin0721.linmusic.core.plugin.PluginCardView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lin0721.linmusic.core.comment.ui.CommentsPreviewCard
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.preferences.FullPlayerCard
import com.lin0721.linmusic.core.player.LyricsSource
import com.lin0721.linmusic.core.preferences.FullPlayerCardSetting
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PlayerBackdropPalette
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.player.presentation.hasDisplayableLyrics

private const val EDIT_CARDS_KEY = "edit_cards"

// 按用户配置的顺序与显隐算出当前要展示的卡片：前一张可见卡片还没出结论（在加载中）时，
// 后面的卡片哪怕数据先到也一律不展示，避免顺序被网络到达时机打乱、插到已展示内容上方
internal data class VisibleInfoCards(val cards: List<FullPlayerCard>, val allSettled: Boolean)

internal fun visibleInfoCards(
    songState: PlayerSongDetailState,
    commentsState: CommentsState,
    cardLayout: List<FullPlayerCardSetting>,
    aiGuideAvailable: Boolean = false
): VisibleInfoCards {
    // 每格 (是否已出结论, 结论是否要展示)
    fun slotState(card: FullPlayerCard): Pair<Boolean, Boolean> = when (card) {
        FullPlayerCard.LYRICS -> {
            val hasLyrics = hasDisplayableLyrics(songState.lyrics)
            // 导听要等全部歌词来源结束才顶替歌词卡，避免歌词晚到时先闪出导听
            val settled = !songState.isLyricsLoading && (hasLyrics || !aiGuideAvailable || !songState.isMiniLyricLoading)
            Pair(settled, hasLyrics || aiGuideAvailable)
        }
        FullPlayerCard.COMMENTS_PREVIEW -> Pair(commentsState !is CommentsState.Loading, true)
        FullPlayerCard.SONG_DETAIL -> Pair(!songState.isSongWikiLoading, songState.songWiki != null)
        FullPlayerCard.MUSIC_MEMORY -> Pair(!songState.isSongWikiLoading, songState.songWiki?.musicMemory != null)
        FullPlayerCard.ABOUT_ARTIST -> Pair(
            !songState.isArtistDetailLoading,
            songState.artistDetail != null || songState.artists.any { it.artistDetail != null }
        )
        FullPlayerCard.ARTIST_ALBUMS -> Pair(!songState.isArtistAlbumsLoading, songState.artistAlbums.isNotEmpty())
        FullPlayerCard.SIMILAR_ARTISTS -> Pair(!songState.isSimilarArtistsLoading, songState.similarArtists.isNotEmpty())
    }

    val cards = mutableListOf<FullPlayerCard>()
    for (setting in cardLayout) {
        if (!setting.visible) continue
        // 本地未匹配歌曲不请求在线数据，评论状态会停留在上一首或 Loading，需直接跳过；外部平台歌曲按各卡片实际数据展示
        if (songState.isLocalOnly && !songState.isExternal && setting.card != FullPlayerCard.LYRICS) continue
        val (settled, ready) = slotState(setting.card)
        if (!settled) return VisibleInfoCards(cards, allSettled = false)
        if (ready) cards += setting.card
    }
    return VisibleInfoCards(cards, allSettled = true)
}

// 播放器信息区（竖排）：歌词卡、评论预览、歌曲详情、回忆坐标、歌手简介、歌手专辑、相似歌手，按用户配置排序
fun LazyListScope.fullPlayerInfoSection(
    songState: PlayerSongDetailState,
    colors: PlayerBackdropPalette,
    commentsState: CommentsState,
    currentLyricIndex: Int,
    animateLyricsMesh: Boolean,
    showLyricsCardTranslation: Boolean = true,
    cardLayout: List<FullPlayerCardSetting>,
    // 含插件卡片的完整顺序
    cardEntries: List<PlayerCardEntry>,
    onOpenFullScreenLyrics: () -> Unit,
    onCommentsClick: () -> Unit,
    onRetryComments: () -> Unit,
    onFollowArtistClick: (Long?) -> Unit,
    onArtistClick: (Long) -> Unit,
    onEditCardsClick: () -> Unit,
    onAlbumClick: (Long) -> Unit = {},
    onSelectArtist: (Int) -> Unit = {},
    aiGuideAvailable: Boolean = false,
    aiGuideViewModel: AiGuideViewModel? = null,
    showAiGuideInCard: Boolean = false,
    onToggleAiGuideInCard: (() -> Unit)? = null,
    onOpenFullScreenAiGuide: () -> Unit = onOpenFullScreenLyrics,
    onOpenAiGuideSettings: () -> Unit = {}
) {
    val visible = visibleInfoCards(songState, commentsState, cardLayout, aiGuideAvailable = aiGuideAvailable)
    for (entry in PlayerCardEntries.ordered(cardEntries, visible.cards, visible.allSettled)) {
        val card = entry.card
        if (card == null) {
            pluginCardItem(entry.key)
            continue
        }
        item(key = entry.key) {
            FullPlayerItemEnterAnimation {
                FullPlayerInfoCard(
                    card = card,
                    songState = songState,
                    colors = colors,
                    commentsState = commentsState,
                    currentLyricIndex = currentLyricIndex,
                    animateLyricsMesh = animateLyricsMesh,
                    showLyricsCardTranslation = showLyricsCardTranslation,
                    onOpenFullScreenLyrics = onOpenFullScreenLyrics,
                    onCommentsClick = onCommentsClick,
                    onRetryComments = onRetryComments,
                    onFollowArtistClick = onFollowArtistClick,
                    onArtistClick = onArtistClick,
                    onAlbumClick = onAlbumClick,
                    onSelectArtist = onSelectArtist,
                    aiGuideAvailable = aiGuideAvailable,
                    aiGuideViewModel = aiGuideViewModel,
                    showAiGuideInCard = showAiGuideInCard,
                    onToggleAiGuideInCard = onToggleAiGuideInCard,
                    onOpenFullScreenAiGuide = onOpenFullScreenAiGuide,
                    onOpenAiGuideSettings = onOpenAiGuideSettings
                )
            }
        }
    }
    if (visible.allSettled) editCardsItem(onEditCardsClick)
}

// 播放器信息区（宽屏两列网格）：按用户配置排序，关于艺人与歌曲百科都可见时并排成一行、落在两者中靠前的位置，
// 其余卡片各占满一行。出现规则与竖排一致，歌词卡不展示（宽屏已有完整歌词区）
fun LazyListScope.fullPlayerInfoGrid(
    songState: PlayerSongDetailState,
    colors: PlayerBackdropPalette,
    commentsState: CommentsState,
    cardLayout: List<FullPlayerCardSetting>,
    cardEntries: List<PlayerCardEntry>,
    onCommentsClick: () -> Unit,
    onRetryComments: () -> Unit,
    onFollowArtistClick: (Long?) -> Unit,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onSelectArtist: (Int) -> Unit,
    onEditCardsClick: () -> Unit,
    // 为空用主题卡片色
    cardColor: Color? = null
) {
    val visible = visibleInfoCards(songState, commentsState, cardLayout, aiGuideAvailable = false)
    val cards = visible.cards - FullPlayerCard.LYRICS
    val pairedCards = listOf(FullPlayerCard.ABOUT_ARTIST, FullPlayerCard.SONG_DETAIL)
    val rows = buildList {
        var pairAdded = false
        for (card in cards) {
            if (card in pairedCards) {
                if (!pairAdded) {
                    add(cards.filter { it in pairedCards })
                    pairAdded = true
                }
            } else {
                add(listOf(card))
            }
        }
    }

    for (row in rows) {
        // 并排行的 key 固定，另一张卡后到时原地补位，不整行重新入场
        val rowKey = if (row.any { it in pairedCards }) "grid_artist_detail" else "grid_${row.first().key}"
        item(key = rowKey) {
            FullPlayerItemEnterAnimation {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    row.forEachIndexed { index, card ->
                        // 卡片自带左右外边距，并排时相邻两侧各让出一半，横竖间距才一致
                        val inner = if (row.size > 1) MelodiaSpacing.md / 2 else 0.dp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .extendHorizontally(
                                    start = if (index > 0) inner else 0.dp,
                                    end = if (index < row.lastIndex) inner else 0.dp
                                )
                        ) {
                            FullPlayerInfoCard(
                                card = card,
                                songState = songState,
                                colors = colors,
                                commentsState = commentsState,
                                currentLyricIndex = -1,
                                animateLyricsMesh = false,
                                onOpenFullScreenLyrics = {},
                                onCommentsClick = onCommentsClick,
                                onRetryComments = onRetryComments,
                                onFollowArtistClick = onFollowArtistClick,
                                onArtistClick = onArtistClick,
                                onAlbumClick = onAlbumClick,
                                onSelectArtist = onSelectArtist,
                                cardColor = cardColor ?: MaterialTheme.colorScheme.surface
                            )
                        }
                    }
                }
            }
        }
    }
    // 网格按内置规则成行，插件卡片排在其后
    PlayerCardEntries.ordered(cardEntries, visible.cards, visible.allSettled)
        .filter { it.card == null }
        .forEach { pluginCardItem(it.key) }
    if (visible.allSettled) editCardsItem(onEditCardsClick)
}

// 内容向两侧多占一截，自身仍按原宽度参与排布
internal fun Modifier.extendHorizontally(start: Dp, end: Dp): Modifier = layout { measurable, constraints ->
    val startPx = start.roundToPx()
    val width = constraints.maxWidth + startPx + end.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-startPx, 0) }
}

private fun LazyListScope.pluginCardItem(key: String) {
    item(key = key) {
        FullPlayerItemEnterAnimation {
            PluginCardView(key, Modifier.padding(horizontal = MelodiaSpacing.lg, vertical = MelodiaSpacing.sm))
        }
    }
}

// 等可见卡片全部出结论再出现，避免按钮先露出又被后到的卡片顶下去
private fun LazyListScope.editCardsItem(onEditCardsClick: () -> Unit) {
    item(key = EDIT_CARDS_KEY) {
        FullPlayerItemEnterAnimation {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MelodiaSpacing.sm),
                contentAlignment = Alignment.Center
            ) {
                PlayerCapsuleButton(text = S.player.core.editCardsButton, onClick = onEditCardsClick)
            }
        }
    }
}

@Composable
private fun FullPlayerInfoCard(
    card: FullPlayerCard,
    songState: PlayerSongDetailState,
    colors: PlayerBackdropPalette,
    commentsState: CommentsState,
    currentLyricIndex: Int,
    animateLyricsMesh: Boolean,
    showLyricsCardTranslation: Boolean = true,
    onOpenFullScreenLyrics: () -> Unit,
    onCommentsClick: () -> Unit,
    onRetryComments: () -> Unit,
    onFollowArtistClick: (Long?) -> Unit,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onSelectArtist: (Int) -> Unit,
    aiGuideAvailable: Boolean = false,
    aiGuideViewModel: AiGuideViewModel? = null,
    showAiGuideInCard: Boolean = false,
    onToggleAiGuideInCard: (() -> Unit)? = null,
    onOpenFullScreenAiGuide: () -> Unit = onOpenFullScreenLyrics,
    onOpenAiGuideSettings: () -> Unit = {},
    cardColor: Color = MaterialTheme.colorScheme.surface
) {
    when (card) {
        // 歌词卡在浅色页面里保持有色底白字
        FullPlayerCard.LYRICS -> ImmersiveTheme(colors.base) {
            val hasLyrics = hasDisplayableLyrics(songState.lyrics)
            if (!hasLyrics && aiGuideAvailable && aiGuideViewModel != null) {
                AiGuideCard(
                    base = colors.base,
                    animateMesh = animateLyricsMesh,
                    viewModel = aiGuideViewModel,
                    onViewFull = onOpenFullScreenAiGuide,
                    onOpenSettings = onOpenAiGuideSettings
                )
            } else {
                LyricsCard(
                    lyrics = songState.lyrics,
                    currentIndex = currentLyricIndex,
                    isLoading = false,
                    base = colors.base,
                    animateMesh = animateLyricsMesh,
                    isAmll = songState.lyricsSource == LyricsSource.AMLL,
                    isQrc = (songState.lyricsSource == LyricsSource.QQ || songState.lyricsSource == LyricsSource.KUGOU) && songState.lyrics.any { it.words.isNotEmpty() },
                    showTranslation = showLyricsCardTranslation,
                    onOpenFullScreen = onOpenFullScreenLyrics,
                    aiGuideViewModel = if (aiGuideAvailable) aiGuideViewModel else null,
                    showAiGuide = aiGuideAvailable && showAiGuideInCard,
                    onToggleAiGuide = if (aiGuideAvailable && hasLyrics) onToggleAiGuideInCard else null,
                    onOpenFullScreenAiGuide = onOpenFullScreenAiGuide,
                    onOpenAiGuideSettings = onOpenAiGuideSettings
                )
            }
        }
        FullPlayerCard.COMMENTS_PREVIEW -> CommentsPreviewCard(
            commentsState = commentsState,
            cardColor = cardColor,
            onClick = onCommentsClick,
            onRetry = onRetryComments
        )
        FullPlayerCard.SONG_DETAIL -> SongDetailCard(
            songWiki = songState.songWiki,
            songDetail = songState.songDetail,
            cardColor = cardColor,
            onAlbumClick = onAlbumClick
        )
        FullPlayerCard.MUSIC_MEMORY -> songState.songWiki?.musicMemory?.let { memory ->
            MusicMemoryCard(
                memory = memory,
                cardColor = cardColor
            )
        }
        FullPlayerCard.ABOUT_ARTIST -> {
            val artistDetail = songState.artistDetail
            if (songState.artists.isNotEmpty()) {
                key(songState.songId) {
                    AboutArtistPagerCard(
                        artists = songState.artists,
                        selectedIndex = songState.selectedArtistIndex,
                        onSelectArtist = onSelectArtist,
                        onFollowArtistClick = { artistId -> onFollowArtistClick(artistId) },
                        cardColor = cardColor,
                        onArtistClick = onArtistClick
                    )
                }
            } else if (artistDetail != null) {
                AboutArtistCard(
                    artistDetail = artistDetail,
                    fansCount = songState.artistFansCount,
                    isFollowed = songState.isArtistFollowed,
                    onFollowClick = { onFollowArtistClick(artistDetail.id) },
                    cardColor = cardColor,
                    onClick = { onArtistClick(artistDetail.id) }
                )
            }
        }
        FullPlayerCard.ARTIST_ALBUMS -> ArtistAlbumsCard(
            albums = songState.artistAlbums,
            artistName = songState.currentArtistItem?.artistName ?: songState.artistDetail?.name,
            cardColor = cardColor,
            onAlbumClick = onAlbumClick
        )
        FullPlayerCard.SIMILAR_ARTISTS -> SimilarArtistsCard(
            artists = songState.similarArtists,
            isLoading = false,
            cardColor = cardColor,
            onArtistClick = onArtistClick
        )
    }
}

// 全屏播放页各列表项的入场动效：淡入 + 轻微上移；同时用 animateItem() 让下方内容跟着平滑让位。
// 卡片与大封面共用同一套动效，保持整页打开时的视觉节奏一致
@Composable
fun LazyItemScope.FullPlayerItemEnterAnimation(content: @Composable () -> Unit) {
    val skipEnter = LocalSkipPlayerItemEnter.current
    val visibleState = remember { MutableTransitionState(skipEnter()) }
    visibleState.targetState = true
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(uiTween(300)) + slideInVertically(uiTween(300)) { it / 6 },
        modifier = if (LocalUiMotion.current.enabled) Modifier.animateItem() else Modifier
    ) {
        content()
    }
}
