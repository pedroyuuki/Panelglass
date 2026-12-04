package com.smnexstudio.panelglass.feature.library

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.up
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.FolderNameProblem
import com.smnexstudio.panelglass.core.data.repo.FolderRepository
import com.smnexstudio.panelglass.core.data.repo.HistoryRepository
import com.smnexstudio.panelglass.core.data.repo.SiteRepository
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.rootItems
import com.smnexstudio.panelglass.core.ui.uiName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.smnexstudio.panelglass.core.ui.R as UiR

/**
 * The Sites and History screens over a real Room database in memory: adding a site through the dialog, opening one
 * with a language pair, pinning, searching, the per-site sheet, and the history list. Compose on Robolectric (JUnit 4
 * via vintage); the database answers on its own threads, so each check waits for the screen to show the result.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryScreenTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    /**
     * Closes the database only after the compose rule has disposed the screen (rules wrap `@After`): a screen still
     * collecting from a closed database would fail a later test.
     */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun after() = close() }).around(compose)
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: PanelglassDb
    private lateinit var sites: SiteRepository
    private lateinit var history: HistoryRepository
    private lateinit var settings: SettingsRepository
    private lateinit var gemini: FakeGemini
    private val opened = mutableListOf<String>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).allowMainThreadQueries().build()
        sites = SiteRepository(db)
        history = HistoryRepository(db)
        settings = SettingsRepository(memoryDataStore())
        gemini = FakeGemini(settings)
    }

    private val models = TestViewModels()

    private fun close() {
        models.clear()
        db.close()
    }

    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)

    /** The node's own click: a dialog or sheet still animating in under Robolectric would miss an injected touch. */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun library(): LibraryViewModel {
        val vm = models.keep(LibraryViewModel(sites, settings, history, gemini.engine, gemini.keys, FolderRepository(db)))
        compose.setContent { LibraryScreen(onOpen = { opened += "url $it" }, onOpenSite = { opened += "site ${it.url}" }, vm = vm) }
        return vm
    }

    private fun saved(): List<Site> = runBlocking { sites.sites.first() }
    /**
     * Waits for [done], letting real time pass between checks: the database answers on its own threads, and its reply
     * reaches the view model's scope only after that.
     */
    private fun eventually(done: () -> Boolean) {
        repeat(100) {
            compose.waitForIdle()
            if (done()) return
            Thread.sleep(50)
        }
        compose.waitForIdle()
        assertTrue("condition not met within 5 s", done())
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = eventually { shown(text) }
    private fun waitGone(text: String) = eventually { !shown(text) }
    private fun add(name: String, url: String, site: Site = Site(name = name, url = url)) = runBlocking { sites.add(site.copy(name = name, url = url)) }
    private fun openSheet() = compose.onNodeWithContentDescription(s(UiR.string.cd_site_settings)).tap()

    @Test fun withNoSitesTheListSaysHowToAddOne() {
        library()
        compose.onNodeWithText(s(UiR.string.library_empty)).assertExists()
        compose.onNodeWithText(s(UiR.string.library_add_site_row)).assertExists()
        compose.onNodeWithText(s(UiR.string.folder_new)).assertExists()
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).assertExists()
    }

    @Test fun theDashedRowsAreGoneOnceASiteExists() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        assertTrue(!shown(s(UiR.string.library_add_site_row)))
        assertTrue(!shown(s(UiR.string.folder_new)))
        assertTrue(!shown(s(UiR.string.library_empty)))
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).assertExists()
    }

    @Test fun theDashedRowsAndEmptyTextAreGoneOnceAFolderExists() {
        folder("Manga")
        library()
        waitFor("Manga")
        assertTrue(!shown(s(UiR.string.library_add_site_row)))
        assertTrue(!shown(s(UiR.string.folder_new)))
        assertTrue("an empty text with a folder present is wrong", !shown(s(UiR.string.library_empty)))
    }

    @Test fun theFabOffersANewFolderOrASiteAtTheRoot() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        waitFor(s(UiR.string.fab_new_folder))
        compose.onNodeWithText(s(UiR.string.fab_add_site)).assertExists()
        compose.onNodeWithText(s(UiR.string.fab_new_folder)).tap()
        waitFor(s(UiR.string.folder_name))
    }

    @Test fun searchingInsideAFolderTheFabOffersTheSpeedDialAgain() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", f)
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor("Inkwell")
        compose.onNode(hasSetTextAction()).performTextInput("ink")
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        waitFor(s(UiR.string.fab_new_folder))
    }

    @Test fun backClosesTheSpeedDial() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        waitFor(s(UiR.string.fab_new_folder))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitGone(s(UiR.string.fab_new_folder))
    }

    @Test fun theFabAddsASiteStraightAwayInsideAFolder() {
        folder("Manga")
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor(s(UiR.string.folder_empty))
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        waitFor(s(UiR.string.site_add_title))
        assertTrue("no folder option inside a folder", !shown(s(UiR.string.fab_new_folder)))
    }

    /** TalkBack can name every button on the list (each site card, its star and gear, the add row and search). */
    @Test fun everyControlHasALabel() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        assertEquals(emptyList<String>(), compose.unlabelledControls())
    }

    @Test fun aSiteAddedThroughTheDialogIsSavedAsHttps() {
        library()
        compose.onNodeWithText(s(UiR.string.library_add_site_row)).tap()
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.site_url))).performTextInput("http://comics.example.org/read")
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.site_name_optional))).performTextInput("Inkwell")
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).tap()
        waitFor("Inkwell")
        val site = saved().single()
        assertEquals("https://comics.example.org/read", site.url)
        assertNull("the pair equals Settings': no override", site.sourceLang)
    }

    @Test fun addIsDisabledUntilTheAddressIsAWebAddress() {
        library()
        compose.onNodeWithText(s(UiR.string.library_add_site_row)).tap()
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.site_url))).performTextInput("javascript:alert(1)")
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).assertIsNotEnabled()
    }

    /** A tap goes straight to the reader: no language dialog in between. */
    @Test fun tapOpensSiteWithoutDialog() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        compose.onNodeWithText("Inkwell").tap()
        eventually { opened.isNotEmpty() }
        assertEquals(listOf("site https://comics.example.org/"), opened)
        assertTrue(!shown("Ler em") && !shown("Read in"))
        compose.onNodeWithText(s(UiR.string.action_cancel)).assertDoesNotExist()
    }

    @Test fun gearOpensSettingsSheet() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        assertTrue(opened.isEmpty())
    }

    @Test fun starTogglesFavorite() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        compose.onNodeWithContentDescription(s(UiR.string.cd_favorite)).tap()
        eventually { saved().single().favorite }
        eventually { compose.onAllNodesWithContentDescription(s(UiR.string.cd_unfavorite)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun restartOnlyWithProgress() {
        add("Fresh", "https://fresh.example.org/")
        library()
        waitFor("Fresh")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        compose.onNodeWithText(s(UiR.string.site_restart)).assertDoesNotExist()
    }

    @Test fun restartClearsProgress() {
        add("Inkwell", "https://comics.example.org/", Site(name = "x", url = "x", lastUrl = "https://comics.example.org/ch/9", lastTitle = "Chapter 9", lastReadAt = 1_000L))
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_restart))
        compose.onNodeWithText(s(UiR.string.site_restart)).tap()
        eventually { saved().single().lastUrl == null }
    }

    @Test fun cardShowsLastTitle() {
        add("Inkwell", "https://comics.example.org/", Site(name = "x", url = "x", lastUrl = "https://comics.example.org/ch/12", lastTitle = "Capítulo 12", lastReadAt = System.currentTimeMillis()))
        library()
        waitFor("Capítulo 12")
    }

    /** The sheet's pair is saved for the site (it differs from Settings'), and its engine row follows Settings by default. */
    @Test fun theSiteSheetKeepsAChangedPairAndShowsTheDefaultEngine() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        compose.onNodeWithText(s(UiR.string.site_default_value, com.smnexstudio.panelglass.core.model.EngineId.GOOGLE.displayName)).assertExists()
        compose.onNodeWithText(s(UiR.string.lang_translate_from)).tap()
        compose.onNodeWithText(Lang.KO.uiName()).tap()
        compose.onNodeWithText(s(UiR.string.action_save).uppercase()).tap()
        eventually { saved().single().sourceLang == Lang.KO }
    }

    /** An engine picked in the add dialog is saved with the site. */
    @Test fun addDialogSavesTheChosenEngine() {
        library()
        compose.onNodeWithText(s(UiR.string.library_add_site_row)).tap()
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.site_url))).performTextInput("https://comics.example.org/")
        compose.onNodeWithText(s(UiR.string.site_engine)).tap()
        compose.onNodeWithText(com.smnexstudio.panelglass.core.model.EngineId.GEMINI.displayName).tap()
        compose.onNodeWithText(s(UiR.string.site_engine_needs_key)).assertExists()
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).tap()
        eventually { saved().size == 1 }
        assertEquals(com.smnexstudio.panelglass.core.model.EngineId.GEMINI, saved().single().engineId)
        assertNull(saved().single().model)
    }

    @Test fun searchFiltersByNameOrHost() {
        add("Inkwell", "https://comics.example.org/")
        add("Moonpress", "https://moon.example.net/")
        library()
        waitFor("Moonpress")
        compose.onNode(hasSetTextAction()).performTextInput("moon")
        waitGone("Inkwell")
        compose.onNodeWithText("Moonpress").assertExists()
    }

    /** The gear opens the site's own sheet; Delete there removes it. */
    @Test fun theSiteSheetDeletesTheSite() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        compose.onNodeWithText(s(UiR.string.action_delete)).tap()
        eventually { saved().isEmpty() }
    }

    @Test fun theSiteSheetSavesARenameAndAdBlocking() {
        add("Inkwell", "https://comics.example.org/")
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        compose.onNode(hasSetTextAction() and hasText("Inkwell")).performTextInput(" Two")
        compose.onNodeWithText(s(UiR.string.action_save).uppercase()).tap()
        eventually { saved().single().name != "Inkwell" }
        assertTrue(saved().single().name.contains("Two"))
    }

    // ---- Folders ----

    private fun folder(name: String): Long = runBlocking { FolderRepository(db).create(name).getOrThrow() }
    private fun inFolder(name: String, url: String, folderId: Long?) = add(name, url, Site(name = name, url = url, folderId = folderId))
    private fun rootCenter(text: String): Offset {
        val b = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        return Offset(b.center.x, b.center.y)
    }
    private fun folderIdOf(name: String) = saved().single { it.name == name }.folderId

    @Test fun rootListFollowsTheSharedOrder() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        inFolder("Hidden", "https://hidden.example.org/", f)
        library()
        waitFor("Inkwell")
        waitFor("Manga")
        assertTrue(rootCenter("Manga").y < rootCenter("Inkwell").y)
        assertTrue("a folder's sites are not in the root list", !shown("Hidden"))
    }

    @Test fun tapFolderShowsOnlyItsSites() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        inFolder("Hidden", "https://hidden.example.org/", f)
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor("Hidden")
        waitGone("Inkwell")
        compose.onNodeWithContentDescription(s(UiR.string.cd_back)).assertExists()
    }

    @Test fun backLeavesFolder() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        inFolder("Hidden", "https://hidden.example.org/", f)
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor("Hidden")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Inkwell")
        waitGone("Hidden")
    }

    @Test fun addingInsideAFolderPutsTheSiteThere() {
        val f = folder("Manga")
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor(s(UiR.string.folder_empty))
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.site_url))).performTextInput("https://comics.example.org/")
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).tap()
        eventually { saved().size == 1 }
        assertEquals(f, saved().single().folderId)
    }

    @Test fun newFolderDialogShowsTakenAndCreates() {
        folder("Manga")
        library()
        waitFor("Manga")
        compose.onNodeWithContentDescription(s(UiR.string.cd_fab_add)).tap()
        waitFor(s(UiR.string.fab_new_folder))
        compose.onNodeWithText(s(UiR.string.fab_new_folder)).tap()
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.folder_name))).performTextInput("manga")
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).tap()
        waitFor(s(UiR.string.folder_name_taken))
        compose.onNode(hasSetTextAction() and hasText(s(UiR.string.folder_name))).performTextInput("2")
        compose.onNodeWithText(s(UiR.string.action_add).uppercase()).tap()
        eventually { runBlocking { FolderRepository(db).folders.first().map { it.name }.toSet() } == setOf("Manga", "manga2") }
    }

    @Test fun scrollDoesNotStartDrag() {
        folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        library()
        waitFor("Inkwell")
        val from = rootCenter("Inkwell")
        compose.onRoot().performTouchInput { down(from); moveTo(Offset(from.x, from.y - 200f)); moveTo(Offset(from.x, from.y - 400f)); up() }
        compose.waitForIdle()
        Thread.sleep(300)
        compose.waitForIdle()
        assertNull(folderIdOf("Inkwell"))
        assertTrue(opened.isEmpty())
    }

    @Test fun longPressDragOntoFolderMovesSite() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        library()
        waitFor("Inkwell")
        val from = rootCenter("Inkwell")
        compose.onRoot().performTouchInput { down(from) }
        compose.mainClock.advanceTimeBy(700)
        // A finger near the list's edge scrolls it while lifted: aim at where the folder is now.
        compose.waitForIdle()
        val to = rootCenter("Manga")
        compose.onRoot().performTouchInput { moveTo(Offset((from.x + to.x) / 2, (from.y + to.y) / 2)); moveTo(to); up() }
        eventually { folderIdOf("Inkwell") == f }
        assertTrue("a drag is not a tap", opened.isEmpty())
    }

    @Test fun dropBelowTheListNeverMovesASiteIntoAFolder() {
        folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        library()
        waitFor("Inkwell")
        val from = rootCenter("Inkwell")
        compose.onRoot().performTouchInput { down(from) }
        compose.mainClock.advanceTimeBy(700)
        compose.onRoot().performTouchInput { moveTo(Offset(from.x, from.y + 300f)); up() }
        compose.waitForIdle()
        Thread.sleep(300)
        assertNull(folderIdOf("Inkwell"))
    }

    @Test fun dragOutOfAFolderOntoRemoveTargetMovesSiteToRoot() {
        val f = folder("Manga")
        inFolder("Hidden", "https://hidden.example.org/", f)
        library()
        waitFor("Manga")
        compose.onNodeWithText("Manga").tap()
        waitFor("Hidden")
        val from = rootCenter("Hidden")
        compose.onRoot().performTouchInput { down(from) }
        compose.mainClock.advanceTimeBy(700)
        waitFor(s(UiR.string.folder_remove_drop))
        val to = rootCenter(s(UiR.string.folder_remove_drop))
        compose.onRoot().performTouchInput { moveTo(Offset(from.x, (from.y + to.y) / 2)); moveTo(to); up() }
        eventually { folderIdOf("Hidden") == null }
    }

    private fun names() = saved().map { it.name }
    private fun dragTo(from: Offset, to: Offset) {
        compose.onRoot().performTouchInput { down(from) }
        compose.mainClock.advanceTimeBy(700)
        compose.onRoot().performTouchInput { moveTo(Offset(from.x, (from.y + to.y) / 2)); moveTo(to); up() }
    }

    @Test fun dragASiteAboveAnotherSavesTheNewOrder() {
        add("Alpha", "https://a.example.org/")
        add("Beta", "https://b.example.org/")
        library()
        waitFor("Beta")
        val beta = rootCenter("Beta")
        val alpha = rootCenter("Alpha")
        dragTo(beta, Offset(alpha.x, alpha.y - 30f))
        eventually { names() == listOf("Beta", "Alpha") }
        assertTrue("a drag is not a tap", opened.isEmpty())
    }

    @Test fun aSiteCanBeDraggedAboveAFolderAndAFolderBackAboveASite() {
        val f = folder("Manga")
        add("Alpha", "https://a.example.org/")
        library()
        waitFor("Alpha")
        val alpha = rootCenter("Alpha")
        val manga = rootCenter("Manga")
        dragTo(alpha, Offset(manga.x, manga.y - 40f))
        eventually { rootItems(runBlocking { FolderRepository(db).folders.first() }, saved()).first().key == LibraryItemKey.OfSite(saved().single().id) }
        // Now the folder, held and dragged back above the site.
        waitFor("Manga")
        val folderAt = rootCenter("Manga")
        val siteAt = rootCenter("Alpha")
        dragTo(folderAt, Offset(siteAt.x, siteAt.y - 30f))
        eventually { rootItems(runBlocking { FolderRepository(db).folders.first() }, saved()).first().key == LibraryItemKey.OfFolder(f) }
        assertTrue("holding a folder drags it; it does not open the rename sheet", !shown(s(UiR.string.folder_rename)))
    }

    @Test fun searchingDoesNotAllowReordering() {
        add("Alpha", "https://a.example.org/")
        add("Beta", "https://b.example.org/")
        library()
        waitFor("Beta")
        compose.onNode(hasSetTextAction()).performTextInput("example")
        compose.waitForIdle()
        val beta = rootCenter("Beta")
        val alpha = rootCenter("Alpha")
        dragTo(beta, Offset(alpha.x, alpha.y - 30f))
        compose.waitForIdle()
        Thread.sleep(300)
        compose.waitForIdle()
        assertEquals(listOf("Alpha", "Beta"), names())
    }

    @Test fun gearFolderPickerMovesSite() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", null)
        library()
        waitFor("Inkwell")
        openSheet()
        waitFor(s(UiR.string.site_settings))
        compose.onNodeWithText(s(UiR.string.site_folder)).tap()
        eventually { compose.onAllNodesWithText("Manga").fetchSemanticsNodes().size >= 2 }
        compose.onAllNodesWithText("Manga").onLast().tap()
        eventually { folderIdOf("Inkwell") == f }
    }

    @Test fun theFolderMoreButtonOffersRenameAndDelete() {
        val f = folder("Manga")
        inFolder("Inkwell", "https://comics.example.org/", f)
        library()
        waitFor("Manga")
        compose.onNodeWithContentDescription(s(UiR.string.cd_more)).tap()
        waitFor(s(UiR.string.folder_rename))
        compose.onNodeWithText(s(UiR.string.folder_delete)).tap()
        waitFor(s(UiR.string.folder_delete_body))
        compose.onAllNodesWithText(s(UiR.string.action_delete)).onLast().tap()
        eventually { runBlocking { FolderRepository(db).folders.first().isEmpty() } }
        eventually { folderIdOf("Inkwell") == null }
    }

    @Test fun historyListsVisitsAndRemovesOneOrAll() {
        runBlocking {
            history.record("https://comics.example.org/ch/1", "First visit")
            history.record("https://comics.example.org/ch/2", "Second visit")
        }
        val vm = models.keep(LibraryViewModel(sites, settings, history, gemini.engine, gemini.keys, FolderRepository(db)))
        compose.setContent { HistoryScreen(onOpen = { opened += it }, vm = vm) }
        waitFor("Second visit")
        compose.onNodeWithText("First visit").tap()
        assertEquals(listOf("https://comics.example.org/ch/1"), opened)
        compose.onAllNodesWithContentDescriptionFirst(s(UiR.string.cd_remove)).tap()
        eventually { runBlocking { history.recent.first().size == 1 } }
        compose.onNodeWithText(s(UiR.string.action_clear)).tap()
        waitFor(s(UiR.string.history_empty))
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithContentDescriptionFirst(cd: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(cd))[0]
}
