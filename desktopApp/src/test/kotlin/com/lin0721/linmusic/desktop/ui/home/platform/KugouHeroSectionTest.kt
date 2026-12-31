package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class KugouHeroSectionTest {

    private fun track(index: Int) = UnifiedTrack(
        id = TrackId.of(MusicPlatform.KUGOU, "hash$index"),
        name = "歌曲$index",
        durationMs = 200_000L,
        kugouMeta = KugouTrackMeta(hash = "hash$index", climaxStartMs = 5_000L, climaxEndMs = 35_000L)
    )

    private fun render(isWide: Boolean, dailyColumns: Int, width: Int, songs: List<QueueItem>): IntSize {
        var size = IntSize.Zero
        val scene = ImageComposeScene(width, 900, Density(1f)) {
            KugouHeroSection(
                isWide = isWide,
                dailyColumns = dailyColumns,
                dailySongs = List(30) { UnifiedDailySong(track(it)) },
                styleState = PlatformStyleRecommendUiState.Loading,
                fmState = PlatformPersonalFmUiState(
                    isLoggedIn = true,
                    isActive = songs.isNotEmpty(),
                    isPlaying = true,
                    modes = PersonalFmMode.modesOf(MusicPlatform.KUGOU),
                    selectedMode = PersonalFmMode.KUGOU_NORMAL,
                    songs = songs
                ),
                isFmLiked = false,
                positionFlow = MutableStateFlow(12_000L),
                durationFlow = MutableStateFlow(200_000L),
                onOpenDaily = {},
                onPlayDaily = {},
                onSelectStyleTag = {},
                onRetryStyle = {},
                onPlayStyleSong = {},
                onPlayOrToggleFm = {},
                onDislikeFm = {},
                onToggleLikeFm = {},
                onNextFm = {},
                onSkipFmTo = {},
                onSelectFmMode = {},
                modifier = Modifier.width(width.dp).onSizeChanged { size = it }
            )
        }
        try {
            repeat(3) { scene.render(it * 16_000_000L) }
        } finally {
            scene.close()
        }
        return size
    }

    // 竖卡与每日推荐按固有高度等高，子组件不能用需要二次测量的布局
    @Test
    fun `宽屏有歌和没歌时都能完成等高布局`() {
        val songs = List(3) { QueueItem.fromUnified(track(it)) }
        for (current in listOf(emptyList(), songs.take(1), songs)) {
            assertTrue(render(isWide = true, dailyColumns = 1, width = 800, songs = current).height > 0)
            assertTrue(render(isWide = true, dailyColumns = 2, width = 1100, songs = current).height > 0)
        }
    }

    @Test
    fun `窄屏横条正常布局`() {
        val songs = List(3) { QueueItem.fromUnified(track(it)) }
        assertTrue(render(isWide = false, dailyColumns = 1, width = 600, songs = songs).height > 0)
    }

    @Test
    fun `每日推荐展开收起途中竖卡高度不变`() {
        val expandState = MutableTransitionState(false)
        val fmHeights = mutableSetOf<Int>()
        var heroHeight = 0
        val scene = ImageComposeScene(1100, 1600, Density(1f)) {
            KugouHeroLayout(
                expandState = expandState,
                daily = {
                    Column {
                        Box(Modifier.height(400.dp))
                        PlatformExpandable(expandState) { Box(Modifier.height(800.dp)) }
                    }
                },
                fmCard = { Box(Modifier.onSizeChanged { fmHeights += it.height }) },
                modifier = Modifier.fillMaxWidth().onSizeChanged { heroHeight = it.height }
            )
        }
        try {
            var frame = 0L
            fun renderFor(millis: Int) = repeat(millis / 16) { scene.render(frame++ * 16_000_000L) }
            renderFor(100)
            assertEquals(400, heroHeight)
            expandState.targetState = true
            renderFor(600)
            assertEquals(1200, heroHeight)
            expandState.targetState = false
            renderFor(600)
            assertEquals(400, heroHeight)
        } finally {
            scene.close()
        }
        assertEquals(setOf(400), fmHeights)
    }
}
