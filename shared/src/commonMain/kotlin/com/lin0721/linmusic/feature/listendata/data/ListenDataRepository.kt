package com.lin0721.linmusic.feature.listendata.data

import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.SongRank
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.YearReport
import kotlinx.coroutines.flow.Flow

// 听歌数据仓储（feature/listendata）
interface ListenDataRepository {

    // 累计收听秒数
    fun getTotalDuration(): Flow<Result<Long>>

    // 今日播放列表
    fun getTodaySongs(): Flow<Result<List<TodaySong>>>

    // 周/月播放排行，period 取 week 或 month；endTime 为周期最后一天 00:00（东八区毫秒）
    fun getSongRank(period: String, endTime: Long? = null): Flow<Result<SongRank>>

    // 周/月收听报告
    fun getReport(period: String, endTime: Long? = null): Flow<Result<ListenReport>>

    // 历年收听汇总
    fun getYearReport(): Flow<Result<YearReport>>
}
