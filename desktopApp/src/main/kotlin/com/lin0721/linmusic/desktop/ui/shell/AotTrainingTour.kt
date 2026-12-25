package com.lin0721.linmusic.desktop.ui.shell

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.desktop.ui.navigation.DesktopRoute
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val PAGE_DWELL_MS = 1_200L
private const val TOUR_TIMEOUT_MS = 120_000L
// 网易云热歌榜，游客可访问
private const val PUBLIC_PLAYLIST_ID = 3_778_678L

private val TRAINING_ROUTES = listOf(
    DesktopRoute.Home,
    DesktopRoute.Search,
    DesktopRoute.Browse,
    DesktopRoute.Playlist(PUBLIC_PLAYLIST_ID, ""),
    DesktopRoute.Settings,
    DesktopRoute.RecentPlay,
    DesktopRoute.ListenData,
    DesktopRoute.DailyRecommend,
    DesktopRoute.PodcastSubscribed,
    DesktopRoute.PodcastToplist,
    DesktopRoute.Cloud,
    DesktopRoute.ListenTogether,
    DesktopRoute.Messages()
)

// 依次打开主要页面，让 AOT 缓存覆盖它们用到的类与热点方法；断网时页面停在错误态，不影响后续
suspend fun runAotTrainingTour(state: DesktopAppState, userPreferences: UserPreferences) {
    val finished = AtomicBoolean(false)
    // 卡死时以非零码退出，避免打包任务一直挂起
    thread(isDaemon = true, name = "aot-training-timeout") {
        Thread.sleep(TOUR_TIMEOUT_MS)
        if (!finished.get()) Runtime.getRuntime().halt(1)
    }
    delay(PAGE_DWELL_MS)
    userPreferences.setOnboardingCompleted()
    delay(PAGE_DWELL_MS)
    TRAINING_ROUTES.forEach { route ->
        state.navigate(route)
        delay(PAGE_DWELL_MS)
    }
    state.openLyricsView()
    delay(PAGE_DWELL_MS)
    state.closeLyricsView()
    finished.set(true)
}
