package com.lin0721.linmusic.desktop.ui.library

import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.library.ui.LibraryItem
import com.lin0721.linmusic.feature.library.ui.LibraryItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryReorderTest {

    private fun item(
        id: String,
        title: String = id,
        coverUrl: String = "",
        type: LibraryItemType = LibraryItemType.PLAYLIST,
        isPinned: Boolean = false,
        platform: MusicPlatform = MusicPlatform.NETEASE
    ) = LibraryItem(
        id = id,
        title = title,
        subtitle = "",
        coverUrl = coverUrl,
        type = type,
        isPinned = isPinned,
        platform = platform
    )

    @Test
    fun reorderableItemChecksTypePlatformPinLocalAndCloud() {
        assertTrue(isReorderableLibraryItem(item("100")))
        assertTrue(isReorderableLibraryItem(item("-2")))
        assertFalse(isReorderableLibraryItem(item("101", isPinned = true)))
        assertFalse(isReorderableLibraryItem(item("200", type = LibraryItemType.ALBUM)))
        assertFalse(isReorderableLibraryItem(item("300", type = LibraryItemType.ARTIST)))
        assertFalse(isReorderableLibraryItem(item("102", platform = MusicPlatform.QQ)))
        assertFalse(isReorderableLibraryItem(item("103", platform = MusicPlatform.KUGOU)))
        assertFalse(isReorderableLibraryItem(item("${LOCAL_ITEM_PREFIX}1")))
        assertFalse(isReorderableLibraryItem(item(CLOUD_ITEM_ID)))
    }

    @Test
    fun findReorderableRangeStopsAtNonPlaylistSections() {
        val items = listOf(
            item("pinned", isPinned = true),
            item("p1"),
            item("p2"),
            item("p3"),
            item("qq1", platform = MusicPlatform.QQ),
            item("a1", type = LibraryItemType.ALBUM),
            item("${LOCAL_ITEM_PREFIX}1")
        )
        assertEquals(1..3, findReorderableRange(items))
    }

    @Test
    fun findReorderableRangeHandlesEmptyAndSingleItem() {
        assertNull(findReorderableRange(emptyList()))
        assertNull(findReorderableRange(listOf(item("pinned", isPinned = true), item("a1", type = LibraryItemType.ALBUM))))
        assertEquals(1..1, findReorderableRange(listOf(item("pinned", isPinned = true), item("p1"))))
    }

    @Test
    fun applyReorderDraftUsesLatestItemFields() {
        val items = listOf(
            item("pinned", isPinned = true),
            item("p1", title = "新标题1", coverUrl = "new1"),
            item("p2", title = "新标题2", coverUrl = "new2"),
            item("p3", title = "新标题3", coverUrl = "new3"),
            item("a1", type = LibraryItemType.ALBUM)
        )
        val result = applyReorderDraft(items, 1..3, listOf("p3", "p1", "p2"))
        assertEquals(listOf("pinned", "p3", "p1", "p2", "a1"), result.map { it.id })
        assertEquals("新标题3", result[1].title)
        assertEquals("new1", result[2].coverUrl)
    }

    @Test
    fun applyReorderDraftReturnsOriginalWhenDraftMismatched() {
        val items = listOf(item("p1"), item("p2"))
        assertEquals(items, applyReorderDraft(items, 0..1, listOf("p1")))
        assertEquals(items, applyReorderDraft(items, 0..1, listOf("p1", "unknown")))
    }
}
