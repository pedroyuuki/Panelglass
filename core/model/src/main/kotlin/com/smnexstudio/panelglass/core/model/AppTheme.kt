package com.smnexstudio.panelglass.core.model

enum class AppTheme(val id: String, val label: String, val subtitle: String) {
    DEFAULT("default", "Default", "Warm off-white and signature yellow"),
    PANEL_POP("panel_pop", "Panel Pop", "Neo-brutalist comic · bold outlines"),
    SOFT_BLOOM("soft_bloom", "Soft Bloom", "Pastel · rounded & diffused lavender"),
    PAPER_INK("paper_ink", "Paper & Ink", "Minimal editorial · warm paper & serif");

    companion object {
        fun fromId(id: String?): AppTheme =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) } ?: DEFAULT
    }
}

/** Light or dark look, independent of the [AppTheme]; [SYSTEM] follows the phone and is the default. */
enum class ThemeMode(val id: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    /** Whether the dark palette is in force, given the phone's own setting. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SYSTEM
    }
}
