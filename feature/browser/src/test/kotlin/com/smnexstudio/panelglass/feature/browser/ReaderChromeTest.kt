package com.smnexstudio.panelglass.feature.browser

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.smnexstudio.panelglass.core.ui.R as UiR

/** The reader's frame: the eye button, what clean mode hides, and back leaving clean mode first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderChromeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun s(id: Int) = context.getString(id)

    private var cleanNow = false

    private fun frame(startClean: Boolean = false, problem: Boolean = false) {
        compose.setContent {
            var clean by rememberSaveable { mutableStateOf(startClean) }
            cleanNow = clean
            ReaderChromeFrame(
                clean = clean, problem = problem, onCleanChange = { clean = it },
                top = { Text("top bar") },
                bottom = { Text("bottom bar") },
                page = { Box(Modifier.size(100.dp)) { Text("page") } },
            )
        }
    }

    @Test fun eyeButtonNamesWhatATapDoesInBothStates() {
        frame()
        compose.onNodeWithContentDescription(s(UiR.string.reader_hide_bars)).assertIsDisplayed()
        compose.onNodeWithContentDescription(s(UiR.string.reader_hide_bars)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(s(UiR.string.reader_show_bars)).assertIsDisplayed()
        compose.onNodeWithContentDescription(s(UiR.string.reader_show_bars)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(s(UiR.string.reader_hide_bars)).assertIsDisplayed()
    }

    @Test fun cleanModeKeepsOnlyThePageAndTheButton() {
        frame()
        compose.onNodeWithText("top bar").assertIsDisplayed()
        compose.onNodeWithText("bottom bar").assertIsDisplayed()
        compose.onNodeWithContentDescription(s(UiR.string.reader_hide_bars)).performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText("top bar").assertDoesNotExist()
        compose.onNodeWithText("bottom bar").assertDoesNotExist()
        compose.onNodeWithText("page").assertIsDisplayed()
        compose.onNodeWithContentDescription(s(UiR.string.reader_show_bars)).assertIsDisplayed()
    }

    @Test fun backInCleanModeLeavesCleanModeFirst() {
        frame(startClean = true)
        assertTrue(cleanNow)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertFalse(cleanNow)
        compose.onNodeWithText("top bar").assertIsDisplayed()
        compose.onNodeWithText("bottom bar").assertIsDisplayed()
    }

    @Test fun aProblemInCleanModeIsSignalledAndATapBringsTheBarsBack() {
        frame(startClean = true, problem = true)
        compose.onNodeWithContentDescription(s(UiR.string.reader_show_bars_error)).assertIsDisplayed()
        compose.onNodeWithContentDescription(s(UiR.string.reader_show_bars_error)).performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertFalse(cleanNow)
        compose.onNodeWithText("bottom bar").assertIsDisplayed()
    }

    @Test fun aProblemInNormalModeLeavesTheButtonAlone() {
        frame(startClean = false, problem = true)
        compose.onNodeWithContentDescription(s(UiR.string.reader_hide_bars)).assertIsDisplayed()
    }

    @Test fun aToggleRecapturesOnlyWhileASessionRunsAndNeverInterruptsAScan() {
        assertEquals(ChromeToggle.Action.RECAPTURE, ChromeToggle.action(sessionActive = true, scanning = false))
        assertEquals(ChromeToggle.Action.NONE, ChromeToggle.action(sessionActive = false, scanning = false))
        assertEquals(ChromeToggle.Action.AFTER_SCAN, ChromeToggle.action(sessionActive = true, scanning = true))
        assertEquals(ChromeToggle.Action.NONE, ChromeToggle.action(sessionActive = false, scanning = true))
    }
}
