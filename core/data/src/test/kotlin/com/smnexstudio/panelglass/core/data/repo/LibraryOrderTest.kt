package com.smnexstudio.panelglass.core.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.rootItems
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Folders and root sites share one `sortOrder` sequence: new items go last, a reorder rewrites it, moves land last. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryOrderTest {
    private lateinit var db: PanelglassDb
    private lateinit var sites: SiteRepository
    private lateinit var folders: FolderRepository

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).allowMainThreadQueries().build()
        sites = SiteRepository(db)
        folders = FolderRepository(db)
    }

    @After fun close() = db.close()

    private suspend fun site(name: String) = sites.add(Site(name = name, url = "https://$name.example/"))
    private suspend fun folder(name: String) = folders.create(name).getOrThrow()
    private suspend fun rootKeys() = rootItems(folders.folders.first(), sites.sites.first()).map { it.key }
    private suspend fun orderOf(id: Long) = sites.byId(id)!!.sortOrder

    @Test fun newItemsLandAfterTheMaxOfBothTables() = runBlocking {
        val a = site("a")
        val f = folder("F")
        val b = site("b")
        val g = folder("G")
        assertEquals(
            listOf(LibraryItemKey.OfSite(a), LibraryItemKey.OfFolder(f), LibraryItemKey.OfSite(b), LibraryItemKey.OfFolder(g)),
            rootKeys(),
        )
    }

    @Test fun reorderRewritesMixedSitesAndFoldersByIndex() = runBlocking {
        val a = site("a")
        val f = folder("F")
        val b = site("b")
        val order = listOf(LibraryItemKey.OfSite(b), LibraryItemKey.OfFolder(f), LibraryItemKey.OfSite(a))
        sites.reorder(order)
        assertEquals(order, rootKeys())
        assertEquals(listOf(0, 1, 2), listOf(orderOf(b), folders.folders.first().single().sortOrder, orderOf(a)))
    }

    @Test fun reorderKeepsWhatElseChangedInTheRows() = runBlocking {
        val a = site("a")
        val b = site("b")
        sites.saveProgress(a, com.smnexstudio.panelglass.core.model.ReadingSpot("https://a.example/1", "One", 5, null, null, null))
        sites.reorder(listOf(LibraryItemKey.OfSite(b), LibraryItemKey.OfSite(a)))
        assertEquals("One", sites.byId(a)!!.lastTitle)
    }

    @Test fun movingIntoAFolderPutsTheSiteLastThere() = runBlocking {
        val f = folder("F")
        val one = site("one")
        val two = site("two")
        sites.moveToFolder(one, f)
        sites.moveToFolder(two, f)
        assertEquals(f, sites.byId(two)!!.folderId)
        assertEquals(true, orderOf(two) > orderOf(one))
    }

    @Test fun movingOutPutsTheSiteLastAtTheRoot() = runBlocking {
        val f = folder("F")
        val inside = site("inside")
        sites.moveToFolder(inside, f)
        val other = site("other")
        val g = folder("G")
        sites.moveToFolder(inside, null)
        assertEquals(listOf(LibraryItemKey.OfFolder(f), LibraryItemKey.OfSite(other), LibraryItemKey.OfFolder(g), LibraryItemKey.OfSite(inside)), rootKeys())
    }

    @Test fun deletingAFolderSendsItsSitesToTheEndOfTheRoot() = runBlocking {
        val f = folder("F")
        val first = site("first")
        val second = site("second")
        sites.moveToFolder(second, f)
        sites.moveToFolder(first, f)
        val tail = site("tail")
        folders.delete(f)
        assertEquals(listOf(LibraryItemKey.OfSite(tail), LibraryItemKey.OfSite(second), LibraryItemKey.OfSite(first)), rootKeys())
    }
}
