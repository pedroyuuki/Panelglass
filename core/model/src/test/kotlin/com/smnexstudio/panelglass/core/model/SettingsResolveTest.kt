package com.smnexstudio.panelglass.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SettingsResolveTest {
    private val settings = Settings(engineId = EngineId.GEMINI, models = mapOf(EngineId.GEMINI to "g-flash"))

    @Test fun siteWithEngineAndModelUsesIt() {
        val cfg = settings.resolve(Site(name = "s", url = "https://s.example", engineId = EngineId.GEMINI, model = "g-pro"))
        assertEquals(EngineId.GEMINI, cfg.engineId)
        assertEquals("g-pro", cfg.model)
    }

    @Test fun siteEngineWithoutModelUsesGlobalModelOfThatEngine() {
        val cfg = settings.resolve(Site(name = "s", url = "https://s.example", engineId = EngineId.GEMINI))
        assertEquals("g-flash", cfg.model)
    }

    @Test fun siteModelWithoutEngineIsIgnored() {
        val cfg = settings.resolve(Site(name = "s", url = "https://s.example", model = "x"))
        assertEquals(EngineId.GEMINI, cfg.engineId)
        assertEquals("g-flash", cfg.model)
    }

    @Test fun retiredSiteModelFallsBack() {
        val cfg = Settings(engineId = EngineId.GOOGLE).resolve(Site(name = "s", url = "https://s.example", engineId = EngineId.GEMINI, model = "gemini-2.0-flash"))
        assertEquals(EngineId.GEMINI.defaultModel, cfg.model)
    }

    @Test fun engineWithoutModelHasNullModel() {
        assertNull(Settings(engineId = EngineId.GOOGLE).resolve(null).model)
    }

    @Test fun siteChoiceDefaultEngineWithoutOwnModelIsNoOverride() {
        assertEquals(null to null, settings.siteChoice(EngineId.GEMINI, null))
        assertEquals(null to null, settings.siteChoice(EngineId.GEMINI, "g-flash"))
        assertEquals(null to null, settings.siteChoice(null, null))
    }

    @Test fun siteChoiceOwnModelBindsItsEngine() {
        assertEquals(EngineId.GEMINI to "g-pro", settings.siteChoice(EngineId.GEMINI, " g-pro "))
        assertEquals(EngineId.GEMINI to "g-pro", settings.siteChoice(null, "g-pro"))
        assertEquals(EngineId.GOOGLE to null, settings.siteChoice(EngineId.GOOGLE, "ignored"))
    }

    @Test fun withEngineSwapsEngineAndModelTogether() {
        val base = settings.resolve(null)
        assertEquals("g-pro", base.withEngine(EngineId.GEMINI, settings, " g-pro ").model)
        assertEquals("g-flash", base.withEngine(EngineId.GEMINI, settings, "").model)
        val google = base.withEngine(EngineId.GOOGLE, settings, "g-pro")
        assertEquals(EngineId.GOOGLE, google.engineId)
        assertNull(google.model)
    }
}
