package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.source.MusicPlatform

// 按平台取既有文案，避免业务层写死平台分支或改动现有文案内容
object PlatformMessages {
    fun artistDisabledError(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.artist.errorQqDisabled
        else -> strings.artist.errorKugouDisabled
    }

    fun searchDisabledError(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.artist.errorQqDisabled
        else -> strings.search.kugouDisabledError
    }

    fun loginPlatformFirstArtistToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.home.toastLoginQqFirst
        else -> strings.artist.toastLoginKugouFirst
    }

    fun playlistDisabledToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.playlist.toastQqDisabled
        else -> strings.playlist.toastKugouDisabled
    }

    fun libraryDisabledToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.library.toastQqDisabled
        else -> strings.library.toastKugouDisabled
    }

    fun loginPlatformFirstPlaylistToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.KUGOU -> strings.playlist.toastLoginKugouFirst
        MusicPlatform.QQ -> strings.playlist.toastLoginQqFirst
        else -> strings.playlist.toastLoginRequired
    }

    fun loginPlatformFirstHomeToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.KUGOU -> strings.home.toastLoginKugouFirst
        MusicPlatform.QQ -> strings.home.toastLoginQqFirst
        else -> strings.home.toastLoginAccountFirst
    }

    fun sessionExpiredSwitchedToast(
        platform: MusicPlatform,
        name: String,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.common.qqExpiredSwitched(name)
        MusicPlatform.KUGOU -> strings.common.kugouExpiredSwitched(name)
        else -> strings.common.accountExpiredSwitched(name)
    }

    fun sessionExpiredReloginToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.common.qqExpiredRelogin
        MusicPlatform.KUGOU -> strings.common.kugouExpiredRelogin
        else -> strings.common.accountExpiredRelogin
    }

    fun platformLoggedInToast(
        platform: MusicPlatform,
        name: String,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.common.qqLoggedInToast(name)
        else -> strings.common.kugouLoggedInToast(name)
    }

    fun platformNoAccountTitle(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.social.profile.qqNoAccountTitle
        else -> strings.social.profile.kugouNoAccountTitle
    }

    fun discoverSourceName(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.home.sourceQqDiscover
        else -> strings.home.sourceKugouDiscover
    }

    fun toplistsShelfTitle(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.home.shelfQqToplists
        else -> strings.home.shelfKugouToplists
    }

    fun dailyDescription(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.playlist.qqDailyDescription
        MusicPlatform.KUGOU -> strings.playlist.kugouDailyDescription
        else -> strings.playlist.neteaseDailyDescription
    }

    fun rankDefaultName(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.QQ -> strings.playlist.qqRankDefaultName
        else -> strings.playlist.kugouRankDefaultName
    }
}
