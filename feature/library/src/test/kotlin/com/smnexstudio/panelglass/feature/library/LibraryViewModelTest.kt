package com.smnexstudio.panelglass.feature.library

import android.content.Context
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
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.ReadingSpot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Sites list: an address is saved https only, named from its host when no name is given, with Settings' ad-block
 * default; a language pair equal to Settings' is stored as "no override". Real Room in memory; unconfined main.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: PanelglassDb
    private lateinit var sites: SiteRepository
    private lateinit var settings: SettingsRepository
    private lateinit var gemini: FakeGemini

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).build()
        sites = SiteRepository(db)
        settings = SettingsRepository(memoryDataStore())
        gemini = FakeGemini(settings)
    }

    @After fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun vm() = LibraryViewModel(sites, settings, HistoryRepository(db), gemini.engine, gemini.keys, FolderRepository(db))
    private suspend fun saved() = withTimeout(5_000) { sites.sites.first { it.isNotEmpty() } }

    @Test fun anHttpAddressIsSavedAsHttpsAndNamedFromItsHost() = runBlocking<Unit> {
        vm().add("  ", "http://comics.example.org/series/7").join()
        val s = saved().single()
        assertEquals("https://comics.example.org/series/7", s.url)
        assertEquals("Comics", s.name)
    }

    /** `javascript:`, `file:` and the like are never saved as a site. */
    @Test fun anAddressThatIsNotWebIsNotSaved() = runBlocking<Unit> {
        val vm = vm()
        for (bad in listOf("javascript:alert(1)", "file:///sdcard/x.html", "intent://x", "not a url at all")) vm.add("x", bad).join()
        assertTrue(sites.sites.first().isEmpty())
    }

    @Test fun aNewSiteTakesTheAdBlockDefault() = runBlocking<Unit> {
        settings.setAdBlockDefault(false)
        val vm = vm()
        withTimeout(5_000) { vm.settings.first { !it.adBlockDefault } }
        vm.add("Invented", "https://comics.example.org/").join()
        assertEquals(false, saved().single().adBlockEnabled)
    }

    /** An engine and model equal to Settings' are "no override" (null); a different pair is saved, model with engine. */
    @Test fun addStoresEngineAndModelOnlyWhenDifferentFromDefault() = runBlocking<Unit> {
        val vm = vm()
        // Settings: Google Translate, no model of its own.
        vm.add("Same", "https://same.example.org/", engineId = EngineId.GOOGLE, model = null).join()
        vm.add("Gemini", "https://gemini.example.org/", engineId = EngineId.GEMINI, model = "g-pro").join()
        vm.add("Default model", "https://dm.example.org/", engineId = EngineId.GEMINI, model = EngineId.GEMINI.defaultModel).join()
        val all = sites.sites.first().associateBy { it.name }
        assertNull(all.getValue("Same").engineId)
        assertNull(all.getValue("Same").model)
        assertEquals(EngineId.GEMINI, all.getValue("Gemini").engineId)
        assertEquals("g-pro", all.getValue("Gemini").model)
        assertEquals(EngineId.GEMINI, all.getValue("Default model").engineId)
        assertNull(all.getValue("Default model").model)
    }

    @Test fun modelPickedUnderDefaultEngineBindsTheEngine() = runBlocking<Unit> {
        settings.setEngine(EngineId.GEMINI)
        settings.setModel(EngineId.GEMINI, "g-flash")
        val vm = vm()
        withTimeout(5_000) { vm.settings.first { it.engineId == EngineId.GEMINI && it.modelFor(EngineId.GEMINI) == "g-flash" } }
        vm.add("Picked", "https://p.example.org/", engineId = null, model = "g-pro").join()
        vm.add("Default", "https://d.example.org/", engineId = null, model = "g-flash").join()
        val all = sites.sites.first().associateBy { it.name }
        assertEquals(EngineId.GEMINI, all.getValue("Picked").engineId)
        assertEquals("g-pro", all.getValue("Picked").model)
        assertNull(all.getValue("Default").engineId)
        assertNull(all.getValue("Default").model)

        vm.saveFromSheet(all.getValue("Default").copy(model = "g-pro")).join()
        val saved = sites.sites.first().single { it.name == "Default" }
        assertEquals(EngineId.GEMINI, saved.engineId)
        assertEquals("g-pro", saved.model)
        vm.saveFromSheet(saved.copy(engineId = null, model = "g-flash")).join()
        val back = sites.sites.first().single { it.name == "Default" }
        assertNull(back.engineId)
        assertNull(back.model)
    }

    /** The Gemini list is never an empty list that hides a failure: the error is kept (a lost connection, no key). */
    @Test fun geminiModelListFailureIsReported() = runBlocking<Unit> {
        val vm = vm()
        vm.loadModels(EngineId.GEMINI)
        val noKey = vm.modelChoices.value
        assertTrue(noKey.models.isEmpty())
        assertEquals(EngineFailure.MissingKey(EngineId.GEMINI), noKey.error)

        gemini.keys.set(EngineId.GEMINI, "k")
        vm.loadModels(EngineId.GEMINI)
        val offline = withTimeout(5_000) { vm.modelChoices.first { !it.loading } }
        assertTrue(offline.models.isEmpty())
        assertTrue("a network failure: ${offline.error}", offline.error is EngineFailure.Network)

        gemini.listing = """{"models":[{"name":"models/gemini-pro","displayName":"Pro","supportedGenerationMethods":["generateContent"]}]}"""
        vm.loadModels(EngineId.GEMINI)
        val ok = withTimeout(5_000) { vm.modelChoices.first { !it.loading && it.error == null } }
        assertEquals(listOf("gemini-pro"), ok.models)
    }

    @Test fun otherEnginesOfferOnlyTheirSettingsModel() = runBlocking<Unit> {
        settings.setModel(EngineId.CUSTOM, "my-model")
        val vm = vm()
        withTimeout(5_000) { vm.settings.first { it.modelFor(EngineId.CUSTOM) == "my-model" } }
        vm.loadModels(EngineId.CUSTOM)
        assertEquals(listOf("my-model"), vm.modelChoices.value.models)
        vm.loadModels(EngineId.GOOGLE)
        assertTrue(vm.modelChoices.value.models.isEmpty())
        assertNull(vm.modelChoices.value.error)
    }

    @Test fun aTypedModelForCustomIsSavedOnTheSite() = runBlocking<Unit> {
        settings.setModel(EngineId.CUSTOM, "my-model")
        val vm = vm()
        withTimeout(5_000) { vm.settings.first { it.modelFor(EngineId.CUSTOM) == "my-model" } }
        vm.add("Typed", "https://t.example.org/", engineId = EngineId.CUSTOM, model = "  other-model ").join()
        val s = sites.sites.first().single { it.name == "Typed" }
        assertEquals(EngineId.CUSTOM, s.engineId)
        assertEquals("other-model", s.model)
        vm.saveFromSheet(s.copy(model = "third")).join()
        assertEquals("third", sites.sites.first().single { it.name == "Typed" }.model)
    }

    @Test fun changingTheHostClearsProgressButRenamingDoesNot() = runBlocking<Unit> {
        val vm = vm()
        vm.add("Host", "https://old.example.org/", engineId = null).join()
        val s = sites.sites.first().single { it.name == "Host" }
        sites.saveProgress(s.id, ReadingSpot("https://old.example.org/c/3", "Ch 3", 10, null, null, 0.2f))
        vm.saveFromSheet(sites.byId(s.id)!!.copy(url = "https://old.example.org/other")).join()
        assertEquals("https://old.example.org/c/3", sites.byId(s.id)!!.lastUrl)
        vm.saveFromSheet(sites.byId(s.id)!!.copy(url = "https://new.example.org/")).join()
        assertNull(sites.byId(s.id)!!.lastUrl)
    }

    @Test fun customOffersItsProvidersExampleModel() {
        val s = com.smnexstudio.panelglass.core.model.Settings(customBaseUrl = "https://api.deepseek.com", models = mapOf(EngineId.CUSTOM to "my-model"))
        assertEquals(listOf("my-model", "deepseek-chat"), modelSuggestions(s, EngineId.CUSTOM))
        assertTrue(modelSuggestions(s, EngineId.GOOGLE).isEmpty())
    }

    /** Saving the sheet writes what the sheet edits: the progress and folder written meanwhile survive. */
    @Test fun saveFromSheetKeepsProgress() = runBlocking<Unit> {
        val vm = vm()
        vm.add("Invented", "https://comics.example.org/").join()
        val stale = saved().single()
        sites.saveProgress(stale.id, ReadingSpot("https://comics.example.org/ch/3", "Ch 3", 1_000L, "img-2", 0.5f, 0.2f))
        sites.setFavorite(stale, true)
        vm.saveFromSheet(stale.copy(name = "Renamed", adBlockEnabled = false, favorite = false)).join()
        val after = sites.sites.first().single()
        assertEquals("Renamed", after.name)
        assertEquals(false, after.adBlockEnabled)
        assertEquals(false, after.favorite)
        assertEquals("https://comics.example.org/ch/3", after.lastUrl)
        assertEquals("Ch 3", after.lastTitle)
    }

    @Test fun restartReadingClearsProgressOnly() = runBlocking<Unit> {
        val vm = vm()
        vm.add("Invented", "https://comics.example.org/").join()
        val site = saved().single()
        sites.saveProgress(site.id, ReadingSpot("https://comics.example.org/ch/3", "Ch 3", 1_000L, null, null, 0.2f))
        vm.restartReading(site).join()
        val after = sites.sites.first().single()
        assertNull(after.lastUrl)
        assertEquals("Invented", after.name)
    }

    @Test fun togglingFavoriteAndDeletingRemoves() = runBlocking<Unit> {
        val vm = vm()
        vm.add("Invented", "https://comics.example.org/").join()
        vm.toggleFavorite(saved().single()).join()
        assertTrue(sites.sites.first().single().favorite)
        vm.delete(sites.sites.first().single()).join()
        assertTrue(sites.sites.first().isEmpty())
    }

    @Test fun createDuplicateReturnsTaken() = runBlocking<Unit> {
        val vm = vm()
        assertNull(vm.createFolder("Manga"))
        assertEquals(FolderNameProblem.TAKEN, vm.createFolder("  manga "))
        assertEquals(FolderNameProblem.BLANK, vm.createFolder("   "))
        assertEquals(listOf("Manga"), FolderRepository(db).folders.first().map { it.name })
    }

    @Test fun renameReportsTakenAndKeepsTheName() = runBlocking<Unit> {
        val vm = vm()
        vm.createFolder("A"); vm.createFolder("B")
        val b = FolderRepository(db).folders.first().first { it.name == "B" }
        assertEquals(FolderNameProblem.TAKEN, vm.renameFolder(b.id, "a"))
        assertNull(vm.renameFolder(b.id, "C"))
        assertEquals(setOf("A", "C"), FolderRepository(db).folders.first().map { it.name }.toSet())
    }

    @Test fun moveToFolderAndBack() = runBlocking<Unit> {
        val vm = vm()
        vm.add("Invented", "https://comics.example.org/").join()
        vm.createFolder("Manga")
        val folder = FolderRepository(db).folders.first().single()
        val site = saved().single()
        vm.moveToFolder(site.id, folder.id).join()
        assertEquals(folder.id, sites.sites.first().single().folderId)
        vm.moveToFolder(site.id, null).join()
        assertNull(sites.sites.first().single().folderId)
    }

    @Test fun deleteFolderKeepsSites() = runBlocking<Unit> {
        val vm = vm()
        vm.createFolder("Manga")
        val folder = FolderRepository(db).folders.first().single()
        vm.openFolder(folder.id)
        vm.add("Invented", "https://comics.example.org/", folderId = folder.id).join()
        assertEquals(folder.id, saved().single().folderId)
        vm.deleteFolder(folder.id).join()
        assertTrue(FolderRepository(db).folders.first().isEmpty())
        assertNull(sites.sites.first().single().folderId)
        assertNull("the list leaves the deleted folder", vm.openFolderId.value)
    }
}
