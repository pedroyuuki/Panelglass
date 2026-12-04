package com.smnexstudio.panelglass.feature.browser

import com.smnexstudio.panelglass.core.model.Site
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Where an engine or model picked in the reader is saved. */
class SiteEngineChoiceTest {
    @Test fun savedSiteWritesToSite() {
        assertEquals(SiteEngineChoice.Target.SITE, SiteEngineChoice.target(Site(id = 3, name = "A", url = "https://a.com")))
    }

    @Test fun noSiteWritesGlobal() {
        assertEquals(SiteEngineChoice.Target.GLOBAL, SiteEngineChoice.target(null))
    }
}
