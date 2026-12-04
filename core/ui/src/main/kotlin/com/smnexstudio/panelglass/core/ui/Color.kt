package com.smnexstudio.panelglass.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.smnexstudio.panelglass.core.model.AppTheme
import com.smnexstudio.panelglass.core.model.ThemeMode

/** Full semantic color tokens for each theme. */
data class PanelglassColors(
    val bg: Color,
    val card: Color,
    val border: Color,
    val ink: Color,
    val inkRaised: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val yellow: Color,
    val yellowDeep: Color,
    val yellowTint: Color,
    val orange: Color,
    val sky: Color,
    val skyDeep: Color,
    val error: Color,
    val tiles: List<Color>,
    /** True for the dark palettes; picks the system-bar icon colour and Material's dark scheme. */
    val dark: Boolean,
    /** Text and icons on [yellow] (the accent: pills, active tab, check disc): dark on the bright accents, light on the indigo one. */
    val onYellow: Color,
    /** The strong outline and sticker shadow of Panel Pop (near-black in light, light ink in dark); the other themes keep it for the same role. */
    val outline: Color,
    /** Fill of Panel Pop's section-label badge, and the text on it. */
    val badge: Color,
    val onBadge: Color,
    /** A surface that stays dark in both modes (the reader's top and bottom bars), its raised pill, and the text on it. */
    val chrome: Color,
    val chromeRaised: Color,
    val onChrome: Color,
    /** Letter colour on a pale [IconTile] (the theme's own light-mode ink, whatever the mode). */
    val onTile: Color,
    /** Soft Bloom's diffuse glow under cards and bars (a shadow does not show on a dark page). */
    val glow: Color,
) {
    fun tileFor(name: String): Color = tiles[(name.hashCode() and 0x7fffffff) % tiles.size]
}

/** Default theme — warm off-white, yellow pill, ink text. */
val DefaultColors = PanelglassColors(
    bg = Color(0xFFF7F5EF),
    card = Color(0xFFFFFFFF),
    border = Color(0xFFEAE6DA),
    ink = Color(0xFF0A1019),
    inkRaised = Color(0xFF161E2B),
    inkSoft = Color(0xFF5B6472),
    inkFaint = Color(0xFF9AA2AD),
    yellow = Color(0xFFFCC336),
    yellowDeep = Color(0xFFE8A91E),
    yellowTint = Color(0xFFFFF8E8),
    orange = Color(0xFFEE6F11),
    sky = Color(0xFFA2D4E6),
    skyDeep = Color(0xFF5BA9C7),
    error = Color(0xFFE5484D),
    tiles = listOf(
        Color(0xFFFFE9B8), Color(0xFFD5EEF7), Color(0xFFFFD9C2), Color(0xFFDDF3E1),
        Color(0xFFECE3FA), Color(0xFFFCE1EA), Color(0xFFE2ECFA), Color(0xFFEFF0C9),
    ),
    dark = false,
    onYellow = Color(0xFF0A1019),
    outline = Color(0xFF0A1019),
    badge = Color(0xFF0A1019),
    onBadge = Color(0xFFFCC336),
    chrome = Color(0xFF0A1019),
    chromeRaised = Color(0xFF161E2B),
    onChrome = Color(0xFFF7F5EF),
    onTile = Color(0xFF0A1019),
    glow = Color(0x30B7A8F0),
)

/** Default, dark — near-black warm grey, raised cards, the same yellow. */
val DefaultDarkColors = PanelglassColors(
    bg = Color(0xFF141416),
    card = Color(0xFF1E1F23),
    border = Color(0xFF2E3036),
    ink = Color(0xFFF2EEE6),
    inkRaised = Color(0xFF2A2C33),
    inkSoft = Color(0xFFA3A9B4),
    inkFaint = Color(0xFF80878F),
    yellow = Color(0xFFFCC336),
    yellowDeep = Color(0xFFF0B63A),
    yellowTint = Color(0xFF3A3220),
    orange = Color(0xFFF08A3E),
    sky = Color(0xFF7FBBD3),
    skyDeep = Color(0xFF7CC4DE),
    error = Color(0xFFFF6B6F),
    tiles = listOf(
        Color(0xFF4A3E1E), Color(0xFF1F4452), Color(0xFF53321F), Color(0xFF24432B),
        Color(0xFF3C3157), Color(0xFF54283A), Color(0xFF25395A), Color(0xFF45471F),
    ),
    dark = true,
    onYellow = Color(0xFF0A1019),
    outline = Color(0xFF3A3D45),
    badge = Color(0xFFF2EEE6),
    onBadge = Color(0xFF0A1019),
    chrome = Color(0xFF0B0C0F),
    chromeRaised = Color(0xFF24262C),
    onChrome = Color(0xFFF2EEE6),
    onTile = Color(0xFF0A1019),
    glow = Color(0x30B7A8F0),
)

/** Panel Pop — neo-brutalist comic: warm cream, white cards, near-black outlines, rotating red/blue/yellow. */
val PanelPopColors = PanelglassColors(
    bg = Color(0xFFFFF6E9),
    card = Color(0xFFFFFFFF),
    border = Color(0xFF111318),
    ink = Color(0xFF111318),
    inkRaised = Color(0xFF1D212A),
    inkSoft = Color(0xFF4A4E58),
    inkFaint = Color(0xFF7A7E88),
    yellow = Color(0xFFFFD23F), // Comic yellow
    yellowDeep = Color(0xFFE5B800),
    yellowTint = Color(0xFFFFF6D6),
    orange = Color(0xFFFF3B30), // Comic red
    sky = Color(0xFFFFD23F),
    skyDeep = Color(0xFF2F6FED), // Comic blue
    error = Color(0xFFFF3B30),
    tiles = listOf(
        Color(0xFFFF3B30), // Red
        Color(0xFF2F6FED), // Blue
        Color(0xFFFFD23F), // Yellow
    ),
    dark = false,
    onYellow = Color(0xFF111318),
    outline = Color(0xFF111318),
    badge = Color(0xFF111318),
    onBadge = Color(0xFFFFD23F),
    chrome = Color(0xFF111318),
    chromeRaised = Color(0xFF1D212A),
    onChrome = Color(0xFFFFF6E9),
    onTile = Color(0xFF111318),
    glow = Color(0x30B7A8F0),
)

/** Panel Pop, dark — charcoal ink-blue page, bold light outlines, the comic accents as saturated as ever. */
val PanelPopDarkColors = PanelglassColors(
    bg = Color(0xFF15171E),
    card = Color(0xFF20232D),
    border = Color(0xFFF2EDE4),
    ink = Color(0xFFF2EDE4),
    inkRaised = Color(0xFF2B2F3B),
    inkSoft = Color(0xFFB7BAC4),
    inkFaint = Color(0xFF8B8F9B),
    yellow = Color(0xFFFFD23F),
    yellowDeep = Color(0xFFE5B800),
    yellowTint = Color(0xFF3A3414),
    orange = Color(0xFFFF5A4F),
    sky = Color(0xFFFFD23F),
    skyDeep = Color(0xFF5B8CFF),
    error = Color(0xFFFF5A4F),
    tiles = listOf(
        Color(0xFFFF3B30), // Red
        Color(0xFF2F6FED), // Blue
        Color(0xFFFFD23F), // Yellow
    ),
    dark = true,
    onYellow = Color(0xFF111318),
    outline = Color(0xFFF2EDE4),
    badge = Color(0xFFF2EDE4),
    onBadge = Color(0xFF111318),
    chrome = Color(0xFF0B0C10),
    chromeRaised = Color(0xFF232733),
    onChrome = Color(0xFFF2EDE4),
    onTile = Color(0xFF111318),
    glow = Color(0x30B7A8F0),
)

/** Soft Bloom — pastel, rounded: lavender-white, pale lilac border, deep plum text, lavender primary, mint & peach tiles. */
val SoftBloomColors = PanelglassColors(
    bg = Color(0xFFFBF6FF),
    card = Color(0xFFFFFFFF),
    border = Color(0xFFEFE7FB),
    ink = Color(0xFF2E2140),
    inkRaised = Color(0xFF3B2D52),
    inkSoft = Color(0xFF7B6E93),
    inkFaint = Color(0xFFA59AB8),
    yellow = Color(0xFFB7A8F0), // Lavender
    yellowDeep = Color(0xFF9C87E8), // Deep lavender
    yellowTint = Color(0xFFF3EEFF),
    orange = Color(0xFF9C87E8),
    sky = Color(0xFFEDE7FA),
    skyDeep = Color(0xFF9C87E8),
    error = Color(0xFFE5484D),
    tiles = listOf(
        Color(0xFFA6E3C4), // Mint
        Color(0xFFFFC9B3), // Peach
        Color(0xFFB7A8F0), // Lavender
    ),
    dark = false,
    onYellow = Color(0xFF2E2140),
    outline = Color(0xFF2E2140),
    badge = Color(0xFF2E2140),
    onBadge = Color(0xFFFFFFFF),
    chrome = Color(0xFF2E2140),
    chromeRaised = Color(0xFF3B2D52),
    onChrome = Color(0xFFFBF6FF),
    onTile = Color(0xFF2E2140),
    glow = Color(0x30B7A8F0),
)

/** Soft Bloom, dark — deep aubergine night, lavender accent, glows instead of shadows. */
val SoftBloomDarkColors = PanelglassColors(
    bg = Color(0xFF1A1724),
    card = Color(0xFF252133),
    border = Color(0xFF342E48),
    ink = Color(0xFFF1EBFA),
    inkRaised = Color(0xFF322C45),
    inkSoft = Color(0xFFB5ABC9),
    inkFaint = Color(0xFF8D82A6),
    yellow = Color(0xFFB7A8F0),
    yellowDeep = Color(0xFFA592EC),
    yellowTint = Color(0xFF2D2745),
    orange = Color(0xFFB7A8F0),
    sky = Color(0xFF3A3254),
    skyDeep = Color(0xFFB7A8F0),
    error = Color(0xFFFF7A80),
    tiles = listOf(
        Color(0xFF2E5444), // Mint
        Color(0xFF5C3E34), // Peach
        Color(0xFF4B4180), // Lavender
    ),
    dark = true,
    onYellow = Color(0xFF1A1724),
    outline = Color(0xFF342E48),
    badge = Color(0xFFF1EBFA),
    onBadge = Color(0xFF1A1724),
    chrome = Color(0xFF110F19),
    chromeRaised = Color(0xFF2A2540),
    onChrome = Color(0xFFF1EBFA),
    onTile = Color(0xFF2E2140),
    glow = Color(0x40B7A8F0),
)

/** Paper & Ink — minimal, editorial: warm paper, near-black ink, hairline pale tan dividers, muted indigo accent. */
val PaperInkColors = PanelglassColors(
    bg = Color(0xFFF7F5F0),
    card = Color(0xFFF7F5F0), // Flat paper surface, no raised cards
    border = Color(0xFFE4DFD3),
    ink = Color(0xFF211E1A),
    inkRaised = Color(0xFF332F2A),
    inkSoft = Color(0xFF6B6459),
    inkFaint = Color(0xFFA39C8E),
    yellow = Color(0xFF3A4562), // Muted indigo
    yellowDeep = Color(0xFF252D40),
    yellowTint = Color(0xFFEAE6DF),
    orange = Color(0xFF3A4562),
    sky = Color(0xFFEAE6DF),
    skyDeep = Color(0xFF3A4562),
    error = Color(0xFFB33A3A),
    tiles = listOf(
        Color(0xFFEAE6DF), Color(0xFFE2DDD5), Color(0xFFD9D4CB),
    ),
    dark = false,
    onYellow = Color(0xFFF7F5F0),
    outline = Color(0xFF211E1A),
    badge = Color(0xFF211E1A),
    onBadge = Color(0xFFF7F5F0),
    chrome = Color(0xFF211E1A),
    chromeRaised = Color(0xFF332F2A),
    onChrome = Color(0xFFF7F5F0),
    onTile = Color(0xFF211E1A),
    glow = Color(0x30B7A8F0),
)

/** Paper & Ink, dark — "ink paper": warm dark, off-white serif text, an indigo lightened to read on it. */
val PaperInkDarkColors = PanelglassColors(
    bg = Color(0xFF1C1A17),
    card = Color(0xFF1C1A17), // Flat paper surface, no raised cards
    border = Color(0xFF3A362F),
    ink = Color(0xFFECE6DA),
    inkRaised = Color(0xFF2B2823),
    inkSoft = Color(0xFFB3AB9C),
    inkFaint = Color(0xFF8A8376),
    yellow = Color(0xFF9AA8D8), // Indigo, lightened
    yellowDeep = Color(0xFF8795CC),
    yellowTint = Color(0xFF2A2D3D),
    orange = Color(0xFF9AA8D8),
    sky = Color(0xFF2A2D3D),
    skyDeep = Color(0xFF9AA8D8),
    error = Color(0xFFE57373),
    tiles = listOf(
        Color(0xFF2B2823), Color(0xFF332F29), Color(0xFF3B362F),
    ),
    dark = true,
    onYellow = Color(0xFF14161F),
    outline = Color(0xFFECE6DA),
    badge = Color(0xFFECE6DA),
    onBadge = Color(0xFF1C1A17),
    chrome = Color(0xFF110F0D),
    chromeRaised = Color(0xFF2B2823),
    onChrome = Color(0xFFECE6DA),
    onTile = Color(0xFF211E1A),
    glow = Color(0x30B7A8F0),
)

/** The palette of [theme] in the light (default) or the [dark] version. */
fun colorsFor(theme: AppTheme, dark: Boolean = false): PanelglassColors = when (theme) {
    AppTheme.DEFAULT -> if (dark) DefaultDarkColors else DefaultColors
    AppTheme.PANEL_POP -> if (dark) PanelPopDarkColors else PanelPopColors
    AppTheme.SOFT_BLOOM -> if (dark) SoftBloomDarkColors else SoftBloomColors
    AppTheme.PAPER_INK -> if (dark) PaperInkDarkColors else PaperInkColors
}

/** Whether the dark palette is in force: the chosen [mode], with [ThemeMode.SYSTEM] reading the phone's own setting. */
@Composable
fun isDarkFor(mode: ThemeMode): Boolean = mode.isDark(isSystemInDarkTheme())

val LocalPanelglassColors = staticCompositionLocalOf { DefaultColors }
val LocalAppTheme = compositionLocalOf { AppTheme.DEFAULT }

/** Whether the dark palette is in force (the effective mode, "follow the phone" already resolved). */
val LocalDarkTheme = compositionLocalOf { false }

/** Design tokens dynamically bound to the active [LocalPanelglassColors]. */
object Tokens {
    val Yellow: Color @Composable get() = LocalPanelglassColors.current.yellow
    val YellowDeep: Color @Composable get() = LocalPanelglassColors.current.yellowDeep
    val YellowTint: Color @Composable get() = LocalPanelglassColors.current.yellowTint
    val Orange: Color @Composable get() = LocalPanelglassColors.current.orange
    val Sky: Color @Composable get() = LocalPanelglassColors.current.sky
    val SkyDeep: Color @Composable get() = LocalPanelglassColors.current.skyDeep
    val Ink: Color @Composable get() = LocalPanelglassColors.current.ink
    val InkRaised: Color @Composable get() = LocalPanelglassColors.current.inkRaised
    val InkSoft: Color @Composable get() = LocalPanelglassColors.current.inkSoft
    val InkFaint: Color @Composable get() = LocalPanelglassColors.current.inkFaint
    val Bg: Color @Composable get() = LocalPanelglassColors.current.bg
    val Card: Color @Composable get() = LocalPanelglassColors.current.card
    val Border: Color @Composable get() = LocalPanelglassColors.current.border
    val Error: Color @Composable get() = LocalPanelglassColors.current.error
    val OnYellow: Color @Composable get() = LocalPanelglassColors.current.onYellow
    val Outline: Color @Composable get() = LocalPanelglassColors.current.outline
    val Badge: Color @Composable get() = LocalPanelglassColors.current.badge
    val OnBadge: Color @Composable get() = LocalPanelglassColors.current.onBadge
    val Chrome: Color @Composable get() = LocalPanelglassColors.current.chrome
    val ChromeRaised: Color @Composable get() = LocalPanelglassColors.current.chromeRaised
    val OnChrome: Color @Composable get() = LocalPanelglassColors.current.onChrome
    val OnTile: Color @Composable get() = LocalPanelglassColors.current.onTile
    val Glow: Color @Composable get() = LocalPanelglassColors.current.glow
    val Tiles: List<Color> @Composable get() = LocalPanelglassColors.current.tiles

    @Composable
    fun tileFor(name: String): Color = LocalPanelglassColors.current.tileFor(name)
}
