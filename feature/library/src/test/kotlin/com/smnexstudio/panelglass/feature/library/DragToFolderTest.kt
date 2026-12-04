package com.smnexstudio.panelglass.feature.library

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
        assertEquals(false, state.start(99, Offset(1f, 1f)))
        assertNull(state.draggingId)
        state.reportCard(5, Rect(0f, 0f, 10f, 10f))
        assertEquals(true, state.start(5, Offset(1f, 1f)))
    }

    @Test fun actionStripIsOnTheRightInLtrAndOnTheLeftInRtl() {
        assertEquals(true, inTrailingZone(290f, 0f, 300f, 96f, rtl = false))
        assertEquals(false, inTrailingZone(10f, 0f, 300f, 96f, rtl = false))
        assertEquals(true, inTrailingZone(10f, 0f, 300f, 96f, rtl = true))
        assertEquals(false, inTrailingZone(290f, 0f, 300f, 96f, rtl = true))
    }
}
