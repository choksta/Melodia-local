package com.lin0721.linmusic.desktop.ui.listendata

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.feature.listendata.ui.ListenDataContent
import com.lin0721.linmusic.feature.listendata.ui.ListenDataUiState
import com.lin0721.linmusic.feature.listendata.ui.ListenDataViewModel
import com.lin0721.linmusic.feature.listendata.ui.ListenTab

private const val TOP_BAR_SOLID_SCROLL_PX = 200

@Composable
fun ListenDataPage(
    viewModel: ListenDataViewModel,
    controller: PlaybackController,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val nowPlaying by controller.nowPlaying.collectAsState()
    val strings = S.social.listenData
    val motion = LocalUiMotion.current

    var lastScrollSolid by remember { mutableStateOf(false) }
    val showHero = when (uiState.content) {
        is ListenDataContent.Today, is ListenDataContent.Period, is ListenDataContent.Year -> true
        ListenDataContent.Loading, is ListenDataContent.Error -> false
    }
    LaunchedEffect(showHero) {
        if (!showHero) lastScrollSolid = false
    }

    val topBarSolid = !showHero || lastScrollSolid
    val topBarBg by animateColorAsState(
        targetValue = if (topBarSolid) DesktopColors.PageFill else Color.Transparent,
        animationSpec = uiTween(260),
        label = "listenTopBarBg"
    )

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = uiState,
            transitionSpec = {
                val direction = when {
                    targetState.selectedTab != initialState.selectedTab ->
                        if (targetState.selectedTab.ordinal >= initialState.selectedTab.ordinal) 1 else -1
                    targetState.currentOffset != initialState.currentOffset ->
                        if (targetState.currentOffset >= initialState.currentOffset) 1 else -1
                    else -> 1
                }
                val enter = slideInHorizontally(motion.tween(300)) { fullWidth -> direction * fullWidth / 12 } + fadeIn(motion.tween(240))
                val exit = slideOutHorizontally(motion.tween(260)) { fullWidth -> -direction * fullWidth / 12 } + fadeOut(motion.tween(180))
                motion.transform(enter togetherWith exit)
            },
            contentKey = { it.selectedTab to it.content },
            label = "listenDataTab"
        ) { state ->
            when (val content = state.content) {
                ListenDataContent.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DesktopColors.Accent)
                }
                is ListenDataContent.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(content.message, color = DesktopColors.TextGray)
                        DialogButton(S.common.retry, onClick = viewModel::retry)
                    }
                }
                is ListenDataContent.Today -> TodayScrollBody(
                    state = content,
                    totalSeconds = state.totalSeconds,
                    currentSongId = nowPlaying?.songId,
                    onPlayAt = viewModel::playSongAt,
                    onScrollSolidChange = { lastScrollSolid = it }
                )
                is ListenDataContent.Period -> PeriodScrollBody(
                    state = content,
                    uiState = state,
                    currentSongId = nowPlaying?.songId,
                    onPrev = viewModel::prevPeriod,
                    onNext = viewModel::nextPeriod,
                    onPlayAt = viewModel::playSongAt,
                    onPlayHighlight = viewModel::playHighlight,
                    onScrollSolidChange = { lastScrollSolid = it }
                )
                is ListenDataContent.Year -> YearScrollBody(
                    state = content,
                    totalSeconds = state.totalSeconds,
                    onScrollSolidChange = { lastScrollSolid = it }
                )
            }
        }

        val topBarContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ListenDataPagePadding, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                TabBar(
                    tabs = ListenTab.entries,
                    selected = uiState.selectedTab,
                    label = { it.localizedLabel(strings) },
                    onSelect = viewModel::selectTab
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(topBarBg)
        ) {
            if (showHero && !lastScrollSolid) {
                ImmersiveTheme { topBarContent() }
            } else {
                topBarContent()
            }
        }
    }
}

@Composable
private fun PeriodScrollBody(
    state: ListenDataContent.Period,
    uiState: ListenDataUiState,
    currentSongId: Long?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onPlayHighlight: (Long) -> Unit,
    onScrollSolidChange: (Boolean) -> Unit
) {
    val navigator = LocalDesktopNavigator.current
    val listState = rememberLazyListState()
    val isSolid by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > TOP_BAR_SOLID_SCROLL_PX }
    }
    LaunchedEffect(isSolid) { onScrollSolidChange(isSolid) }

    val report = state.report
    val rankSongs = state.rank?.songs.orEmpty()
    val isEmpty = (report == null || report.isEmpty) && rankSongs.isEmpty()
    var songsExpanded by remember(state.offset, uiState.selectedTab) { mutableStateOf(false) }

    val pageKey = "${uiState.selectedTab}_${state.offset}"
    val fadeColor = DesktopColors.Pane

    HoverScrollbarBox(listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "hero_$pageKey") {
                ListenDataPeriodHero(
                    state = state,
                    canPrev = uiState.canPrev,
                    canNext = uiState.canNext,
                    onPrev = onPrev,
                    onNext = onNext,
                    onHeroHeightBottomColor = fadeColor
                )
            }
            if (!isEmpty && report != null) {
                val hasDaily = report.dailyDurations.isNotEmpty()
                val hasHighlights = report.highlights.isNotEmpty()
                if (hasDaily || hasHighlights) {
                    item(key = "row_daily_hl_$pageKey") {
                        val enter = rememberSectionEnterProgress("daily_$pageKey")
                        TwoColumnRow(
                            left = if (hasDaily) {
                                {
                                    DailyDurationSection(
                                        report = report,
                                        dailyAverageMinutes = state.dailyAverageMinutes,
                                        vsPreviousPercent = state.vsPreviousPercent,
                                        enterProgress = enter
                                    )
                                }
                            } else null,
                            right = if (hasHighlights) {
                                {
                                    HighlightSection(
                                        highlights = report.highlights,
                                        periodLabel = state.periodLabel,
                                        onPlayHighlight = onPlayHighlight
                                    )
                                }
                            } else null
                        )
                    }
                }

                val hasSongs = rankSongs.isNotEmpty()
                val hasPeriods = report.timePeriods.isNotEmpty()
                if (hasSongs || hasPeriods) {
                    item(key = "row_songs_ring_$pageKey") {
                        val enter = rememberSectionEnterProgress("ring_$pageKey")
                        TwoColumnRow(
                            left = if (hasSongs) {
                                {
                                    TopSongsSection(
                                        songs = rankSongs,
                                        currentSongId = currentSongId,
                                        expanded = songsExpanded,
                                        onToggleExpand = { songsExpanded = !songsExpanded },
                                        onPlayAt = onPlayAt,
                                        onPlayAll = { onPlayAt(0) }
                                    )
                                }
                            } else null,
                            right = if (hasPeriods) {
                                {
                                    TimePeriodSection(
                                        periods = report.timePeriods,
                                        enterProgress = enter
                                    )
                                }
                            } else null
                        )
                    }
                }

                val hasArtists = report.topArtists.isNotEmpty()
                val hasTaste = report.genreName.isNotBlank() ||
                    report.ageLabel.isNotBlank() ||
                    report.languageName.isNotBlank() ||
                    report.podcastMinutes > 0 ||
                    report.podcastEpisodes > 0 ||
                    report.vipItems.isNotEmpty()
                if (hasArtists || hasTaste) {
                    item(key = "row_artists_taste_$pageKey") {
                        TwoColumnRow(
                            left = if (hasArtists) {
                                {
                                    TopArtistsSection(
                                        artists = report.topArtists,
                                        onArtistClick = { navigator.openArtist(it.id, it.name) }
                                    )
                                }
                            } else null,
                            right = if (hasTaste) {
                                { TasteSection(report = report) }
                            } else null
                        )
                    }
                }

                if (report.friendsListening.isNotEmpty() || report.friendKeywords.isNotEmpty()) {
                    item(key = "friends_$pageKey") {
                        FriendsSection(
                            friends = report.friendsListening,
                            keywords = report.friendKeywords,
                            modifier = Modifier.padding(horizontal = ListenDataPagePadding, vertical = 20.dp)
                        )
                    }
                }
            } else if (!isEmpty && rankSongs.isNotEmpty()) {
                // 仅排行接口成功时仍展示常听歌曲列表
                item(key = "songs_only_$pageKey") {
                    TopSongsSection(
                        songs = rankSongs,
                        currentSongId = currentSongId,
                        expanded = songsExpanded,
                        onToggleExpand = { songsExpanded = !songsExpanded },
                        onPlayAt = onPlayAt,
                        onPlayAll = { onPlayAt(0) },
                        modifier = Modifier.padding(horizontal = ListenDataPagePadding, vertical = 20.dp)
                    )
                }
            }

            item(key = "footer_$pageKey") {
                TotalFooter(totalSeconds = uiState.totalSeconds)
            }
        }
    }
}

@Composable
private fun TodayScrollBody(
    state: ListenDataContent.Today,
    totalSeconds: Long,
    currentSongId: Long?,
    onPlayAt: (Int) -> Unit,
    onScrollSolidChange: (Boolean) -> Unit
) {
    val listState = rememberLazyListState()
    val isSolid by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > TOP_BAR_SOLID_SCROLL_PX }
    }
    LaunchedEffect(isSolid) { onScrollSolidChange(isSolid) }

    HoverScrollbarBox(listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "today_hero") {
                ListenDataTodayHero(
                    songs = state.songs,
                    fadeToColor = DesktopColors.Pane
                )
            }
            if (state.songs.isNotEmpty()) {
                item(key = "today_songs") {
                    TodaySongsSection(
                        songs = state.songs,
                        currentSongId = currentSongId,
                        onPlayAt = onPlayAt,
                        onPlayAll = { onPlayAt(0) },
                        modifier = Modifier.padding(horizontal = ListenDataPagePadding, vertical = 20.dp)
                    )
                }
            }
            item(key = "today_footer") {
                TotalFooter(totalSeconds = totalSeconds)
            }
        }
    }
}

@Composable
private fun YearScrollBody(
    state: ListenDataContent.Year,
    totalSeconds: Long,
    onScrollSolidChange: (Boolean) -> Unit
) {
    val listState = rememberLazyListState()
    val isSolid by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > TOP_BAR_SOLID_SCROLL_PX }
    }
    LaunchedEffect(isSolid) { onScrollSolidChange(isSolid) }

    HoverScrollbarBox(listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "year_hero") {
                ListenDataYearHero(
                    state = state,
                    fadeToColor = DesktopColors.Pane
                )
            }
            if (state.stats.isNotEmpty()) {
                item(key = "year_bars") {
                    val enter = rememberSectionEnterProgress("year_${state.displayYear}")
                    YearlyStatsSection(
                        stats = state.stats,
                        displayYear = state.displayYear,
                        enterProgress = enter,
                        modifier = Modifier.padding(horizontal = ListenDataPagePadding, vertical = 24.dp)
                    )
                }
            }
            item(key = "year_footer") {
                TotalFooter(totalSeconds = totalSeconds)
            }
        }
    }
}

@Composable
private fun TwoColumnRow(
    left: (@Composable () -> Unit)?,
    right: (@Composable () -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ListenDataPagePadding, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (left != null && right != null) {
            Box(Modifier.weight(1.4f)) { left() }
            Box(Modifier.weight(1f)) { right() }
        } else if (left != null) {
            Box(Modifier.fillMaxWidth()) { left() }
        } else if (right != null) {
            Box(Modifier.fillMaxWidth()) { right() }
        } else {
            Spacer(Modifier.height(0.dp))
        }
    }
}
