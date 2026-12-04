package com.smnexstudio.panelglass.core.model

/**
 * The LiteRT-LM backend for Qwen. The GPU is ~3× faster but locks ~2.8 GB; on the CPU the weights stay a
 * memory-mapped file the system can reclaim (~0.6 GB pinned). AUTO takes the CPU on phones under 6 GB of RAM
 * (docs/MEMORY_USAGE.md). A GPU the runtime cannot use falls back to the CPU whatever the choice.
 */
enum class QwenBackend { AUTO, GPU, CPU }

data class Settings(
    val defaultSourceLang: Lang = Lang.JA,
    val defaultTargetLang: Lang = Lang.EN,
    /**
     * Explicit provider choice; Google Translate (ML Kit, on-device, no key, no large download) unless the user picks
     * something else.
     */
    val engineId: EngineId = EngineId.GOOGLE,
    /** User-chosen model ids per provider (e.g. `claude-sonnet-4-5`, `openai/gpt-4o-mini`). Not secrets. */
    val models: Map<EngineId, String> = emptyMap(),
    /** BATCHED (default) sends one call per image; SEQUENTIAL does strict 2-back per region. */
    val contextMode: ContextMode = ContextMode.BATCHED,
    val adBlockDefault: Boolean = true,
    /**
     * The reader's lettering font, a Studio font id (`cat:…` bundled, `user:…` the user's own, `sys:…` the phone's);
     * null is Auto, the comic font for the target language (`StudioFonts.defaultFor`).
     */
    val readerFontId: String? = null,
    val sfxMode: SfxMode = SfxMode.REPLACE,
    val freeTextMode: FreeTextMode = FreeTextMode.ERASE,
    val patchQuality: Int = 100,
    val translateOnOpen: Boolean = false,
    val blockListUpdatedAt: Long = 0L,
    val appTheme: AppTheme = AppTheme.DEFAULT,
    /** Light, dark or follow the phone (the default); applies to every [appTheme]. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Where Qwen runs; [QwenBackend.AUTO] decides by the phone's RAM. */
    val qwenBackend: QwenBackend = QwenBackend.AUTO,
    /** Notes for the AI engines on every series (tone, honorifics); a series adds its own in the reader. */
    val translationNotes: String = TranslationNotes.DEFAULT,
    /** Ask GitHub for a newer release once a day at start (Settings › About); the manual check works either way. */
    val autoUpdateCheck: Boolean = true,
    /** A Studio run on an on-device model waits for the charger (Settings › Models); the reader is not affected. */
    val studioOnlyWhileCharging: Boolean = false,
    /**
     * Where a Studio manga with no folder of its own is exported (Settings › Studio): a persisted SAF tree URI, or
     * null for `Download/Panelglass`.
     */
    val studioExportFolder: String? = null,
    /** Models and language packs download over Wi-Fi only (Settings › Models & downloads); off allows mobile data too. */
    val downloadWifiOnly: Boolean = true,
    /** Server address for Custom AI; not a secret. */
    val customBaseUrl: String = "",
) {
    /**
     * The model to call for [id]: the user's choice, else the provider's default; blank when neither exists. A
     * stored id the provider has since retired (an old default a user saved as-is) resolves to the current default
     * rather than to a 404.
     */
    fun modelFor(id: EngineId): String {
        val stored = models[id]?.trim()?.takeIf { it.isNotEmpty() }
        return if (stored == null || stored in RETIRED_MODELS) id.defaultModel.orEmpty() else stored
    }

    companion object {
        /** Former defaults the providers now refuse ("no longer available to new users"). */
        val RETIRED_MODELS = setOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.0-flash-lite")
    }

    /** The model for [id]: [siteModel] when usable (not blank, not retired), else [modelFor]; null without a model. */
    internal fun resolveModel(id: EngineId, siteModel: String?): String? =
        if (id.hasModel) siteModel?.trim()?.takeIf { it.isNotEmpty() && it !in RETIRED_MODELS } ?: modelFor(id) else null

    /**
     * What to store on a site for a pick of [pickedEngine] (null: follow the default) and [pickedModel]: a model equal
     * to the engine's global one, or an engine equal to the global one without a model of its own, is "no override"
     * (null), so the site keeps following later Settings changes. A model of its own binds its engine.
     */
    fun siteChoice(pickedEngine: EngineId?, pickedModel: String?): Pair<EngineId?, String?> {
        val eff = pickedEngine ?: engineId
        var m = pickedModel?.trim()?.takeIf { it.isNotEmpty() }
        if (!eff.hasModel || m == modelFor(eff)) m = null
        val e = if (m == null && eff == engineId) null else eff.takeIf { pickedEngine != null || m != null }
        return e to m
    }

    /** Resolves per-site overrides onto the global defaults. A site's model only counts together with its engine. */
    fun resolve(site: Site?): TranslateConfig = TranslateConfig(
        src = site?.sourceLang ?: defaultSourceLang,
        tgt = site?.targetLang ?: defaultTargetLang,
        engineId = site?.engineId ?: engineId,
        model = resolveModel(site?.engineId ?: engineId, site?.model?.takeIf { site.engineId != null }),
        sfxMode = sfxMode,
        freeTextMode = freeTextMode,
        fontId = readerFontId,
        patchQuality = patchQuality,
        contextMode = contextMode,
        notes = translationNotes,
    )
}
