package com.smnexstudio.panelglass.feature.browser

import androidx.compose.ui.graphics.ImageBitmap
import com.smnexstudio.panelglass.core.model.IntRect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

/** Which "translating" markers a newly arrived patch resolves. */
class PendingMarkersTest {
    private val fakeImage = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageBitmap::class.java)) { _, _, _ -> null } as ImageBitmap

    private fun patch(l: Float, t: Float, w: Float, h: Float) = ScreenPatch(fakeImage, l, t, w, h)
    private fun marker(l: Float, t: Float, w: Float, h: Float, capture: Int = 1) = PendingBubble(capture, l, t, w, h)

    @Test
    fun thePatchOverABubblesTextResolvesItsMarker() {
        val bubble = marker(100f, 200f, 80f, 120f)
        // A patch is a bit larger than the text box it replaces.
        assertEquals(listOf(bubble), resolvedBy(listOf(bubble), patch(94f, 194f, 92f, 132f)))
    }

    @Test
    fun aNeighbourThePatchOnlyGrazesKeepsItsMarker() {
        val mine = marker(100f, 200f, 80f, 120f)
        val neighbour = marker(170f, 200f, 80f, 120f)   // overlaps the patch by 16 of 80 px wide
        assertEquals(listOf(mine), resolvedBy(listOf(mine, neighbour), patch(96f, 196f, 90f, 128f)))
    }

    @Test
    fun aPatchCoveringHalfTheBubbleCounts() {
        val bubble = marker(0f, 0f, 100f, 100f)
        assertEquals(listOf(bubble), resolvedBy(listOf(bubble), patch(0f, 0f, 100f, 50f)))
        assertEquals(emptyList<PendingBubble>(), resolvedBy(listOf(bubble), patch(0f, 0f, 100f, 49f)))
    }

    @Test
    fun aPatchElsewhereResolvesNothing() {
        assertEquals(emptyList<PendingBubble>(), resolvedBy(listOf(marker(0f, 0f, 50f, 50f)), patch(500f, 500f, 50f, 50f)))
        assertEquals(emptyList<PendingBubble>(), resolvedBy(emptyList(), patch(0f, 0f, 50f, 50f)))
    }

    @Test
    fun aMarkerIsPlacedInCssPixelsLikeAPatch() {
        assertEquals(IntRect(200, 400, 360, 640), marker(100f, 200f, 80f, 120f).rectAt(2f))
        assertEquals(30f, marker(10f, 20f, 30f, 40f).at(5f, 6f).width)
    }
}
