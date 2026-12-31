package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilterOption
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState
import kotlinx.coroutines.flow.distinctUntilChanged

// 首字母有 27 项，不限高会撑满屏幕
private val FilterMenuMaxHeight = 48.dp * 7

// QQ 歌手库：筛选行固定不动，下方惰性头像网格支持分页加载
@Composable
internal fun PlatformArtistLibrarySection(
    density: PlatformHomeDensity,
    uiState: PlatformArtistLibraryUiState,
    gridState: LazyGridState,
    onUpdateQuery: ((UnifiedArtistQuery) -> UnifiedArtistQuery) -> Unit,
    onArtistClick: (UnifiedArtist) -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    PlatformContentSwitch(
        targetState = uiState,
        contentKey = { it::class },
        modifier = modifier.fillMaxSize()
    ) { state ->
        when (state) {
            PlatformArtistLibraryUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
            PlatformArtistLibraryUiState.Disabled -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Person, title = PlatformMessages.searchDisabledError(MusicPlatform.QQ))
            }
            PlatformArtistLibraryUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Person, title = h.emptyContent)
            }
            is PlatformArtistLibraryUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ErrorContent(message = state.message, onRetry = onRetry)
            }
            is PlatformArtistLibraryUiState.Success -> {
                val filters = state.filters
                val query = state.query
                val columns = when (density) {
                    PlatformHomeDensity.Compact -> 4
                    PlatformHomeDensity.ExpandedPortrait -> 6
                    PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 8
                }

                LaunchedEffect(gridState, state.hasMore, state.isLoadingMore, state.isLoadingList, state.loadMoreError, state.artists.size) {
                    if (!state.hasMore || state.isLoadingMore || state.isLoadingList || state.loadMoreError != null) {
                        return@LaunchedEffect
                    }
                    snapshotFlow {
                        val info = gridState.layoutInfo
                        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                        info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - columns * 2
                    }
                        .distinctUntilChanged()
                        .collect { nearEnd -> if (nearEnd) onLoadMore() }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    if (filters.areas.isNotEmpty()) {
                        val areaIndex = filters.areas.indexOfFirst { it.id == query.area }.coerceAtLeast(0)
                        PlatformMiniChipRow(
                            items = filters.areas.map { it.name },
                            selectedIndex = areaIndex,
                            onSelected = { idx ->
                                filters.areas.getOrNull(idx)?.let { opt ->
                                    onUpdateQuery { it.copy(area = opt.id) }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = HomeEdgePadding, vertical = 4.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = HomeEdgePadding,
                                vertical = if (density == PlatformHomeDensity.Compact) 0.dp else 6.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (filters.genders.isNotEmpty()) {
                            ArtistFilterDropdown(
                                label = h.artistFilterGender,
                                options = filters.genders,
                                selectedId = query.gender,
                                onSelect = { id -> onUpdateQuery { it.copy(gender = id) } }
                            )
                        }
                        if (filters.genres.isNotEmpty()) {
                            ArtistFilterDropdown(
                                label = h.rankGroupGenre,
                                options = filters.genres,
                                selectedId = query.genre,
                                onSelect = { id -> onUpdateQuery { it.copy(genre = id) } }
                            )
                        }
                        if (filters.initials.isNotEmpty()) {
                            ArtistFilterDropdown(
                                label = h.artistFilterInitial,
                                options = filters.initials,
                                selectedId = query.initial,
                                onSelect = { id -> onUpdateQuery { it.copy(initial = id) } }
                            )
                        }
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            if (state.total > 0 && density != PlatformHomeDensity.Compact) {
                                Text(
                                    text = h.artistCount(state.total),
                                    color = MelodiaColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    PlatformContentSwitch(
                        targetState = state,
                        contentKey = { it.listPane() },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) { pane ->
                        when {
                            pane.isLoadingList -> Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator()
                            }
                            pane.listError != null -> Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ErrorContent(message = pane.listError.orEmpty(), onRetry = onRetry)
                            }
                            pane.artists.isEmpty() -> Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                EmptyState(icon = MelodiaIcons.Person, title = h.emptyContent)
                            }
                            else -> LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = HomeEdgePadding,
                                    end = HomeEdgePadding,
                                    top = 10.dp,
                                    bottom = LocalBottomOverlayInset.current + 24.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(
                                    items = pane.artists,
                                    key = { artist -> artist.id?.canonical ?: artist.name }
                                ) { artist ->
                                    ArtistAvatarCell(
                                        artist = artist,
                                        onClick = { onArtistClick(artist) },
                                        modifier = Modifier.homeReflowBounds()
                                    )
                                }
                                if (pane.isLoadingMore) {
                                    item(key = "artist_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                color = MelodiaColors.Accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                                pane.loadMoreError?.let { message ->
                                    item(key = "artist_load_more_error", span = { GridItemSpan(maxLineSpan) }) {
                                        LoadMoreError(message = message, onRetry = onRetryLoadMore)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// 筛选行下方显示哪种内容：加载、出错、空、列表
private fun PlatformArtistLibraryUiState.Success.listPane(): Int = when {
    isLoadingList -> 0
    listError != null -> 1
    artists.isEmpty() -> 2
    else -> 3
}

@Composable
private fun ArtistFilterDropdown(
    label: String,
    options: List<UnifiedArtistFilterOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = options.firstOrNull { it.id == selectedId }?.name.orEmpty()
    val isCompact = rememberPlatformHomeDensity() == PlatformHomeDensity.Compact

    Box {
        Box(
            modifier = Modifier
                .heightIn(min = if (isCompact) 40.dp else 32.dp)
                .clickable(role = Role.DropdownList) { expanded = true },
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MelodiaColors.Overlay.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (selectedName.isNotBlank()) "$label $selectedName" else label,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = MelodiaIcons.ChevronDown,
                    contentDescription = null,
                    tint = MelodiaColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = FilterMenuMaxHeight)
        ) {
            options.forEach { option ->
                val selected = option.id == selectedId
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.name,
                            color = if (selected) MelodiaColors.AccentText else MelodiaColors.TextPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun ArtistAvatarCell(
    artist: UnifiedArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 104.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(MelodiaColors.CoverPlaceholder)
        ) {
            PlatformCoverImage(
                url = artist.avatarUrl,
                contentDescription = artist.name,
                cornerRadius = 52.dp,
                sizeParam = "200y200",
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            text = artist.name,
            color = MelodiaColors.TextPrimary,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
