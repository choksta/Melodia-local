package com.lin0721.linmusic.desktop.ui.shell

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountMenuModelTest {

    private val netease = StoredAccount(uid = 1L, nickname = "网易号", lastUsedAt = 3)
    private val kugou = StoredAccount(uid = 0L, nickname = "", platform = MusicPlatform.KUGOU, platformUid = "k9", lastUsedAt = 2)
    private val qq = StoredAccount(uid = 0L, nickname = "", platform = MusicPlatform.QQ, platformUid = "q7", lastUsedAt = 1)

    @Test
    fun guestEntryOnTopWhenNoActiveNetease() {
        val entries = buildAccountMenuEntries(
            listOf(kugou),
            currentAccountId = kugou.accountId,
            hasActiveNetease = false,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)
        )
        assertEquals(2, entries.size)
        assertTrue(entries[0].isGuest)
        assertEquals("网易云 · 游客", entries[0].displayName)
        assertFalse(entries[0].isCurrent)
        assertTrue(entries[1].isCurrent)
        assertEquals("酷狗音乐用户 k9", entries[1].displayName)
    }

    @Test
    fun guestIsCurrentWhenCurrentAccountIdNull() {
        val entries = buildAccountMenuEntries(
            listOf(kugou),
            currentAccountId = null,
            hasActiveNetease = false,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)
        )
        assertTrue(entries.first { it.isGuest }.isCurrent)
        assertNull(entries.first().accountId)
    }

    @Test
    fun noEntryIsCurrentInLocalMode() {
        val entries = buildAccountMenuEntries(
            listOf(kugou),
            currentAccountId = null,
            hasActiveNetease = false,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU),
            isLocalMode = true
        )
        assertTrue(entries.none { it.isCurrent })
    }

    @Test
    fun noGuestEntryWithActiveNeteaseAndKugouHiddenWhenDisabled() {
        val entries = buildAccountMenuEntries(
            listOf(netease, kugou),
            AccountId.netease(1L),
            hasActiveNetease = true,
            enabledPlatforms = setOf(MusicPlatform.NETEASE)
        )
        assertEquals(listOf(AccountId.netease(1L)), entries.map { it.accountId })
        assertTrue(entries.single().isCurrent)
    }

    @Test
    fun qqAccountsAndAddEntryRespectQqToggleIndependentlyOfKugou() {
        val onlyNeteaseAndKugou = buildAccountMenuEntries(
            listOf(netease, kugou, qq),
            AccountId.netease(1L),
            hasActiveNetease = true,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)
        )
        assertEquals(listOf(netease.accountId, kugou.accountId), onlyNeteaseAndKugou.map { it.accountId })
        assertEquals(
            listOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU),
            addableAccountPlatforms(emptyList(), setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU))
        )

        val onlyNeteaseAndQq = buildAccountMenuEntries(
            listOf(netease, kugou, qq),
            AccountId.netease(1L),
            hasActiveNetease = true,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.QQ)
        )
        assertEquals(listOf(netease.accountId, qq.accountId), onlyNeteaseAndQq.map { it.accountId })
        assertEquals(
            listOf(MusicPlatform.NETEASE, MusicPlatform.QQ),
            addableAccountPlatforms(emptyList(), setOf(MusicPlatform.NETEASE, MusicPlatform.QQ))
        )
    }

    @Test
    fun confirmOnlyAcrossPlatforms() {
        val entries = buildAccountMenuEntries(
            listOf(netease, kugou),
            AccountId.netease(1L),
            hasActiveNetease = true,
            enabledPlatforms = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)
        )
        val kugouEntry = entries.first { it.platform == MusicPlatform.KUGOU }
        val neteaseEntry = entries.first { it.platform == MusicPlatform.NETEASE }
        assertTrue(needsSwitchConfirm(kugouEntry, MusicPlatform.NETEASE))
        assertFalse(needsSwitchConfirm(neteaseEntry, MusicPlatform.NETEASE))
        assertFalse(needsSwitchConfirm(neteaseEntry.copy(isCurrent = false), MusicPlatform.NETEASE))
    }

    @Test
    fun addablePlatformsRespectLimitAndToggle() {
        val full = (1..UserPreferences.MAX_ACCOUNTS).map { StoredAccount(uid = it.toLong()) }
        assertEquals(
            listOf(MusicPlatform.KUGOU),
            addableAccountPlatforms(full, setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU))
        )
        assertEquals(
            listOf(MusicPlatform.NETEASE),
            addableAccountPlatforms(emptyList(), setOf(MusicPlatform.NETEASE))
        )
    }
}
