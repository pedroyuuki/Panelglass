package com.smnexstudio.panelglass.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LibraryItemTest {
    private fun site(id: Long, name: String, order: Int, folderId: Long? = null) = Site(id = id, name = name, url = "https://x.example/$id", sortOrder = order, folderId = folderId)
    private fun folder(id: Long, name: String, order: Int) = Folder(id = id, name = name, sortOrder = order)
    private fun List<LibraryItem>.keys() = map { it.key }

    @Test fun foldersAndSitesShareOneSequence() {
        val items = rootItems(
            listOf(folder(1, "F", 2), folder(2, "G", 5)),
            listOf(site(1, "a", 1), site(2, "b", 3), site(3, "c", 4)),
        )
        assertEquals(
            listOf(LibraryItemKey.OfSite(1), LibraryItemKey.OfFolder(1), LibraryItemKey.OfSite(2), LibraryItemKey.OfSite(3), LibraryItemKey.OfFolder(2)),
            items.keys(),
        )
    }

    @Test fun aTieListsTheFolderFirstThenByNameIgnoringCase() {
        val items = rootItems(
            listOf(folder(1, "Zed", 1)),
            listOf(site(1, "beta", 1), site(2, "Alpha", 1)),
        )
        assertEquals(listOf(LibraryItemKey.OfFolder(1), LibraryItemKey.OfSite(2), LibraryItemKey.OfSite(1)), items.keys())
    }

    @Test fun sitesInsideAFolderAreNotInTheRootList() {
        val items = rootItems(listOf(folder(1, "F", 1)), listOf(site(1, "a", 2), site(2, "in", 0, folderId = 1)))
        assertEquals(listOf(LibraryItemKey.OfFolder(1), LibraryItemKey.OfSite(1)), items.keys())
    }

    @Test fun applyOrderFollowsTheKeysAndKeepsStrangers() {
        val items = rootItems(listOf(folder(1, "F", 1)), listOf(site(1, "a", 2), site(2, "b", 3)))
        val moved = applyOrder(items, listOf(LibraryItemKey.OfSite(2), LibraryItemKey.OfSite(99), LibraryItemKey.OfFolder(1)))
        assertEquals(listOf(LibraryItemKey.OfSite(2), LibraryItemKey.OfFolder(1), LibraryItemKey.OfSite(1)), moved.keys())
    }
}
