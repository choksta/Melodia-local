package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.core.i18n.ZhCnStrings
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTrend
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaylistRankTextTest {

    @Test
    fun `酷狗简介取更新频率和排序方式`() {
        val intro = "数据来源：全曲库歌曲\n排序方式：按照歌曲产生的完整播放综合进行排名\n更新频率：每天"
        assertEquals("每天更新 · 按照歌曲产生的完整播放综合进行排名", rankIntroSummary(intro, ""))
        assertEquals("日榜每天更新 · 按涨幅排序", rankIntroSummary("排序方式：按涨幅排序\n更新频率：日榜每天更新；", ""))
    }

    @Test
    fun `QQ 简介去掉序号和句号`() {
        val intro = "1. 榜单定义：播放热度飙升最快的歌曲。\n2. 更新频率：每日更新。\n3. 排序依据：根据环比增长率进行排序。"
        assertEquals("每日更新 · 根据环比增长率进行排序", rankIntroSummary(intro, "每天更新100首"))
    }

    @Test
    fun `简介里没有可用字段时退到更新说明，再退到首行`() {
        assertEquals("每周四更新", rankIntroSummary("一句话介绍", " 每周四更新 "))
        assertEquals("一句话介绍", rankIntroSummary("\n一句话介绍\n第二行", ""))
        assertEquals("", rankIntroSummary(null, ""))
    }

    @Test
    fun `升降文案，持平不显示`() {
        assertEquals("▲ 8", UnifiedRankTrend(RankTrend.UP, "8").shortLabel(ZhCnStrings))
        assertEquals("▼", UnifiedRankTrend(RankTrend.DOWN).shortLabel(ZhCnStrings))
        assertEquals("新", UnifiedRankTrend(RankTrend.NEW).shortLabel(ZhCnStrings))
        assertNull(UnifiedRankTrend(RankTrend.SAME, "0").shortLabel(ZhCnStrings))
    }

    @Test
    fun `往期日期与期号`() {
        val today = LocalDate.of(2026, 12, 27)
        val daily = UnifiedRankPeriod(id = "1", date = "2026-12-27", issue = 361)
        assertEquals("今天", daily.menuDateLabel(ZhCnStrings, today))
        assertEquals("12月27日 · 第 361 期", daily.summary(ZhCnStrings))
        val weekly = UnifiedRankPeriod(id = "2026_52", date = "2026-12-21", week = 52)
        assertEquals("12月21日", weekly.menuDateLabel(ZhCnStrings, today))
        assertEquals("第 52 周", weekly.issueLabel(ZhCnStrings))
        assertEquals("", UnifiedRankPeriod(id = "7").summary(ZhCnStrings))
    }

    @Test
    fun `往期榜单的来源名带日期，当期和普通歌单不带`() {
        val periods = listOf(UnifiedRankPeriod(id = "361", date = "2026-12-27"), UnifiedRankPeriod(id = "360", date = "2026-12-26"))
        fun stateOf(rank: PlaylistRankState?) = PlaylistUiState.Success(PlaylistDetail(name = "飙升榜"), rank = rank)
        assertEquals("飙升榜", stateOf(null).playSourceName(ZhCnStrings))
        assertEquals("飙升榜", stateOf(PlaylistRankState(periods, periods[0])).playSourceName(ZhCnStrings))
        assertEquals("飙升榜 · 12月26日", stateOf(PlaylistRankState(periods, periods[1])).playSourceName(ZhCnStrings))
        assertEquals("飙升榜", stateOf(PlaylistRankState(selectedPeriod = periods[1])).playSourceName(ZhCnStrings))
    }
}
