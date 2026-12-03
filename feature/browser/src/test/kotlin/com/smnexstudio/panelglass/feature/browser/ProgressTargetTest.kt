package com.smnexstudio.panelglass.feature.browser

import com.smnexstudio.panelglass.core.model.Site
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ProgressTargetTest {
    @Test fun cardOpenSavesOnSameHost() {
        assertEquals(3L, ProgressTarget.siteIdToSave(3, Site(id = 3, name = "X", url = "https://x.com/t/a"), "https://x.com/chapter/9"))
    }

    @Test fun historyOpenDoesNotSave() {
        assertNull(ProgressTarget.siteIdToSave(null, Site(id = 3, name = "X", url = "https://x.com"), "https://x.com/c"))
    }

    @Test fun otherHostDoesNotSave() {
        assertNull(ProgressTarget.siteIdToSave(3, Site(id = 3, name = "X", url = "https://x.com"), "https://login.y.com"))
    }
}
