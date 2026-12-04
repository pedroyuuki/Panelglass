package com.smnexstudio.panelglass.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollCaptureTest {
    @Test fun `nothing new on screen, no capture`() {
        assertEquals(ScrollCapture.Action.NONE, ScrollCapture.action(wanted = false, busy = false))
        assertEquals(ScrollCapture.Action.NONE, ScrollCapture.action(wanted = false, busy = true))
    }

    @Test fun `idle, captures at once`() =
        assertEquals(ScrollCapture.Action.NOW, ScrollCapture.action(wanted = true, busy = false))

    @Test fun `a running capture is not cancelled, the new viewport waits for it`() =
        assertEquals(ScrollCapture.Action.AFTER_CURRENT, ScrollCapture.action(wanted = true, busy = true))
}
