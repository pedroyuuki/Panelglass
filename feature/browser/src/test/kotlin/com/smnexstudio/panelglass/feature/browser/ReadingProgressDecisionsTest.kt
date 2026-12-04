package com.smnexstudio.panelglass.feature.browser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadingProgressDecisionsTest {
    @Test fun timeoutThenFirstPageStillRestores() {
        val gate = RestoreGate().apply { expect() }
        assertTrue(gate.holdsAutoStart)
        assertTrue(gate.expireHold())
        assertFalse(gate.holdsAutoStart)
        assertTrue(gate.pending) // nothing may be saved yet
        assertTrue(gate.takeFirstPage()) // the late first page is still "first": it restores
        assertFalse(gate.pending)
        assertFalse(gate.takeFirstPage())
    }

    @Test fun timeoutAfterFirstPageDoesNothing() {
        val gate = RestoreGate().apply { expect() }
        gate.takeFirstPage()
        assertFalse(gate.expireHold())
    }

    @Test fun noExpectationMeansNothingPending() {
        val gate = RestoreGate()
        assertFalse(gate.pending)
        assertTrue(gate.takeFirstPage())
        gate.expect()
        assertFalse(gate.pending)
    }

    @Test fun redirectedFirstPageKeepsTheSavedSpot() {
        assertEquals(FirstPage.KEEP, firstPageAction(true, "https://x.com/c/12", "https://x.com/login?next=/c/12"))
    }

    @Test fun firstPageOnTheSavedAddressRestores() {
        assertEquals(FirstPage.RESTORE, firstPageAction(true, "https://x.com/c/12", "https://x.com/c/12/"))
    }

    @Test fun firstPageWithoutProgressIsAVisit() {
        assertEquals(FirstPage.VISIT, firstPageAction(false, null, "https://x.com/"))
    }

    @Test fun spotUsesTheCurrentAddressOfASinglePageApp() {
        assertEquals("https://x.com/c/2", spotUrl("https://x.com/c/1", "https://x.com/c/2"))
        assertEquals("https://x.com/c/1", spotUrl("https://x.com/c/1", null))
        assertEquals("https://x.com/c/1", spotUrl("https://x.com/c/1", ""))
    }
}
