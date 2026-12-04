package com.smnexstudio.panelglass.feature.library

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Where a lifted card lands: the target rectangle under the finger, the smallest when they overlap. */
class DragToFolderTest {
    private val folder = DropTarget.Folder(7)
    private val targets = mapOf<DropTarget, Rect>(
        folder to Rect(0f, 100f, 300f, 160f),
        DropTarget.Root to Rect(0f, 0f, 300f, 60f),
    )

    @Test fun pointInsideFolderHitsIt() {
        assertEquals(folder, dropTarget(Offset(150f, 130f), targets))
        assertEquals(DropTarget.Root, dropTarget(Offset(10f, 10f), targets))
    }

    @Test fun pointOutsideHitsNothing() {
        assertNull(dropTarget(Offset(150f, 80f), targets))
        assertNull(dropTarget(Offset(400f, 130f), targets))
    }

    @Test fun overlappingPicksSmallest() {
        val inner = DropTarget.Folder(8)
        val nested = targets + (inner to Rect(100f, 110f, 150f, 130f))
        assertEquals(inner, dropTarget(Offset(120f, 120f), nested))
        assertEquals(folder, dropTarget(Offset(250f, 120f), nested))
    }

    @Test fun startOnAnUnknownCardLiftsNothing() {
        val state = DragState()
        assertEquals(false, state.start(LibraryItemKey.OfSite(99), Offset(1f, 1f), emptyList()))
        assertNull(state.draggingKey)
        state.reportCard(LibraryItemKey.OfSite(5), Rect(0f, 0f, 10f, 10f))
        assertEquals(true, state.start(LibraryItemKey.OfSite(5), Offset(1f, 1f), listOf(LibraryItemKey.OfSite(5))))
    }

    @Test fun actionStripIsOnTheRightInLtrAndOnTheLeftInRtl() {
        assertEquals(true, inTrailingZone(290f, 0f, 300f, 96f, rtl = false))
        assertEquals(false, inTrailingZone(10f, 0f, 300f, 96f, rtl = false))
        assertEquals(true, inTrailingZone(10f, 0f, 300f, 96f, rtl = true))
        assertEquals(false, inTrailingZone(290f, 0f, 300f, 96f, rtl = true))
    }

    // ---- Into a folder, or insert among the others ----

    private val siteA = LibraryItemKey.OfSite(1)
    private val folderF = LibraryItemKey.OfFolder(2)
    private val siteB = LibraryItemKey.OfSite(3)
    private val lifted = LibraryItemKey.OfSite(9)
    // Three 100-high rows stacked from 0: a site, a folder, a site.
    private val rows = listOf(siteA to Rect(0f, 0f, 300f, 100f), folderF to Rect(0f, 100f, 300f, 200f), siteB to Rect(0f, 200f, 300f, 300f))

    @Test fun aSiteOverTheMiddleOfAFolderGoesInto() {
        assertEquals(DropDecision.Into(2), dropDecision(Offset(150f, 150f), rows, lifted))
        assertEquals(DropDecision.Into(2), dropDecision(Offset(150f, 125f), rows, lifted))
        assertEquals(DropDecision.Into(2), dropDecision(Offset(150f, 175f), rows, lifted))
    }

    @Test fun theEdgesOfAFolderReorder() {
        // Top fifth: still above the folder's centre, so before it; bottom fifth: after it.
        assertEquals(DropDecision.InsertAt(1), dropDecision(Offset(150f, 110f), rows, lifted))
        assertEquals(DropDecision.InsertAt(2), dropDecision(Offset(150f, 190f), rows, lifted))
    }

    @Test fun aFolderNeverGoesIntoAFolder() {
        assertEquals(DropDecision.InsertAt(1), dropDecision(Offset(150f, 140f), rows, LibraryItemKey.OfFolder(8)))
        assertEquals(DropDecision.InsertAt(2), dropDecision(Offset(150f, 160f), rows, LibraryItemKey.OfFolder(8)))
    }

    @Test fun insertIndexCountsTheCentresThePointerHasPassed() {
        assertEquals(DropDecision.InsertAt(0), dropDecision(Offset(150f, -20f), rows, lifted))
        assertEquals(DropDecision.InsertAt(0), dropDecision(Offset(150f, 40f), rows, lifted))
        assertEquals(DropDecision.InsertAt(1), dropDecision(Offset(150f, 60f), rows, lifted))
        assertEquals(DropDecision.InsertAt(3), dropDecision(Offset(150f, 900f), rows, lifted))
    }

    @Test fun aSiteOverASiteOnlyReorders() {
        assertEquals(DropDecision.InsertAt(2), dropDecision(Offset(150f, 240f), rows, lifted))
    }

    @Test fun aPointerOutsideTheFolderSideways_doesNotGoInto() {
        assertEquals(DropDecision.InsertAt(1), dropDecision(Offset(500f, 150f), rows, lifted))
    }
}
