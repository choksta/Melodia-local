package com.lin0721.linmusic.core.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioUrlHttpsUpgradeTest {

    @Test
    fun neteaseAudioUrlIsUpgradedWithPathAndQueryUntouched() {
        assertEquals(
            "https://m701.music.126.net/2026/a%20b.flac?vuutv=x+y==",
            upgradeAudioUrlToHttps("http://m701.music.126.net/2026/a%20b.flac?vuutv=x+y==")
        )
    }

    @Test
    fun otherUrlsAreReturnedAsIs() {
        listOf(
            "",
            "not a url",
            "https://m801.music.126.net/a.mp3",
            "http://m801.music.126.net:8080/a.mp3",
            "http://music.126.net.example.com/a.mp3",
            "http://192.168.1.2/a.mp3"
        ).forEach { assertEquals(it, upgradeAudioUrlToHttps(it)) }
    }
}
