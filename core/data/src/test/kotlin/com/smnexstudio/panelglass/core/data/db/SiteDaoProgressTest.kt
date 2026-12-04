package com.smnexstudio.panelglass.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.repo.FolderNameException
import com.smnexstudio.panelglass.core.data.repo.FolderNameProblem
import com.smnexstudio.panelglass.core.data.repo.FolderRepository
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.Site
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SiteDaoProgressTest {
    private lateinit var db: PanelglassDb

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    private suspend fun add(name: String, readAt: Long? = null, favorite: Boolean = true): Long {
        val id = db.sites().upsert(Site(name = name, url = "https://x.com/$name/", favorite = favorite))
        if (readAt != null) db.sites().saveProgress(id, "https://x.com/$name/1", name, readAt, null, null, null)
        return id
    }

    @Test fun progressUpdateKeepsOtherColumns() = runBlocking {
        val id = db.sites().upsert(Site(name = "A", url = "https://x.com/", sourceLang = Lang.KO, favorite = true))
        db.sites().saveProgress(id, "https://x.com/c/2", "Chapter 2", 1000, "https://x.com/i/5.jpg", 120f, 0.4f)
        val s = db.sites().byId(id)!!
        assertEquals("https://x.com/c/2", s.lastUrl)
        assertEquals("Chapter 2", s.lastTitle)
        assertEquals(1000L, s.lastReadAt)
        assertEquals("https://x.com/i/5.jpg", s.lastAnchorKey)
        assertEquals(120f, s.lastAnchorOffset)
        assertEquals(0.4f, s.lastScrollFraction)
        assertEquals(Lang.KO, s.sourceLang)
        assertTrue(s.favorite)
    }

    @Test fun setAdBlockKeepsProgressWrittenAfterTheStaleCopy() = runBlocking {
        val id = db.sites().upsert(Site(name = "A", url = "https://x.com/", adBlockEnabled = true))
        val stale = db.sites().byId(id)!!
        db.sites().saveProgress(id, "https://x.com/c/2", "Chapter 2", 1000, "k", 1f, 0.4f)
        com.smnexstudio.panelglass.core.data.repo.SiteRepository(db).setAdBlock(stale.id, false)
        val s = db.sites().byId(id)!!
        assertEquals(false, s.adBlockEnabled)
        assertEquals("https://x.com/c/2", s.lastUrl)
        assertEquals(0.4f, s.lastScrollFraction)
    }

    @Test fun clearProgressNullsOnlyProgress() = runBlocking {
        val id = db.sites().upsert(Site(name = "A", url = "https://x.com/", sourceLang = Lang.KO, favorite = true))
        db.sites().saveProgress(id, "https://x.com/c/2", "Chapter 2", 1000, "k", 1f, 0.4f)
        db.sites().clearProgress(id)
        val s = db.sites().byId(id)!!
        assertNull(s.lastUrl); assertNull(s.lastTitle); assertNull(s.lastReadAt)
        assertNull(s.lastAnchorKey); assertNull(s.lastAnchorOffset); assertNull(s.lastScrollFraction)
        assertEquals(Lang.KO, s.sourceLang)
        assertTrue(s.favorite)
        assertEquals("A", s.name)
    }

    @Test fun deletingFolderMovesSitesToRoot() = runBlocking {
        val folders = FolderRepository(db)
        val folderId = folders.create("Ação").getOrThrow()
        val id = add("A")
        db.sites().setFolder(id, folderId, 0)
        assertEquals(folderId, db.sites().byId(id)!!.folderId)
        folders.delete(folderId)
        val s = db.sites().byId(id)
        assertNotNull(s)
        assertNull(s!!.folderId)
        assertTrue(folders.folders.first().isEmpty())
    }

    @Test fun folderNamesAreUniqueIgnoringCase() = runBlocking {
        val folders = FolderRepository(db)
        assertTrue(folders.create("Ação").isSuccess)
        val taken = folders.create("ação").exceptionOrNull() as FolderNameException
        assertEquals(FolderNameProblem.TAKEN, taken.reason)
        val blank = folders.create("  ").exceptionOrNull() as FolderNameException
        assertEquals(FolderNameProblem.BLANK, blank.reason)
    }

    @Test fun folderNamesAreUniqueIgnoringCaseOutsideAscii() = runBlocking {
        val folders = FolderRepository(db)
        val id = folders.create("ação").getOrThrow()
        val taken = folders.create("AÇÃO").exceptionOrNull() as FolderNameException
        assertEquals(FolderNameProblem.TAKEN, taken.reason)
        val other = folders.create("Romance").getOrThrow()
        val renamed = folders.rename(other, "AÇÃO").exceptionOrNull() as FolderNameException
        assertEquals(FolderNameProblem.TAKEN, renamed.reason)
        assertTrue(folders.rename(id, "AÇÃO").isSuccess)
    }

    @Test fun favoritesOrderByLastReadThenName() = runBlocking {
        add("B", readAt = 2000)
        add("A", readAt = 1000)
        add("C")
        add("a")
        add("Z", favorite = false, readAt = 5000)
        assertEquals(listOf("B", "A", "a", "C"), db.sites().observeFavorites().first().map { it.name })
    }
}
