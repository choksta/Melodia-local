package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LoadMoreError
import com.lin0721.linmusic.desktop.ui.home.CardTile
import com.lin0721.linmusic.desktop.ui.home.SectionTitle
import com.lin0721.linmusic.desktop.ui.nowplaying.ScrollArrow
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.home.domain.HomeSectionCard
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val SHELF_LOAD_MORE_THRESHOLD = 2
private val ShelfCardGap = 8.dp
private val ShelfContentPadding = 16.dp

data class PlatformRecommendState(
    val platform: MusicPlatform,
    val isLoggedIn: Boolean,
    val dailySongs: List<UnifiedDailySong>,
    val recommendCards: List<HomeSectionCard>,
    val recentCards: List<HomeSectionCard>,
    val styleState: PlatformStyleRecommendUiState,
    val fmState: PlatformPersonalFmUiState,
    val isFmLiked: Boolean = false,
    val positionFlow: StateFlow<Long>? = null,
    val durationFlow: StateFlow<Long>? = null,
    val hasMorePlaylists: Boolean = false,
    val isLoadingMorePlaylists: Boolean = false,
    val loadMoreError: String? = null
)

@Composable
fun PlatformRecommendPage(
    state: PlatformRecommendState,
    listState: LazyListState,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    onPlayOrToggleFm: () -> Unit,
    onDislikeFm: () -> Unit,
    onToggleLikeFm: () -> Unit,
    onNextFm: () -> Unit,
    onSkipFmTo: (Int) -> Unit,
    onSelectFmMode: (PersonalFmMode) -> Unit,
    onLoginClick: () -> Unit,
    onRetryHome: () -> Unit,
    onCardClick: (HomeSectionCard) -> Unit,
    onCardPlay: (HomeSectionCard, List<HomeSectionCard>, String) -> Unit,
    onLoadMorePlaylists: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isWide = maxWidth >= PlatformWideBreakpoint
        val kugouDailyColumns = if (maxWidth >= KugouTwoColumnBreakpoint) 2 else 1
        HoverScrollbarBox(listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(PlatformSectionGap)
            ) {
                item(key = "platform_daily_hero") {
                    if (state.platform == MusicPlatform.QQ) {
                        QqDailySection(
                            isLoggedIn = state.isLoggedIn,
                            dailySongs = state.dailySongs,
                            isWide = isWide,
                            onLoginClick = onLoginClick,
                            onRetry = onRetryHome,
                            onOpenDaily = onOpenDaily,
                            onPlayDaily = onPlayDaily,
                            modifier = Modifier.padding(horizontal = PlatformHorizontalPadding),
                            listState = listState
                        )
                    } else {
                        KugouHeroSection(
                            isWide = isWide,
                            dailyColumns = kugouDailyColumns,
                            dailySongs = state.dailySongs,
                            styleState = state.styleState,
                            fmState = state.fmState,
                            isFmLiked = state.isFmLiked,
                            positionFlow = state.positionFlow,
                            durationFlow = state.durationFlow,
                            onOpenDaily = onOpenDaily,
                            onPlayDaily = onPlayDaily,
                            onSelectStyleTag = onSelectStyleTag,
                            onRetryStyle = onRetryStyle,
                            onPlayStyleSong = onPlayStyleSong,
                            onPlayOrToggleFm = onPlayOrToggleFm,
                            onDislikeFm = onDislikeFm,
                            onToggleLikeFm = onToggleLikeFm,
                            onNextFm = onNextFm,
                            onSkipFmTo = onSkipFmTo,
                            onSelectFmMode = onSelectFmMode,
                            modifier = Modifier.padding(horizontal = PlatformHorizontalPadding),
                            listState = listState
                        )
                    }
                }

                if (state.platform == MusicPlatform.QQ && state.isLoggedIn) {
                    item(key = "qq_guess_you_like") {
                        PlatformFmCompactBanner(
                            title = S.home.guessYouLikeTitle,
                            subtitle = S.home.guessYouLikeSubtitle,
                            state = state.fmState,
                            showModes = false,
                            onPlayOrToggle = onPlayOrToggleFm,
                            onNext = onNextFm,
                            onSkipTo = onSkipFmTo,
                            onSelectMode = onSelectFmMode,
                            modifier = Modifier.padding(horizontal = PlatformHorizontalPadding)
                        )
                    }
                }

                if (state.recommendCards.isNotEmpty()) {
                    item(key = "platform_recommend_playlists") {
                        RecommendPlaylistShelf(
                            cards = state.recommendCards,
                            hasMore = state.hasMorePlaylists,
                            isLoadingMore = state.isLoadingMorePlaylists,
                            loadMoreError = state.loadMoreError,
                            onCardClick = onCardClick,
                            onCardPlay = onCardPlay,
                            onLoadMore = onLoadMorePlaylists
                        )
                    }
                }

                if (state.recentCards.isNotEmpty()) {
                    item(key = "platform_recent_plays") {
                        Column(
                            modifier = Modifier.padding(horizontal = PlatformHorizontalPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SectionTitle(S.explore.recent.title, horizontalPadding = 0)
                            val cols = if (isWide) 4 else 2
                            val rows = state.recentCards.take(8).chunked(cols)
                            rows.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { card ->
                                        RecentMiniTile(
                                            card = card,
                                            onClick = { onCardClick(card) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// 推荐歌单横排按自身滚动位置触发翻页，避免页面较短时外层 LazyColumn 自动连拉多页
@Composable
private fun RecommendPlaylistShelf(
    cards: List<HomeSectionCard>,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: String?,
    onCardClick: (HomeSectionCard) -> Unit,
    onCardPlay: (HomeSectionCard, List<HomeSectionCard>, String) -> Unit,
    onLoadMore: () -> Unit
) {
    val shelfState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val flingBehavior = ScrollableDefaults.flingBehavior()
    val dragState = rememberDraggableState { delta -> shelfState.dispatchRawDelta(-delta) }

    val shouldLoadMore by remember(hasMore, isLoadingMore, loadMoreError, cards.size) {
        derivedStateOf {
            val info = shelfState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            // 仅在横排已产生滚动或可滚动且滑到末尾附近时才请求下一页
            hasMore && !isLoadingMore && loadMoreError == null &&
                info.totalItemsCount > 0 &&
                (shelfState.canScrollBackward || shelfState.firstVisibleItemScrollOffset > 0) &&
                lastVisible >= info.totalItemsCount - SHELF_LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(shouldLoadMore, cards.size) {
        if (shouldLoadMore) onLoadMore()
    }

    val pageScroll: (Int) -> Unit = { direction ->
        val page = shelfState.layoutInfo.viewportSize.width - with(density) { (ShelfContentPadding * 2).toPx() }
        scope.launch { shelfState.animateScrollBy(direction * page.coerceAtLeast(0f)) }
    }

    Column(Modifier.hoverable(interaction), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PlatformHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionTitle(S.home.shelfRecommendPlaylists, horizontalPadding = 0, modifier = Modifier.weight(1f))
            ScrollArrow(
                revealed = hovered && shelfState.canScrollBackward,
                left = true,
                description = S.desktop.homePrevPageDesc,
                modifier = Modifier
            ) { pageScroll(-1) }
            ScrollArrow(
                revealed = hovered && shelfState.canScrollForward,
                left = false,
                description = S.desktop.homeNextPageDesc,
                modifier = Modifier
            ) { pageScroll(1) }
        }
        LazyRow(
            state = shelfState,
            modifier = Modifier.draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    shelfState.scroll { with(flingBehavior) { performFling(-velocity) } }
                }
            ),
            contentPadding = PaddingValues(horizontal = ShelfContentPadding),
            horizontalArrangement = Arrangement.spacedBy(ShelfCardGap)
        ) {
            items(cards, key = { it.entityId }) { card ->
                CardTile(
                    coverUrl = card.coverUrl,
                    title = card.title,
                    caption = card.caption,
                    onPlay = { onCardPlay(card, cards, AppI18n.current.home.shelfRecommendPlaylists) },
                    playIconTint = DesktopColors.OnAccent,
                    onClick = { onCardClick(card) }
                )
            }
            if (isLoadingMore) {
                item(key = "shelf_loading_more") {
                    Box(Modifier.size(width = 72.dp, height = 160.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(24.dp))
                    }
                }
            } else if (loadMoreError != null) {
                item(key = "shelf_load_more_error") {
                    Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) {
                        LoadMoreError(message = loadMoreError, onRetry = onLoadMore)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentMiniTile(
    card: HomeSectionCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(PlatformInnerRadius))
            .background(DesktopColors.CardSurface.copy(alpha = 0.8f))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(card.coverUrl, 48.dp, shape = RoundedCornerShape(0.dp), overlayLikedHeart = card.overlayLikedHeart)
        Text(
            text = card.title,
            color = DesktopColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
        )
    }
}
