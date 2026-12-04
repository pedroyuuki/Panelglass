package com.smnexstudio.panelglass.feature.library

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.FolderRepository
import com.smnexstudio.panelglass.core.data.repo.HistoryRepository
import com.smnexstudio.panelglass.core.data.repo.SiteRepository
import com.smnexstudio.panelglass.core.model.Site
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.smnexstudio.panelglass.core.ui.R as UiR

/** The Favorites tab over a real Room database in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavoritesScreenTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun after() { models.clear(); db.close() } }).around(compose)
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: PanelglassDb
    private lateinit var sites: SiteRepository
    private val models = TestViewModels()
    private val opened = mutableListOf<String>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).allowMainThreadQueries().build()
        sites = SiteRepository(db)
    }

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
    private fun s(id: Int) = context.getString(id)

    private fun favorites() {
        val settings = SettingsRepository(memoryDataStore())
        val gemini = FakeGemini(settings)
        val vm = models.keep(LibraryViewModel(sites, settings, HistoryRepository(db), gemini.engine, gemini.keys, FolderRepository(db)))
        compose.setContent { FavoritesScreen(onOpenSite = { opened += it.url }, vm = vm) }
    }

    private fun eventually(done: () -> Boolean) {
        repeat(100) {
            compose.waitForIdle()
            if (done()) return
            Thread.sleep(50)
        }
        compose.waitForIdle()
        assertTrue("condition not met within 5 s", done())
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun add(name: String, favorite: Boolean, lastReadAt: Long? = null) =
        runBlocking { sites.add(Site(name = name, url = "https://${name.lowercase()}.example.org/", favorite = favorite, lastReadAt = lastReadAt)) }

    @Test fun showsOnlyFavoritesInLastReadOrder() {
        add("Alpha", favorite = true, lastReadAt = 1_000L)
        add("Beta", favorite = false, lastReadAt = 9_000L)
        add("Gamma", favorite = true, lastReadAt = 5_000L)
        add("Delta", favorite = true)
        favorites()
        eventually { shown("Gamma") && shown("Alpha") && shown("Delta") }
        assertTrue(!shown("Beta"))
        val y = listOf("Gamma", "Alpha", "Delta").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(y.sorted(), y)
    }

    @Test fun emptyStateText() {
        add("Beta", favorite = false)
        favorites()
        compose.onNodeWithText(s(UiR.string.favorites_empty)).assertExists()
    }

    @Test fun unstarRemovesFromList() {
        add("Alpha", favorite = true)
        favorites()
        eventually { shown("Alpha") }
        compose.onAllNodesWithContentDescription(s(UiR.string.cd_unfavorite))[0].tap()
        eventually { !shown("Alpha") }
        compose.onNodeWithText(s(UiR.string.favorites_empty)).assertExists()
    }

    @Test fun tapOpensSite() {
        add("Alpha", favorite = true)
        favorites()
        eventually { shown("Alpha") }
        compose.onNodeWithText("Alpha").tap()
        eventually { opened.isNotEmpty() }
        assertEquals(listOf("https://alpha.example.org/"), opened)
    }
}
