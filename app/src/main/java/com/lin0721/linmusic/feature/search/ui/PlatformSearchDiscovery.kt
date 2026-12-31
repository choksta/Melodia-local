package com.lin0721.linmusic.feature.search.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.AntiFlickerCoverImage
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaGridColumns
import com.lin0721.linmusic.feature.home.ui.withCoverParam
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.HotSearchBoard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val HotTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

// 酷狗按榜分页签，QQ 是一个带封面的热搜列表
@Composable
internal fun PlatformSearchDiscoveryBody(
    platform: MusicPlatform,
    state: DiscoveryUiState.Success,
    onHotSearchClick: (String) -> Unit
) {
    val boards = remember(state.boards) { state.boards.filter { it.items.isNotEmpty() } }
    when {
        boards.isEmpty() && state.hotSearches.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(icon = MelodiaIcons.Search, title = S.home.emptyContent)
        }
        platform == MusicPlatform.QQ -> HotSearchList(
            items = state.hotSearches,
            columns = rememberMelodiaGridColumns(compact = 1, expandedPortrait = 2, expandedLandscape = 2),
            withCover = true,
            onClick = onHotSearchClick,
            header = { HotSearchHeader(state.updatedAt) }
        )
        boards.size > 1 -> HotSearchBoards(boards, onHotSearchClick)
        else -> HotSearchList(
            items = boards.firstOrNull()?.items ?: state.hotSearches,
            columns = rememberBoardColumns(),
            withCover = false,
            onClick = onHotSearchClick
        )
    }
}

@Composable
private fun rememberBoardColumns(): Int =
    rememberMelodiaGridColumns(compact = 1, expandedPortrait = 2, expandedLandscape = 3)

@Composable
private fun HotSearchBoards(boards: List<HotSearchBoard>, onHotSearchClick: (String) -> Unit) {
    val columns = rememberBoardColumns()
    val pagerState = rememberPagerState { boards.size }
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize()) {
        UnderlineTabRow(
            items = remember(boards) { boards.map { it.name } },
            selectedIndex = pagerState.currentPage,
            onSelected = { page ->
                scope.launch {
                    if (motion.enabled) pagerState.animateScrollToPage(page) else pagerState.scrollToPage(page)
                }
            },
            modifier = Modifier.padding(top = MelodiaSpacing.xs)
        )
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
            HotSearchList(
                items = boards[page].items,
                columns = columns,
                withCover = false,
                onClick = onHotSearchClick
            )
        }
    }
}

// 多列时按列往下排：第一列 1 到 10，第二列 11 到 20
@Composable
private fun HotSearchList(
    items: List<HotSearch>,
    columns: Int,
    withCover: Boolean,
    onClick: (String) -> Unit,
    header: (@Composable () -> Unit)? = null
) {
    val rows = (items.size + columns - 1) / columns
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MelodiaSpacing.md,
            end = MelodiaSpacing.md,
            top = MelodiaSpacing.sm,
            bottom = LocalBottomOverlayInset.current + MelodiaSpacing.md
        )
    ) {
        if (header != null) item(key = "header") { header() }
        items(count = rows, key = { it }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                repeat(columns) { column ->
                    val index = column * rows + row
                    val item = items.getOrNull(index)
                    if (item == null) {
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        HotSearchItemRow(
                            rank = index + 1,
                            item = item,
                            withCover = withCover,
                            onClick = { onClick(item.keyword) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HotSearchHeader(updatedAt: Long) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = MelodiaSpacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = S.search.hotSearchHeader,
            color = MelodiaColors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        if (updatedAt > 0L) {
            val time = remember(updatedAt) {
                Instant.ofEpochMilli(updatedAt).atZone(ZoneId.systemDefault()).format(HotTimeFormatter)
            }
            Text(text = S.search.hotSearchUpdatedAt(time), color = MelodiaColors.TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun HotSearchItemRow(
    rank: Int,
    item: HotSearch,
    withCover: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isTop = rank <= 3
    Row(
        modifier = modifier
            .pressable(MelodiaPress.Row, onClick = onClick)
            .heightIn(min = if (withCover) 64.dp else 46.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = rank.toString(),
            color = if (isTop) MelodiaColors.AccentText else MelodiaColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = if (isTop) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.width(30.dp)
        )
        if (withCover) {
            AntiFlickerCoverImage(
                url = item.coverUrl.orEmpty().withCoverParam("200y200"),
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(RadiusCompact))
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column {
            Text(
                text = item.keyword,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = if (withCover) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (withCover && item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}
