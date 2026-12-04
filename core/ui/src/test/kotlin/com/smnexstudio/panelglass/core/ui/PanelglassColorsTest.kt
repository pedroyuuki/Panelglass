package com.smnexstudio.panelglass.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.smnexstudio.panelglass.core.model.AppTheme
import com.smnexstudio.panelglass.core.model.ThemeMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The eight palettes (four themes, each light and dark): which one a theme and mode resolve to, and WCAG contrast for
 * the pairs the app draws text on (4.5:1 for body text, 3:1 for icons and large text).
 */
class PanelglassColorsTest {
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private val all = AppTheme.entries.flatMap { t -> listOf(false, true).map { d -> Triple(t, d, colorsFor(t, d)) } }

    @Test fun thereAreEightDistinctPalettes() {
        assertEquals(8, all.size)
        assertEquals(8, all.map { it.third }.distinct().size)
        assertEquals(8, all.map { it.third.bg to it.third.ink }.distinct().size)
    }

    @Test fun lightIsTheDefaultAndDarkIsMarked() {
        for (theme in AppTheme.entries) {
            assertSame(colorsFor(theme, dark = false), colorsFor(theme))
            assertFalse(colorsFor(theme, false).dark)
            assertTrue(colorsFor(theme, true).dark)
            assertNotEquals(colorsFor(theme, false).bg, colorsFor(theme, true).bg)
        }
    }

    @Test fun aDarkPageIsDarkAndItsTextIsLight() {
        for ((theme, dark, c) in all) {
            if (dark) {
                assertTrue(c.bg.luminance() < 0.05f, "$theme dark page")
                assertTrue(c.ink.luminance() > 0.5f, "$theme dark text")
            } else {
                assertTrue(c.bg.luminance() > 0.5f, "$theme light page")
                assertTrue(c.ink.luminance() < 0.05f, "$theme light text")
            }
        }
    }

    @Test fun bodyTextReadsOnItsSurface() {
        for ((theme, dark, c) in all) {
            val name = "$theme ${if (dark) "dark" else "light"}"
            assertTrue(contrast(c.ink, c.bg) >= 4.5, "$name ink on page: ${contrast(c.ink, c.bg)}")
            assertTrue(contrast(c.ink, c.card) >= 4.5, "$name ink on card: ${contrast(c.ink, c.card)}")
            assertTrue(contrast(c.inkSoft, c.card) >= 4.5, "$name soft ink on card: ${contrast(c.inkSoft, c.card)}")
            assertTrue(contrast(c.onYellow, c.yellow) >= 4.5, "$name text on the accent: ${contrast(c.onYellow, c.yellow)}")
            assertTrue(contrast(c.onChrome, c.chrome) >= 4.5, "$name text on the reader bars: ${contrast(c.onChrome, c.chrome)}")
            assertTrue(contrast(c.onBadge, c.badge) >= 4.5, "$name badge: ${contrast(c.onBadge, c.badge)}")
            assertTrue(contrast(c.error, c.bg) >= 3.0, "$name error on page: ${contrast(c.error, c.bg)}")
        }
    }

    @Test fun iconsAndTheAccentShowOnTheDarkPalettes() {
        for ((theme, dark, c) in all.filter { it.second }) {
            assertTrue(contrast(c.inkFaint, c.card) >= 3.0, "$theme faint ink on card: ${contrast(c.inkFaint, c.card)}")
            assertTrue(contrast(c.yellow, c.bg) >= 3.0, "$theme accent on page: ${contrast(c.yellow, c.bg)}")
            assertTrue(contrast(c.skyDeep, c.card) >= 3.0, "$theme link colour on card: ${contrast(c.skyDeep, c.card)}")
            assertTrue(dark)
        }
    }

    /** The reader's bars are a dark surface in both modes: the light mode keeps what it always was (the theme's ink). */
    @Test fun theReaderBarsStayDarkInBothModes() {
        for ((theme, _, c) in all) {
            assertTrue(c.chrome.luminance() < 0.05f, "$theme chrome")
            assertTrue(c.onChrome.luminance() > 0.5f, "$theme text on chrome")
        }
        for (theme in AppTheme.entries) {
            val light = colorsFor(theme, false)
            assertEquals(light.ink, light.chrome)
            assertEquals(light.bg, light.onChrome)
        }
    }

    @Test fun panelPopOutlinesInvertToALightInkInDark() {
        val light = colorsFor(AppTheme.PANEL_POP, false)
        val dark = colorsFor(AppTheme.PANEL_POP, true)
        assertEquals(light.border, light.outline)
        assertEquals(dark.border, dark.outline)
        assertTrue(light.outline.luminance() < 0.05f)
        assertTrue(dark.outline.luminance() > 0.5f)
    }

    @Test fun materialSchemeFollowsThePalette() {
        for ((theme, dark, c) in all) {
            val scheme = materialSchemeFor(c)
            assertEquals(c.bg, scheme.background, "$theme background")
            assertEquals(c.card, scheme.surface, "$theme surface")
            assertEquals(c.ink, scheme.onSurface, "$theme onSurface")
            assertEquals(c.yellow, scheme.primary, "$theme primary")
            assertEquals(c.onYellow, scheme.onPrimary, "$theme onPrimary")
            assertEquals(dark, scheme.background.luminance() < 0.5f)
        }
    }

    @Test fun followThePhoneResolvesWithTheSystemFlag() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemDark = false))
        for (system in listOf(true, false)) {
            assertTrue(ThemeMode.DARK.isDark(system))
            assertFalse(ThemeMode.LIGHT.isDark(system))
        }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromId(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromId("neon"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromId("dark"))
    }
}
