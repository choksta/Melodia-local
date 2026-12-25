package com.lin0721.linmusic.feature.library.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryReorderOrderTest {

    private val items = listOf("p1", "p2", "p3", "p4").map {
        LibraryItem(id = it, title = it, subtitle = "", coverUrl = "", type = LibraryItemType.PLAYLIST)
    }

    private fun reorder(vararg ids: String) = applyPartialOrder(items, ids.toList()).map { it.id }

    @Test
    fun appliesFullOrder() {
        assertEquals(listOf("p3", "p1", "p4", "p2"), reorder("p3", "p1", "p4", "p2"))
    }

    @Test
    fun keepsHiddenItemsInPlace() {
        assertEquals(listOf("p4", "p2", "p3", "p1"), reorder("p4", "p1"))
    }

    @Test
    fun ignoresUnknownAndDuplicateIds() {
        assertEquals(listOf("p3", "p2", "p1", "p4"), reorder("unknown", "p3", "p3", "p1"))
    }
}
