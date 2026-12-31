package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.search.TagColors
import com.lin0721.linmusic.desktop.ui.search.TagTile
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.KUGOU_SCENE_CATEGORY_NAME
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState
import com.lin0721.linmusic.feature.music.ui.PlatformMusicUiState
import com.lin0721.linmusic.feature.music.ui.PlatformRadioStatus
import com.lin0721.linmusic.feature.music.ui.PlatformRadioUiState
import com.lin0721.linmusic.feature.music.ui.PlatformSceneUiState
import com.lin0721.linmusic.feature.search.domain.PlaylistTag

internal const val CATEGORY_TAB_PLAYLIST = 0
internal const val CATEGORY_TAB_ARTIST = 1
internal const val CATEGORY_TAB_RADIO = 2
private val TagTileMinWidth = 180.dp

// 酷狗：一级分类（含场景）+ 电台；QQ：歌单 / 歌手 / 电台
@Composable
fun PlatformCategoryTab(
    platform: MusicPlatform,
    uiState: PlatformMusicUiState,
    sceneState: PlatformSceneUiState,
    radioState: PlatformRadioUiState,
    radioStatus: PlatformRadioStatus,
    artistState: PlatformArtistLibraryUiState,
    selectedTab: Int,
    gridStateOf: (categoryId: Int) -> LazyGridState,
    radioGridState: LazyGridState,
    artistGridState: LazyGridState,
    remainingSceneTags: (List<UnifiedPlaylistTag>) -> List<UnifiedPlaylistTag>,
    onSelectTab: (Int) -> Unit,
    onSelectCategory: (Int) -> Unit,
    onLoadCovers: (Int) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit,
    onRetryCategories: () -> Unit,
    onOpenScene: (UnifiedScene) -> Unit,
    onLoadScenesIfNeeded: () -> Unit,
    onLoadRadioIfNeeded: () -> Unit,
    onSelectRadioGroup: (Int) -> Unit,
    onToggleRadioPlay: (UnifiedRadioStation) -> Unit,
    onRetryRadio: () -> Unit,
    onLoadArtistsIfNeeded: () -> Unit,
    onUpdateArtistQuery: ((UnifiedArtistQuery) -> UnifiedArtistQuery) -> Unit,
    onLoadMoreArtists: () -> Unit,
    onRetryLoadMoreArtists: () -> Unit,
    onRetryArtists: () -> Unit,
    onArtistClick: (UnifiedArtist) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(platform, selectedTab) {
        when (selectedTab) {
            CATEGORY_TAB_ARTIST -> onLoadArtistsIfNeeded()
            CATEGORY_TAB_RADIO -> onLoadRadioIfNeeded()
        }
    }

    Column(modifier.fillMaxSize()) {
        if (platform == MusicPlatform.QQ) {
            QqCategoryTabs(selectedTab, onSelectTab)
        } else if (uiState is PlatformMusicUiState.Success) {
            KugouCategoryTabs(uiState, selectedTab, onSelectTab, onSelectCategory)
        }

        val motion = LocalUiMotion.current
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { motion.crossfade() },
            label = "platform_category_subtab",
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { tab ->
            when (tab) {
                CATEGORY_TAB_ARTIST -> PlatformArtistLibraryPage(
                    uiState = artistState,
                    gridState = artistGridState,
                    onUpdateQuery = onUpdateArtistQuery,
                    onLoadMore = onLoadMoreArtists,
                    onRetryLoadMore = onRetryLoadMoreArtists,
                    onRetry = onRetryArtists,
                    onArtistClick = onArtistClick
                )
                CATEGORY_TAB_RADIO -> PlatformRadioGrid(
                    platform = platform,
                    uiState = radioState,
                    status = radioStatus,
                    gridState = radioGridState,
                    onSelectGroup = onSelectRadioGroup,
                    onTogglePlay = onToggleRadioPlay,
                    onRetry = onRetryRadio
                )
                else -> when (uiState) {
                    PlatformMusicUiState.Loading -> HomeTabLoading()
                    PlatformMusicUiState.Disabled -> CategoryHint(PlatformMessages.searchDisabledError(platform))
                    PlatformMusicUiState.Empty -> CategoryHint(S.home.kugouMusicEmptyCategories)
                    is PlatformMusicUiState.Error -> HomeTabError(uiState.message, onRetryCategories)
                    is PlatformMusicUiState.Success -> if (platform == MusicPlatform.QQ) {
                        QqCategoryGroups(uiState, gridStateOf(uiState.selectedCategoryId), onLoadCovers, onCategoryClick)
                    } else {
                        KugouCategoryContent(
                            state = uiState,
                            sceneState = sceneState,
                            gridStateOf = gridStateOf,
                            remainingSceneTags = remainingSceneTags,
                            onLoadCovers = onLoadCovers,
                            onLoadScenesIfNeeded = onLoadScenesIfNeeded,
                            onOpenScene = onOpenScene,
                            onCategoryClick = onCategoryClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KugouCategoryTabs(
    state: PlatformMusicUiState.Success,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onSelectCategory: (Int) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        contentPadding = PaddingValues(horizontal = PlatformHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(state.categories, key = { it.id }) { category ->
            PlatformTabHeading(
                text = category.name,
                selected = selectedTab == CATEGORY_TAB_PLAYLIST && category.id == state.selectedCategoryId,
                onClick = {
                    onSelectTab(CATEGORY_TAB_PLAYLIST)
                    onSelectCategory(category.id)
                },
                fontSize = 18.sp
            )
        }
        item(key = "radio") {
            PlatformTabHeading(
                text = S.home.radioTab,
                selected = selectedTab == CATEGORY_TAB_RADIO,
                onClick = { onSelectTab(CATEGORY_TAB_RADIO) },
                fontSize = 18.sp
            )
        }
    }
}

@Composable
private fun QqCategoryTabs(selectedTab: Int, onSelectTab: (Int) -> Unit) {
    val tabs = listOf(
        CATEGORY_TAB_PLAYLIST to S.home.kindPlaylist,
        CATEGORY_TAB_ARTIST to S.localMusic.tabArtists,
        CATEGORY_TAB_RADIO to S.home.radioTab
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PlatformHorizontalPadding, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { (tab, label) ->
            PlatformTabHeading(
                text = label,
                selected = selectedTab == tab,
                onClick = { onSelectTab(tab) },
                fontSize = 18.sp
            )
        }
    }
}

@Composable
private fun KugouCategoryContent(
    state: PlatformMusicUiState.Success,
    sceneState: PlatformSceneUiState,
    gridStateOf: (categoryId: Int) -> LazyGridState,
    remainingSceneTags: (List<UnifiedPlaylistTag>) -> List<UnifiedPlaylistTag>,
    onLoadCovers: (Int) -> Unit,
    onLoadScenesIfNeeded: () -> Unit,
    onOpenScene: (UnifiedScene) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit
) {
    val isScene = state.categories.firstOrNull { it.id == state.selectedCategoryId }?.name == KUGOU_SCENE_CATEGORY_NAME
    LaunchedEffect(state.selectedCategoryId) { onLoadCovers(state.selectedCategoryId) }
    LaunchedEffect(isScene) { if (isScene) onLoadScenesIfNeeded() }

    val motion = LocalUiMotion.current
    AnimatedContent(
        targetState = state,
        contentKey = { it.selectedCategoryId },
        transitionSpec = {
            motion.transform(
                (fadeIn(motion.tween(CONTENT_SWITCH_MS)) + slideInVertically(motion.tween(CONTENT_SWITCH_MS)) { 16 }) togetherWith
                    fadeOut(motion.tween(CONTENT_SWITCH_MS))
            )
        },
        label = "kugou_category",
        modifier = Modifier.fillMaxSize()
    ) { target ->
        val category = target.categories.firstOrNull { it.id == target.selectedCategoryId }
        val showsScenes = category?.name == KUGOU_SCENE_CATEGORY_NAME
        val scenes = if (showsScenes) (sceneState as? PlatformSceneUiState.Success)?.scenes.orEmpty() else emptyList()
        val children = category?.children.orEmpty()
        val tags = if (showsScenes) remainingSceneTags(children) else children
        when {
            showsScenes && sceneState == PlatformSceneUiState.Loading -> HomeTabLoading()
            scenes.isEmpty() && tags.isEmpty() -> CategoryHint(S.home.kugouMusicEmptyCategories)
            else -> TagTileGrid(gridStateOf(target.selectedCategoryId)) {
                itemsIndexed(scenes, key = { _, scene -> "scene_${scene.id}" }) { index, scene ->
                    TagTile(PlaylistTag(scene.displayName, scene.coverUrl), tagColor(index)) { onOpenScene(scene) }
                }
                itemsIndexed(tags, key = { _, tag -> "tag_${tag.id}" }) { index, tag ->
                    TagTile(PlaylistTag(tag.name, target.covers[tag.id].orEmpty()), tagColor(scenes.size + index)) {
                        onCategoryClick(tag)
                    }
                }
            }
        }
    }
}

@Composable
private fun QqCategoryGroups(
    state: PlatformMusicUiState.Success,
    gridState: LazyGridState,
    onLoadCovers: (Int) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit
) {
    val groups = remember(state.categories) { state.categories.filter { it.children.isNotEmpty() } }
    TagTileGrid(gridState) {
        groups.forEachIndexed { groupIndex, group ->
            item(key = "group_${group.id}", span = { GridItemSpan(maxLineSpan) }) {
                LaunchedEffect(group.id) { onLoadCovers(group.id) }
                Text(
                    text = group.name,
                    color = DesktopColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = if (groupIndex == 0) 0.dp else 8.dp)
                )
            }
            itemsIndexed(group.children, key = { _, tag -> "tag_${group.id}_${tag.id}" }) { index, tag ->
                TagTile(PlaylistTag(tag.name, state.covers[tag.id].orEmpty()), tagColor(groupIndex * 4 + index)) {
                    onCategoryClick(tag)
                }
            }
        }
    }
}

@Composable
private fun TagTileGrid(gridState: LazyGridState, content: LazyGridScope.() -> Unit) {
    HoverScrollbarBox(gridState) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(TagTileMinWidth),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PlatformHorizontalPadding,
                end = PlatformHorizontalPadding,
                top = 12.dp,
                bottom = 28.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@Composable
private fun CategoryHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = DesktopColors.TextGray)
    }
}

private fun tagColor(index: Int): Color = TagColors[index % TagColors.size]
