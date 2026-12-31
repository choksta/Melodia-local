package com.lin0721.linmusic.desktop.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.ui.DiscoveryUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HotTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private val BoardListStatesSaver = Saver<MutableMap<Int, LazyListState>, List<Int>>(
    save = { states ->
        states.flatMap { (idx, state) -> listOf(idx, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
    },
    restore = { saved ->
        saved.chunked(3).associateTo(mutableMapOf()) { (idx, index, offset) -> idx to LazyListState(index, offset) }
    }
)

// 酷狗多榜胶囊页签 + 三列按列下排；QQ 单列标题 + 右侧更新时间 + 两列带封面按列下排
@Composable
internal fun PlatformBrowseContent(
    platform: MusicPlatform,
    state: DiscoveryUiState.Success,
    onHotSearchClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (platform == MusicPlatform.QQ) {
        QqHotSearchContent(
            items = state.hotSearches,
            updatedAt = state.updatedAt,
            onHotSearchClick = onHotSearchClick,
            modifier = modifier
        )
    } else {
        KugouHotSearchContent(
            platform = platform,
            state = state,
            onHotSearchClick = onHotSearchClick,
            modifier = modifier
        )
    }
}

@Composable
private fun KugouHotSearchContent(
    platform: MusicPlatform,
    state: DiscoveryUiState.Success,
    onHotSearchClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val boards = state.boards
    var selectedBoardIndex by rememberSaveable(platform) { mutableIntStateOf(0) }
    val safeIndex = if (boards.isNotEmpty()) selectedBoardIndex.coerceIn(0, boards.lastIndex) else 0
    val boardStates = rememberSaveable(platform, saver = BoardListStatesSaver) { mutableMapOf<Int, LazyListState>() }
    val listState = boardStates.getOrPut(safeIndex) { LazyListState() }
    val activeItems = if (boards.isNotEmpty()) boards[safeIndex].items else state.hotSearches

    Column(modifier.fillMaxSize()) {
        if (boards.size > 1) {
            TabBar(
                tabs = boards.indices.toList(),
                selected = safeIndex,
                label = { boards[it].name },
                onSelect = { selectedBoardIndex = it },
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        HoverScrollbarBox(listState, Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)
            ) {
                item(key = "kugou_hot_cols_$safeIndex") {
                    if (activeItems.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Text(S.home.emptyContent, color = DesktopColors.TextGray)
                        }
                    } else {
                        HotSearchTextColumns(
                            items = activeItems,
                            columns = 3,
                            onClick = onHotSearchClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HotSearchTextColumns(
    items: List<HotSearch>,
    columns: Int,
    onClick: (String) -> Unit
) {
    val perColumn = (items.size + columns - 1) / columns
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Top
    ) {
        for (col in 0 until columns) {
            val start = col * perColumn
            val slice = if (start < items.size) items.subList(start, (start + perColumn).coerceAtMost(items.size)) else emptyList()
            Column(Modifier.weight(1f)) {
                slice.forEachIndexed { idx, hot ->
                    val rank = start + idx + 1
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onClick(hot.keyword) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$rank",
                            color = if (rank <= 3) DesktopColors.AccentText else DesktopColors.TextGray,
                            style = numericTextStyle(),
                            fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 14.sp,
                            modifier = Modifier.width(30.dp)
                        )
                        Text(
                            text = hot.keyword,
                            color = DesktopColors.TextPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QqHotSearchContent(
    items: List<HotSearch>,
    updatedAt: Long,
    onHotSearchClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val updatedTime = remember(updatedAt) {
        if (updatedAt <= 0L) "" else Instant.ofEpochMilli(updatedAt).atZone(ZoneId.systemDefault()).format(HotTimeFormatter)
    }
    HoverScrollbarBox(listState, modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "qq_hot_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PageTitle(S.search.hotSearchHeader)
                    if (updatedTime.isNotEmpty()) {
                        Text(
                            text = S.search.hotSearchUpdatedAt(updatedTime),
                            color = DesktopColors.TextGray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            item(key = "qq_hot_cols") {
                if (items.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Text(S.home.emptyContent, color = DesktopColors.TextGray)
                    }
                } else {
                    val half = (items.size + 1) / 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        for (col in 0..1) {
                            val start = col * half
                            val slice = if (start < items.size) items.subList(start, (start + half).coerceAtMost(items.size)) else emptyList()
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                slice.forEachIndexed { idx, hot ->
                                    QqHotSearchRow(
                                        rank = start + idx + 1,
                                        item = hot,
                                        onClick = { onHotSearchClick(hot.keyword) }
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
private fun QqHotSearchRow(
    rank: Int,
    item: HotSearch,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "$rank",
            color = if (rank <= 3) DesktopColors.AccentText else DesktopColors.TextGray,
            style = numericTextStyle(),
            fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
            fontSize = 14.sp,
            modifier = Modifier.width(22.dp)
        )
        Cover(
            url = item.coverUrl,
            size = 48.dp,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.size(48.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.keyword,
                color = DesktopColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    color = DesktopColors.TextGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
