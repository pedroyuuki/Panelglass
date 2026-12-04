package com.smnexstudio.panelglass.core.data.repo

import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import com.smnexstudio.panelglass.core.data.db.byName
import androidx.room.withTransaction
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.model.GlossaryEntry
import com.smnexstudio.panelglass.core.model.LibraryItemKey
import com.smnexstudio.panelglass.core.model.ReadingSpot
import com.smnexstudio.panelglass.core.model.HistoryEntry
import com.smnexstudio.panelglass.core.model.SeriesNotes
import com.smnexstudio.panelglass.core.model.SfxCacheEntry
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.TranslationMemoEntry
import com.smnexstudio.panelglass.core.model.TranslationNotes
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SiteRepository @Inject constructor(private val db: PanelglassDb) {
    val sites: Flow<List<Site>> = db.sites().observeAll()

    /** The favorites, the one read most recently first; those never read follow, by name. */
    val favorites: Flow<List<Site>> = db.sites().observeFavorites()

    suspend fun byId(id: Long): Site? = db.sites().byId(id)

    /** The site that owns [url] ([Site.bestMatch]: host, then the longest saved path), so per-site settings apply while browsing. */
    suspend fun forUrl(url: String): Site? = Site.bestMatch(db.sites().all(), url)

    suspend fun add(site: Site): Long {
        return db.withTransaction { db.sites().upsert(site.copy(sortOrder = db.sites().nextRootOrder())) }
    }

    suspend fun update(site: Site) = db.sites().update(site)
    /** Writes only what the library's settings sheet edits; reading progress and folder are left as they are. */
    suspend fun updateSettings(site: Site) = db.sites().updateSettings(
        site.id, site.name, site.url, site.sourceLang, site.targetLang, site.engineId, site.model, site.adBlockEnabled, site.favorite,
    )
    suspend fun delete(site: Site) = db.sites().delete(site)
    suspend fun setFavorite(site: Site, favorite: Boolean) = db.sites().setFavorite(site.id, favorite)

    /** The site goes to the end of [folderId], or of the root list when null. */
    suspend fun moveToFolder(siteId: Long, folderId: Long?) = db.withTransaction {
        val order = if (folderId == null) db.sites().nextRootOrder() else db.sites().nextOrderInFolder(folderId)
        db.sites().setFolder(siteId, folderId, order)
    }

    /**
     * Saves the order of the visible list: every item's `sortOrder` becomes its index in [keys], in one transaction,
     * with partial updates only (never a full row from a stale copy). The root list passes folders and sites mixed;
     * an open folder passes only its sites.
     */
    suspend fun reorder(keys: List<LibraryItemKey>) = db.withTransaction {
        keys.forEachIndexed { index, key ->
            when (key) {
                is LibraryItemKey.OfSite -> db.sites().setSortOrder(key.id, index)
                is LibraryItemKey.OfFolder -> db.folders().setSortOrder(key.id, index)
            }
        }
    }
    suspend fun saveProgress(siteId: Long, spot: ReadingSpot) = db.sites().saveProgress(
        siteId, spot.url, spot.title, spot.readAt, spot.anchorKey, spot.anchorOffset, spot.scrollFraction,
    )
    suspend fun clearProgress(siteId: Long) = db.sites().clearProgress(siteId)
    suspend fun setEngine(siteId: Long, engineId: EngineId?, model: String?) = db.sites().setEngine(siteId, engineId, model)
    suspend fun setAdBlock(siteId: Long, enabled: Boolean) = db.sites().setAdBlock(siteId, enabled)
}

enum class FolderNameProblem { BLANK, TAKEN }

class FolderNameException(val reason: FolderNameProblem) : Exception(reason.name)

@Singleton
class FolderRepository @Inject constructor(private val db: PanelglassDb) {
    val folders: Flow<List<Folder>> = db.folders().observeAll()

    /** The trimmed [name], or why it cannot be used: blank, or another folder (not [selfId]) has it, ignoring case. */
    private suspend fun check(name: String, selfId: Long?): Result<String> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(FolderNameException(FolderNameProblem.BLANK))
        val other = db.folders().byName(clean)
        if (other != null && other.id != selfId) return Result.failure(FolderNameException(FolderNameProblem.TAKEN))
        return Result.success(clean)
    }

    suspend fun create(name: String): Result<Long> = check(name, null).map { clean ->
        db.folders().insert(Folder(name = clean, sortOrder = db.sites().nextRootOrder(), createdAt = System.currentTimeMillis()))
    }

    suspend fun rename(id: Long, name: String): Result<Unit> = check(name, id).map { clean -> db.folders().rename(id, clean) }

    /** Its sites go back to the library root. */
    suspend fun delete(id: Long) = db.withTransaction {
        // They join the end of the root list, in the order the folder showed them.
        db.sites().idsInFolder(id).forEach { db.sites().setSortOrder(it, db.sites().nextRootOrder()) }
        db.sites().clearFolder(id)
        db.folders().delete(id)
    }
}

@Singleton
class SfxCacheRepository @Inject constructor(private val db: PanelglassDb) {
    suspend fun lookup(keys: Collection<String>): Map<String, String> =
        if (keys.isEmpty()) emptyMap() else db.sfxCache().getAll(keys.toList()).associate { it.key to it.translated }

    suspend fun store(entries: Map<String, String>) {
        if (entries.isNotEmpty()) db.sfxCache().putAll(entries.map { SfxCacheEntry(it.key, it.value) })
    }

    suspend fun clear() = db.sfxCache().clear()
}

/**
 * Source text → translation, so a bubble already translated is never sent to the engine again (the patch cache is
 * keyed by a viewport's pixels and practically never hits while scrolling). Keys are built by the caller. At most
 * [MAX_ROWS] rows: past that the least recently used go, [EVICT_BATCH] at a time. A cache: cleared with the page
 * cache in Settings, not part of the backup.
 */
@Singleton
class TranslationMemoRepository @Inject constructor(private val db: PanelglassDb) {
    /** The entries found for [keys]; their use time is not updated here ([touch]). */
    suspend fun lookup(keys: Collection<String>): Map<String, String> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        // SQLite caps a statement's parameters (999 on older versions).
        for (chunk in keys.distinct().chunked(CHUNK)) db.translationMemo().getAll(chunk).forEach { out[it.key] = it.translated }
        return out
    }

    /** Marks [keys] as just used, so eviction keeps them. */
    suspend fun touch(keys: Collection<String>, now: Long = System.currentTimeMillis()) {
        for (chunk in keys.distinct().chunked(CHUNK)) db.translationMemo().touch(chunk, now)
    }

    /** Stores (or replaces) [entries], then trims the table back under [MAX_ROWS] if it went over. */
    suspend fun store(entries: Map<String, String>, now: Long = System.currentTimeMillis()) {
        if (entries.isEmpty()) return
        db.withTransaction {
            db.translationMemo().putAll(entries.map { TranslationMemoEntry(it.key, it.value, now) })
            val over = db.translationMemo().count() - MAX_ROWS
            if (over > 0) db.translationMemo().evictOldest(over + EVICT_BATCH)
        }
    }

    suspend fun count(): Int = db.translationMemo().count()
    suspend fun sizeBytes(): Long = db.translationMemo().bytes()
    suspend fun clear() = db.translationMemo().clear()

    companion object {
        const val MAX_ROWS = 20_000
        /** How many more than the overflow go at once, so not every store past the cap deletes again. */
        const val EVICT_BATCH = 1_000
        private const val CHUNK = 500
    }
}

/** A series' names and terms (each maybe with a character's pronoun) and the user's notes for it. */
@Singleton
class GlossaryRepository @Inject constructor(private val db: PanelglassDb) {
    fun observe(seriesKey: String): Flow<List<GlossaryEntry>> = db.glossary().observe(seriesKey)
    /** Every series' glossary counted together, as it changes. */
    fun observeSummary(): Flow<com.smnexstudio.panelglass.core.data.db.GlossarySummary> = db.glossary().observeSummary()
    // Read capped too: a term saved before GlossaryEntry.MAX_CHARS existed reaches the engines no longer than that.
    suspend fun forSeries(seriesKey: String): Map<String, String> =
        entries(seriesKey).associate { it.source to it.target }
    suspend fun entries(seriesKey: String): List<GlossaryEntry> = db.glossary().forSeries(seriesKey).map { it.capped() }
    suspend fun upsert(entry: GlossaryEntry) = db.glossary().upsert(entry.capped())
    suspend fun delete(entry: GlossaryEntry) = db.glossary().delete(entry)

    fun observeNotes(seriesKey: String): Flow<String?> = db.seriesNotes().observe(seriesKey)
    suspend fun notes(seriesKey: String): String = db.seriesNotes().get(seriesKey).orEmpty()
    /** Blank notes remove the row. */
    suspend fun setNotes(seriesKey: String, notes: String) {
        val text = notes.trim().take(TranslationNotes.MAX_CHARS)
        if (text.isEmpty()) db.seriesNotes().delete(seriesKey) else db.seriesNotes().put(SeriesNotes(seriesKey, text))
    }
}

@Singleton
class HistoryRepository @Inject constructor(private val db: PanelglassDb) {
    val recent: Flow<List<HistoryEntry>> = db.history().observeRecent()
    suspend fun record(url: String, title: String) {
        if (!url.startsWith("http")) return
        db.history().put(HistoryEntry(url, title.ifBlank { Site.hostOf(url) }, Site.hostOf(url), System.currentTimeMillis()))
    }
    suspend fun delete(entry: HistoryEntry) = db.history().delete(entry)
    suspend fun clear() = db.history().clear()
}
