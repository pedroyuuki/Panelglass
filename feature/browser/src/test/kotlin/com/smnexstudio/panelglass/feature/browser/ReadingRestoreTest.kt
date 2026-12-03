package com.smnexstudio.panelglass.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric: the parsing uses org.json, which the plain JVM unit-test classpath only stubs.
@RunWith(RobolectricTestRunner::class)
class ReadingRestoreTest {
    private fun plan(key: String? = "https://x/p3.jpg", offset: Float? = 120f, fraction: Float? = 0.5f) =
        RestorePlan(key, offset, fraction)

    @Test fun unstableKeysAreNotAnchors() {
        val s = parseReadingSpot("\"{\\\"k\\\":\\\"blob:https://x/1\\\",\\\"o\\\":10,\\\"f\\\":0.3}\"")
        assertNotNull(s)
        assertNull(s!!.anchorKey)
        assertEquals(0.3f, s.fraction!!, 0f)
    }

    @Test fun stableKeyKeepsItsOffset() {
        val s = parseReadingSpot("\"{\\\"k\\\":\\\"https://x/p3.jpg\\\",\\\"o\\\":120,\\\"f\\\":0.3}\"")!!
        assertEquals("https://x/p3.jpg", s.anchorKey)
        assertEquals(120f, s.anchorOffset!!, 0f)
    }

    @Test fun anchorWins() {
        assertEquals(RestoreStep.ScrollTo(5120f), plan().next(5000f, 10_000f, 1000f, 0))
    }

    @Test fun fractionWhenPageTallEnough() {
        assertEquals(RestoreStep.ScrollTo(4500f), plan(key = null, offset = null).next(null, 10_000f, 1000f, 0))
    }

    @Test fun waitsWhilePageShort() {
        assertEquals(RestoreStep.Wait, plan().next(null, 1500f, 1000f, 0))
    }

    @Test fun givesUpAfterDeadline() {
        assertEquals(RestoreStep.GiveUp, plan().next(null, 1500f, 1000f, 10_001))
    }

    @Test fun anchorCorrectsAFractionScroll() {
        val p = plan()
        assertEquals(RestoreStep.ScrollTo(4500f), p.next(null, 10_000f, 1000f, 0))
        assertTrue(!p.done)
        assertEquals(RestoreStep.Wait, p.next(null, 10_000f, 1000f, 300))
        assertEquals(RestoreStep.ScrollTo(5120f), p.next(5000f, 10_000f, 1000f, 600))
        assertTrue(p.done)
    }

    @Test fun stopsAfterTwoAnchorTriesOnceFractionApplied() {
        val p = plan()
        p.next(null, 10_000f, 1000f, 0)
        assertEquals(RestoreStep.Wait, p.next(null, 10_000f, 1000f, 300))
        assertEquals(RestoreStep.Wait, p.next(null, 10_000f, 1000f, 600))
        assertEquals(RestoreStep.GiveUp, p.next(null, 10_000f, 1000f, 900))
    }

    @Test fun rejectsGarbage() {
        assertNull(parseReadingSpot("null"))
        assertNull(parseReadingSpot(null))
        assertNull(parseReadingSpot("\"{\\\"f\\\":7}\""))
        assertNull(parseReadingSpot("\"{\\\"k\\\":\\\"" + "a".repeat(1025) + "\\\",\\\"o\\\":1,\\\"f\\\":0.2}\""))
    }

    @Test fun parsesAnchorY() {
        assertEquals(840f, parseAnchorY("\"{\\\"y\\\":840}\"")!!, 0f)
        assertNull(parseAnchorY("\"{\\\"y\\\":null}\""))
    }

    @Test fun sameAddressIgnoresSchemeAndTrailingSlash() {
        assertTrue(sameAddress("http://x.com/c/1/", "https://x.com/c/1"))
        assertTrue(!sameAddress("https://x.com/c/1", "https://x.com/c/2"))
        assertTrue(!sameAddress(null, "https://x.com/c/1"))
    }
}
