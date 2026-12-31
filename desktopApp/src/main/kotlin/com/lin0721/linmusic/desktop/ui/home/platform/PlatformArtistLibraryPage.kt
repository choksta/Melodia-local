package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilterOption
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.Check
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LoadMoreError
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState

private const val ARTIST_LOAD_MORE_THRESHOLD = 8

// QQ 歌手库：地区胶囊横滑 + 性别/曲风/首字母下拉 + 圆形头像网格
@Composable
internal fun PlatformArtistLibraryPage(
    uiState: PlatformArtistLibraryUiState,
    gridState: LazyGridState,
    onUpdateQuery: ((UnifiedArtistQuery) -> UnifiedArtistQuery) -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onArtistClick: (UnifiedArtist) -> Unit,
    modifier: Modifier = Modifier
) {
    when (uiState) {
        PlatformArtistLibraryUiState.Loading -> HomeTabLoading(modifier)
        PlatformArtistLibraryUiState.Disabled -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PlatformMessages.searchDisabledError(MusicPlatform.QQ), color = DesktopColors.TextGray)
        }
        PlatformArtistLibraryUiState.Empty -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(S.home.emptyContent, color = DesktopColors.TextGray)
        }
        is PlatformArtistLibraryUiState.Error -> HomeTabError(uiState.message, onRetry, modifier)
        is PlatformArtistLibraryUiState.Success -> {
            val nearEnd by remember(gridState, uiState.hasMore, uiState.isLoadingMore, uiState.isLoadingList, uiState.loadMoreError) {
                derivedStateOf {
                    val info = gridState.layoutInfo
                    val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    uiState.hasMore && !uiState.isLoadingList && !uiState.isLoadingMore && uiState.loadMoreError == null &&
                        info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - ARTIST_LOAD_MORE_THRESHOLD
                }
            }
            LaunchedEffect(nearEnd, uiState.artists.size) {
                if (nearEnd) onLoadMore()
            }

            Column(modifier.fillMaxSize()) {
                // 第一行：地区胶囊
                if (uiState.filters.areas.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                        contentPadding = PaddingValues(horizontal = PlatformHorizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(uiState.filters.areas, key = { it.id }) { option ->
                            PlatformFilterChip(
                                text = option.name,
                                selected = option.id == uiState.query.area,
                                onClick = { onUpdateQuery { q -> q.copy(area = option.id) } }
                            )
                        }
                    }
                }
                // 第二行：性别 / 曲风 / 首字母下拉 + 总数
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PlatformHorizontalPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ArtistFilterDropdown(
                        label = S.home.artistFilterGender,
                        options = uiState.filters.genders,
                        selectedId = uiState.query.gender,
                        onSelect = { id -> onUpdateQuery { q -> q.copy(gender = id) } }
                    )
                    ArtistFilterDropdown(
                        label = S.home.rankGroupGenre,
                        options = uiState.filters.genres,
                        selectedId = uiState.query.genre,
                        onSelect = { id -> onUpdateQuery { q -> q.copy(genre = id) } }
                    )
                    ArtistFilterDropdown(
                        label = S.home.artistFilterInitial,
                        options = uiState.filters.initials,
                        selectedId = uiState.query.initial,
                        onSelect = { id -> onUpdateQuery { q -> q.copy(initial = id) } }
                    )
                    Spacer(Modifier.weight(1f))
                    if (uiState.total > 0) {
                        Text(
                            text = S.home.artistCount(uiState.total),
                            color = DesktopColors.TextGray,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }

                // 网格区域（切筛选时筛选行不动）
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        uiState.isLoadingList -> HomeTabLoading()
                        uiState.listError != null -> HomeTabError(uiState.listError.orEmpty(), onRetry)
                        uiState.artists.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(S.home.emptyContent, color = DesktopColors.TextGray)
                        }
                        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                            val columns = when {
                                maxWidth >= 960.dp -> 9
                                maxWidth >= 820.dp -> 8
                                maxWidth >= 680.dp -> 7
                                else -> 6
                            }
                            HoverScrollbarBox(gridState) {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Fixed(columns),
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = PlatformHorizontalPadding,
                                        end = PlatformHorizontalPadding,
                                        top = 12.dp,
                                        bottom = 28.dp
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    items(
                                        items = uiState.artists,
                                        key = { it.id?.canonical ?: it.name }
                                    ) { artist ->
                                        ArtistAvatarTile(artist = artist, onClick = { onArtistClick(artist) })
                                    }
                                    if (uiState.isLoadingMore) {
                                        item(key = "artist_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(24.dp))
                                            }
                                        }
                                    }
                                    uiState.loadMoreError?.let { msg ->
                                        item(key = "artist_load_more_error", span = { GridItemSpan(maxLineSpan) }) {
                                            LoadMoreError(msg, onRetryLoadMore)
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
}

@Composable
private fun ArtistFilterDropdown(
    label: String,
    options: List<UnifiedArtistFilterOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit
) {
    if (options.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val fallbackAll = S.home.filterAll
    val selectedName = remember(options, selectedId, fallbackAll) {
        options.firstOrNull { it.id == selectedId }?.name ?: fallbackAll
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (hovered) DesktopColors.Overlay.copy(alpha = 0.16f) else DesktopColors.CardSurface.copy(alpha = 0.85f))
                .hoverable(interaction)
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = label, color = DesktopColors.TextGray, fontSize = 12.sp, maxLines = 1)
            Text(text = selectedName, color = DesktopColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Icon(MelodiaIcons.ChevronDown, contentDescription = label, tint = DesktopColors.TextGray, modifier = Modifier.size(14.dp))
        }
        DesktopMenu(expanded = expanded, onDismiss = { expanded = false }) {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    MenuItem(
                        text = option.name,
                        onClick = {
                            expanded = false
                            onSelect(option.id)
                        },
                        trailing = if (option.id == selectedId) {
                            { Icon(MelodiaIcons.Check, null, tint = DesktopColors.Accent, modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistAvatarTile(
    artist: UnifiedArtist,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PlatformInnerRadius))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Cover(
            url = artist.avatarUrl,
            size = 104.dp,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
        )
        Text(
            text = artist.name,
            color = DesktopColors.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
