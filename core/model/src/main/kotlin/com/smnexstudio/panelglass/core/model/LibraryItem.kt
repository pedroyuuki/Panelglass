package com.smnexstudio.panelglass.core.model

/** Names one row of the library's free-order list: a site or a folder (they share one sequence at the root). */
sealed interface LibraryItemKey {
    data class OfSite(val id: Long) : LibraryItemKey
    data class OfFolder(val id: Long) : LibraryItemKey
}

/** One row of the root list. */
sealed interface LibraryItem {
    val key: LibraryItemKey
    val sortOrder: Int

    data class OfSite(val site: Site) : LibraryItem {
        override val key get() = LibraryItemKey.OfSite(site.id)
        override val sortOrder get() = site.sortOrder
    }

    data class OfFolder(val folder: Folder) : LibraryItem {
        override val key get() = LibraryItemKey.OfFolder(folder.id)
        override val sortOrder get() = folder.sortOrder
    }
}

/**
 * The root list: [folders] and the sites outside any folder in one sequence by `sortOrder`; on a tie a folder comes
 * before a site, then by name ignoring case, then a stable fallback so the order never depends on input order.
 */
fun rootItems(folders: List<Folder>, sites: List<Site>): List<LibraryItem> {
    val all = folders.map { LibraryItem.OfFolder(it) } + sites.filter { it.folderId == null }.map { LibraryItem.OfSite(it) }
    return all.sortedWith(
        compareBy<LibraryItem> { it.sortOrder }
            .thenBy { if (it is LibraryItem.OfFolder) 0 else 1 }
            .thenBy { (it as? LibraryItem.OfFolder)?.folder?.name?.lowercase() ?: (it as LibraryItem.OfSite).site.name.lowercase() }
            .thenBy { (it.key as? LibraryItemKey.OfFolder)?.id ?: (it.key as LibraryItemKey.OfSite).id },
    )
}

/**
 * [items] arranged as [keys] says; an item missing from [keys] follows, in its own order, and a key with no item is
 * ignored (the data may have changed while a drag was being shown).
 */
fun applyOrder(items: List<LibraryItem>, keys: List<LibraryItemKey>): List<LibraryItem> {
    val byKey = items.associateBy { it.key }
    val placed = keys.mapNotNull { byKey[it] }.distinct()
    val rest = items.filter { it !in placed }
    return placed + rest
}
