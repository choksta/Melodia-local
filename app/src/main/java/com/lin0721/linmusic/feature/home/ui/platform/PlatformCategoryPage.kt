package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.withCoverParam
import com.lin0721.linmusic.feature.music.ui.KUGOU_SCENE_CATEGORY_NAME
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState
import com.lin0721.linmusic.feature.music.ui.PlatformMusicUiState
import com.lin0721.linmusic.feature.music.ui.PlatformRadioStatus
import com.lin0721.linmusic.feature.music.ui.PlatformRadioUiState
import com.lin0721.linmusic.feature.music.ui.PlatformSceneUiState
import com.lin0721.linmusic.feature.search.domain.PlaylistTag
import com.lin0721.linmusic.feature.search.ui.PlaylistTagGroup

internal const val QQ_CAT_TAB_PLAYLIST = 0
internal const val QQ_CAT_TAB_ARTIST = 1
internal const val QQ_CAT_TAB_RADIO = 2

private class TagEntry(val tag: PlaylistTag, val onClick: () -> Unit)

@Composable
internal fun PlatformCategoryPage(
    platform: MusicPlatform,
    uiState: PlatformMusicUiState,
    sceneUiState: PlatformSceneUiState,
    remainingSceneTags: (List<UnifiedPlaylistTag>) -> List<UnifiedPlaylistTag>,
    radioUiState: PlatformRadioUiState,
    radioStatus: PlatformRadioStatus,
    artistLibraryUiState: PlatformArtistLibraryUiState,
    kugouRadioSelected: Boolean,
    onKugouRadioSelected: (Boolean) -> Unit,
    qqCategoryTab: Int,
    onQqCategoryTabSelected: (Int) -> Unit,
    listState: LazyListState,
    radioGridState: LazyGridState,
    artistGridState: LazyGridState,
    onSelectCategory: (Int) -> Unit,
    onLoadCovers: (Int) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit,
    onOpenScene: (UnifiedScene) -> Unit,
    onRadioSelectGroup: (Int) -> Unit,
    onRadioTogglePlay: (UnifiedRadioStation) -> Unit,
    onRadioRetry: () -> Unit,
    onArtistUpdateQuery: ((UnifiedArtistQuery) -> UnifiedArtistQuery) -> Unit,
    onArtistClick: (UnifiedArtist) -> Unit,
    onArtistLoadMore: () -> Unit,
    onArtistRetryLoadMore: () -> Unit,
    onArtistRetry: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()
    val tabModifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
    val radioGrid: @Composable (Modifier) -> Unit = { gridModifier ->
        PlatformRadioGrid(
            platform = platform,
            density = density,
            uiState = radioUiState,
            status = radioStatus,
            gridState = radioGridState,
            onSelectGroup = onRadioSelectGroup,
            onTogglePlay = onRadioTogglePlay,
            onRetry = onRadioRetry,
            modifier = gridModifier
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
    ) {
        LookaheadScope {
            CompositionLocalProvider(LocalHomeLookaheadScope provides this) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (platform == MusicPlatform.QQ) {
                        PlatformSectionTabRow(
                            items = listOf(S.home.kindPlaylist, S.localMusic.tabArtists, S.home.radioTab),
                            selectedIndex = qqCategoryTab,
                            onSelected = onQqCategoryTabSelected,
                            modifier = tabModifier
                        )
                        PlatformContentSwitch(
                            targetState = qqCategoryTab,
                            contentKey = { it },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) { tab ->
                            when (tab) {
                                QQ_CAT_TAB_ARTIST -> PlatformArtistLibrarySection(
                                    density = density,
                                    uiState = artistLibraryUiState,
                                    gridState = artistGridState,
                                    onUpdateQuery = onArtistUpdateQuery,
                                    onArtistClick = onArtistClick,
                                    onLoadMore = onArtistLoadMore,
                                    onRetryLoadMore = onArtistRetryLoadMore,
                                    onRetry = onArtistRetry,
                                    modifier = Modifier.fillMaxSize()
                                )
                                QQ_CAT_TAB_RADIO -> radioGrid(Modifier.fillMaxSize())
                                else -> CategoryStateContent(platform, uiState, onRetry, Modifier.fillMaxSize()) { state ->
                                    QqCategoryGroups(state, density, listState, onLoadCovers, onCategoryClick)
                                }
                            }
                        }
                    } else {
                        val categories = (uiState as? PlatformMusicUiState.Success)?.categories.orEmpty()
                        if (categories.isNotEmpty() || kugouRadioSelected) {
                            val selectedId = (uiState as? PlatformMusicUiState.Success)?.selectedCategoryId
                            PlatformSectionTabRow(
                                items = categories.map { it.name } + S.home.radioTab,
                                selectedIndex = if (kugouRadioSelected) {
                                    categories.size
                                } else {
                                    categories.indexOfFirst { it.id == selectedId }
                                },
                                onSelected = { index ->
                                    onKugouRadioSelected(index == categories.size)
                                    categories.getOrNull(index)?.let { onSelectCategory(it.id) }
                                },
                                modifier = tabModifier
                            )
                        }
                        PlatformContentSwitch(
                            targetState = kugouRadioSelected,
                            contentKey = { it },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) { radio ->
                            if (radio) {
                                radioGrid(Modifier.fillMaxSize())
                            } else {
                                CategoryStateContent(platform, uiState, onRetry, Modifier.fillMaxSize()) { state ->
                                    KugouCategoryContent(
                                        state = state,
                                        sceneState = sceneUiState,
                                        remainingSceneTags = remainingSceneTags,
                                        density = density,
                                        listState = listState,
                                        onLoadCovers = onLoadCovers,
                                        onOpenScene = onOpenScene,
                                        onCategoryClick = onCategoryClick
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryStateContent(
    platform: MusicPlatform,
    uiState: PlatformMusicUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PlatformMusicUiState.Success) -> Unit
) {
    val motion = LocalUiMotion.current
    AnimatedContent(
        targetState = uiState,
        contentKey = { it::class },
        transitionSpec = {
            motion.transform(
                (fadeIn(tween(HomeContentSwitchMs)) + slideInVertically(tween(HomeContentSwitchMs)) { 16 }) togetherWith
                    fadeOut(tween(HomeContentSwitchMs))
            )
        },
        contentAlignment = Alignment.Center,
        label = "platform_category_state",
        modifier = modifier
    ) { state ->
        when (state) {
            is PlatformMusicUiState.Success -> content(state)
            PlatformMusicUiState.Loading -> CenteredBox { LoadingIndicator() }
            PlatformMusicUiState.Disabled -> CenteredBox {
                EmptyState(icon = MelodiaIcons.Library, title = PlatformMessages.searchDisabledError(platform))
            }
            PlatformMusicUiState.Empty -> CenteredBox {
                EmptyState(icon = MelodiaIcons.Library, title = S.home.kugouMusicEmptyCategories)
            }
            is PlatformMusicUiState.Error -> CenteredBox { ErrorContent(message = state.message, onRetry = onRetry) }
        }
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun KugouCategoryContent(
    state: PlatformMusicUiState.Success,
    sceneState: PlatformSceneUiState,
    remainingSceneTags: (List<UnifiedPlaylistTag>) -> List<UnifiedPlaylistTag>,
    density: PlatformHomeDensity,
    listState: LazyListState,
    onLoadCovers: (Int) -> Unit,
    onOpenScene: (UnifiedScene) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit
) {
    LaunchedEffect(state.selectedCategoryId) { onLoadCovers(state.selectedCategoryId) }
    val category = state.categories.firstOrNull { it.id == state.selectedCategoryId }
    val isScene = category?.name == KUGOU_SCENE_CATEGORY_NAME
    // 场景排在标签前面，等它有结果再一起显示，免得列表往下跳
    if (isScene && sceneState == PlatformSceneUiState.Loading) {
        CenteredBox { LoadingIndicator() }
        return
    }
    val children = category?.children.orEmpty()
    val scenes = if (isScene) (sceneState as? PlatformSceneUiState.Success)?.scenes.orEmpty() else emptyList()
    val tags = if (isScene) remainingSceneTags(children) else children
    val entries = scenes.map { scene -> TagEntry(tagOf(scene.displayName, scene.coverUrl)) { onOpenScene(scene) } } +
        tags.map { tag -> TagEntry(tagOf(tag.name, state.covers[tag.id])) { onCategoryClick(tag) } }
    if (entries.isEmpty()) {
        CenteredBox { EmptyState(icon = MelodiaIcons.Library, title = S.home.kugouMusicEmptyCategories) }
        return
    }
    TagEntryList(listState) {
        tagEntryRows(keyPrefix = state.selectedCategoryId, entries = entries, density = density)
    }
}

@Composable
private fun QqCategoryGroups(
    state: PlatformMusicUiState.Success,
    density: PlatformHomeDensity,
    listState: LazyListState,
    onLoadCovers: (Int) -> Unit,
    onCategoryClick: (UnifiedPlaylistTag) -> Unit
) {
    TagEntryList(listState) {
        state.categories.filter { it.children.isNotEmpty() }.forEach { group ->
            item(key = "group_${group.id}") {
                LaunchedEffect(group.id) { onLoadCovers(group.id) }
                Text(
                    text = group.name,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = MelodiaSpacing.sm)
                )
            }
            tagEntryRows(
                keyPrefix = group.id,
                entries = group.children.map { tag ->
                    TagEntry(tagOf(tag.name, state.covers[tag.id])) { onCategoryClick(tag) }
                },
                density = density
            )
        }
    }
}

private fun tagOf(name: String, coverUrl: String?): PlaylistTag =
    PlaylistTag(name = name, coverUrl = coverUrl?.withCoverParam("300y300").orEmpty())

@Composable
private fun TagEntryList(listState: LazyListState, content: LazyListScope.() -> Unit) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = HomeEdgePadding,
            end = HomeEdgePadding,
            top = MelodiaSpacing.sm,
            bottom = LocalBottomOverlayInset.current + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
        content = content
    )
}

// 三张一组，平板一行放多组
private fun LazyListScope.tagEntryRows(keyPrefix: Int, entries: List<TagEntry>, density: PlatformHomeDensity) {
    val groupsPerRow = when (density) {
        PlatformHomeDensity.Compact -> 1
        PlatformHomeDensity.ExpandedPortrait -> 2
        PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 3
    }
    val rows = entries.chunked(3).chunked(groupsPerRow)
    itemsIndexed(rows, key = { index, _ -> "tags_${keyPrefix}_$index" }) { rowIndex, groups ->
        val motion = LocalUiMotion.current
        Row(
            modifier = Modifier.animateItem(
                fadeInSpec = motion.tween(HomeContentSwitchMs),
                placementSpec = null,
                fadeOutSpec = motion.tween(HomeContentSwitchMs)
            ),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            groups.forEachIndexed { index, group ->
                PlaylistTagGroup(
                    tags = group.map { it.tag },
                    groupIndex = rowIndex * groupsPerRow + index,
                    onItemClick = { group[it].onClick() },
                    modifier = Modifier.weight(1f)
                )
            }
            repeat(groupsPerRow - groups.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}
