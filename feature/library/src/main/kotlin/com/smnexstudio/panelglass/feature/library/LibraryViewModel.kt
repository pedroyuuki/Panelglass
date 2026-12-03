package com.smnexstudio.panelglass.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.HistoryRepository
import com.smnexstudio.panelglass.core.data.repo.SiteRepository
import com.smnexstudio.panelglass.core.data.secure.SecureKeyStore
import com.smnexstudio.panelglass.core.engine.llm.GeminiEngine
import com.smnexstudio.panelglass.core.model.EngineException
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.HistoryEntry
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.Settings
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.WebUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The model list for the engine being edited: loading, the ids, or why it could not be listed. */
data class ModelChoices(
    val loading: Boolean = false,
    val models: List<String> = emptyList(),
    val error: EngineFailure? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val sites: SiteRepository,
    settingsRepo: SettingsRepository,
    private val history: HistoryRepository,
    private val gemini: GeminiEngine,
    secureKeys: SecureKeyStore,
) : ViewModel() {
    val siteList: StateFlow<List<Site>> = sites.sites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings: StateFlow<Settings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val recent: StateFlow<List<HistoryEntry>> = history.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Engines with a saved key, to warn when a site's engine has none. */
    val keys: StateFlow<Set<EngineId>> = secureKeys.observeKeyPresence().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val _modelChoices = MutableStateFlow(ModelChoices())
    val modelChoices: StateFlow<ModelChoices> = _modelChoices
    private var modelsJob: Job? = null

    /**
     * Fills [modelChoices] for [engine]: Gemini lists the models its saved key can call (a failure is kept in
     * [ModelChoices.error], never turned into an empty list); every other engine offers only its Settings model.
     */
    fun loadModels(engine: EngineId) {
        modelsJob?.cancel()
        if (engine != EngineId.GEMINI) {
            _modelChoices.value = ModelChoices(models = listOfNotNull(settings.value.modelFor(engine).takeIf { engine.hasModel && it.isNotBlank() }))
            return
        }
        modelsJob = viewModelScope.launch {
            _modelChoices.value = ModelChoices(loading = true)
            _modelChoices.value = try {
                ModelChoices(models = gemini.listModels().map { it.id })
            } catch (e: EngineException) {
                ModelChoices(error = e.failure)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ModelChoices(error = EngineFailure.Unavailable(EngineId.GEMINI))
            }
        }
    }

    fun add(
        name: String, url: String, sourceLang: Lang? = null, targetLang: Lang? = null,
        engineId: EngineId? = null, model: String? = null,
    ) = viewModelScope.launch {
        // https only: an http address is saved as its https upgrade.
        val normalised = WebUrl.https(url) ?: return@launch
        val display = name.trim().ifEmpty { Site.hostOf(normalised).substringBefore('.').replaceFirstChar { it.uppercase() } }
        val site = Site(name = display, url = normalised, sourceLang = sourceLang, targetLang = targetLang, adBlockEnabled = settings.value.adBlockDefault)
        sites.add(withEngine(site, engineId, model))
    }

    /**
     * Saves what the settings sheet edits (name, address, pair, engine, model, ad-block, favorite) and nothing else:
     * the reading progress and folder the reader or another control wrote meanwhile are kept.
     */
    fun saveFromSheet(site: Site) = viewModelScope.launch {
        sites.updateSettings(withEngine(site, site.engineId, site.model))
    }

    /**
     * [site] with [engineId] and [model] stored the way the reader resolves them: a model equal to the engine's
     * Settings model, or an engine equal to Settings' without a model of its own, is "no override" (null), so the site
     * keeps following later Settings changes. A model of its own binds the engine, even the one Settings has.
     */
    private fun withEngine(site: Site, engineId: EngineId?, model: String?): Site {
        val s = settings.value
        val eff = engineId ?: s.engineId
        var m = model?.trim()?.takeIf { it.isNotEmpty() }
        if (!eff.hasModel || m == s.modelFor(eff)) m = null
        // A model only counts together with its engine: one picked under "Default" binds the engine too.
        val e = if (m == null && eff == s.engineId) null else eff.takeIf { engineId != null || m != null }
        return site.copy(engineId = e, model = m)
    }

    fun restartReading(site: Site) = viewModelScope.launch { sites.clearProgress(site.id) }
    fun toggleFavorite(site: Site) = viewModelScope.launch { sites.setFavorite(site, !site.favorite) }
    fun delete(site: Site) = viewModelScope.launch { sites.delete(site) }
    fun deleteHistory(entry: HistoryEntry) = viewModelScope.launch { history.delete(entry) }
    fun clearHistory() = viewModelScope.launch { history.clear() }
}
