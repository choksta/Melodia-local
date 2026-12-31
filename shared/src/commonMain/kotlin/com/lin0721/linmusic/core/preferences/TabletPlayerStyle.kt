package com.lin0721.linmusic.core.preferences

// 平板横屏全屏播放页样式
enum class TabletLandscapeStyle(val key: String) {
    // 整幅封面
    COVER("cover"),
    // 唱片封套
    SLEEVE("sleeve"),
    // 歌词主场
    LYRICS("lyrics");

    companion object {
        fun fromKey(key: String?): TabletLandscapeStyle = entries.firstOrNull { it.key == key } ?: COVER
    }
}

// 平板竖屏全屏播放页样式
enum class TabletPortraitStyle(val key: String) {
    // 整幅封面
    COVER("cover"),
    // 封面渐隐
    FADE("fade"),
    // 歌词主场
    LYRICS("lyrics");

    companion object {
        fun fromKey(key: String?): TabletPortraitStyle = entries.firstOrNull { it.key == key } ?: COVER
    }
}
