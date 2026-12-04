package com.smnexstudio.panelglass.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.repo.FolderNameException
import com.smnexstudio.panelglass.core.data.repo.FolderNameProblem
import com.smnexstudio.panelglass.core.data.repo.FolderRepository
import com.smnexstudio.panelglass.core.data.repo.HistoryRepository
import com.smnexstudio.panelglass.core.data.repo.SiteRepository
import com.smnexstudio.panelglass.core.data.secure.SecureKeyStore
import com.smnexstudio.panelglass.core.engine.llm.GeminiEngine
import com.smnexstudio.panelglass.core.model.CustomProvider
import com.smnexstudio.panelglass.core.model.EngineException
import com.smnexstudio.panelglass.core.model.EngineFailure
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.model.HistoryEntry
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.LibraryItemKey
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

/** The models offered for a non-Gemini [engine] before any typed one: its Settings model, then the Custom provider's example. */
internal fun modelSuggestions(settings: Settings, engine: EngineId): List<String> {
    if (!engine.hasModel) return emptyList()
    val hint = if (engine == EngineId.CUSTOM) CustomProvider.of(settings.customBaseUrl).takeIf { it.isPreset }?.modelHint else null
    return listOfNotNull(settings.modelFor(engine).takeIf { it.isNotBlank() }, hint).distinct()
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val sites: SiteRepository,
    settingsRepo: SettingsRepository,
    private val history: HistoryRepository,
    private val gemini: GeminiEngine,
    secureKeys: SecureKeyStore,
    private val folderRepo: FolderRepository,
) : ViewModel() {
    val siteList: StateFlow<List<Site>> = sites.sites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Null until the first read of the database: the screen shows nothing, not "no favorites", meanwhile. */
    val favorites: StateFlow<List<Site>?> = sites.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settings: StateFlow<Settings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val recent: StateFlow<List<HistoryEntry>> = history.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<Folder>> = folderRepo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _openFolderId = MutableStateFlow<Long?>(null)
    /** The folder whose sites the list shows; null is the library root. */
    val openFolderId: StateFlow<Long?> = _openFolderId

    fun openFolder(id: Long?) { _openFolderId.value = id }

    /** Null when the folder was created; otherwise why the name cannot be used (never swallowed, never created). */
    suspend fun createFolder(name: String): FolderNameProblem? = folderRepo.create(name).exceptionOrNull()?.let(::nameProblem)

    suspend fun renameFolder(id: Long, name: String): FolderNameProblem? = folderRepo.rename(id, name).exceptionOrNull()?.let(::nameProblem)

    /** Its sites go back to the root; if it was the open folder, the list returns to the root too. */
    fun deleteFolder(id: Long) = viewModelScope.launch {
        folderRepo.delete(id)
        if (_openFolderId.value == id) _openFolderId.value = null
    }

    /** Saves the order the list was left in (the visible root list, or the open folder's sites). */
    fun reorder(keys: List<LibraryItemKey>) = viewModelScope.launch { sites.reorder(keys) }

    fun moveToFolder(siteId: Long, folderId: Long?) = viewModelScope.launch { sites.moveToFolder(siteId, folderId) }

    private fun nameProblem(e: Throwable): FolderNameProblem = (e as? FolderNameException)?.reason ?: throw e

    /** Engines with a saved key, to warn when a site's engine has none. */
    val keys: StateFlow<Set<EngineId>> = secureKeys.observeKeyPresence().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val _modelChoices = MutableStateFlow(ModelChoices())
    val modelChoices: StateFlow<ModelChoices> = _modelChoices
    private var modelsJob: Job? = null

    /**
     * Fills [modelChoices] for [engine]: Gemini lists the models its saved key can call (a failure is kept in
     * [ModelChoices.error], never turned into an empty list); every other engine offers its Settings model (and, for
     * Custom on a known provider, that provider's suggestion). The sheet also takes a model typed by hand.
     */
    fun loadModels(engine: EngineId) {
        modelsJob?.cancel()
        if (engine != EngineId.GEMINI) {
            _modelChoices.value = ModelChoices(models = modelSuggestions(settings.value, engine))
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
        engineId: EngineId? = null, model: String? = null, folderId: Long? = null,
    ) = viewModelScope.launch {
        // https only: an http address is saved as its https upgrade.
        val normalised = WebUrl.https(url) ?: return@launch
        val display = name.trim().ifEmpty { Site.hostOf(normalised).substringBefore('.').replaceFirstChar { it.uppercase() } }
        val site = Site(name = display, url = normalised, sourceLang = sourceLang, targetLang = targetLang, adBlockEnabled = settings.value.adBlockDefault, folderId = folderId)
        sites.add(withEngine(site, engineId, model))
    }

    /**
     * Saves what the settings sheet edits (name, address, pair, engine, model, ad-block, favorite) and nothing else:
     * the reading progress and folder the reader or another control wrote meanwhile are kept (progress is cleared
     * only when the address moved to another host).
     */
    fun saveFromSheet(site: Site) = viewModelScope.launch {
        val old = sites.byId(site.id)
        sites.updateSettings(withEngine(site, site.engineId, site.model))
        // Another host is another site: the saved spot of the old one no longer applies.
        if (old != null && Site.hostOf(site.url) != old.host) sites.clearProgress(site.id)
    }

    /**
     * [site] with [engineId] and [model] stored the way the reader resolves them: a model equal to the engine's
     * Settings model, or an engine equal to Settings' without a model of its own, is "no override" (null), so the site
     * keeps following later Settings changes. A model of its own binds the engine, even the one Settings has.
     */
    private fun withEngine(site: Site, engineId: EngineId?, model: String?): Site {
        val (e, m) = settings.value.siteChoice(engineId, model)
        return site.copy(engineId = e, model = m)
    }

    fun restartReading(site: Site) = viewModelScope.launch { sites.clearProgress(site.id) }
    fun toggleFavorite(site: Site) = viewModelScope.launch { sites.setFavorite(site, !site.favorite) }
    fun delete(site: Site) = viewModelScope.launch { sites.delete(site) }
    fun deleteHistory(entry: HistoryEntry) = viewModelScope.launch { history.delete(entry) }
    fun clearHistory() = viewModelScope.launch { history.clear() }
}
