package com.smnexstudio.panelglass.core.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.model.GlossaryEntry
import com.smnexstudio.panelglass.core.model.HistoryEntry
import com.smnexstudio.panelglass.core.model.Lang
import com.smnexstudio.panelglass.core.model.SeriesNotes
import com.smnexstudio.panelglass.core.model.SfxCacheEntry
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.model.TranslationMemoEntry
import kotlinx.coroutines.flow.Flow

/** [GlossaryDao.observeSummary]'s row: series with a glossary, and their terms together. */
data class GlossarySummary(val series: Int, val terms: Int)

@Dao
interface SiteDao {
    @Query("SELECT * FROM sites ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<Site>>

    /** The favorites, the one read most recently first; those never read follow, by name. */
    @Query("SELECT * FROM sites WHERE pinned = 1 ORDER BY lastReadAt IS NULL, lastReadAt DESC, name COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<Site>>

    @Query("SELECT * FROM sites WHERE id = :id")
    suspend fun byId(id: Long): Site?

    @Query("SELECT * FROM sites")
    suspend fun all(): List<Site>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(site: Site): Long

    @Update
    suspend fun update(site: Site)

    @Delete
    suspend fun delete(site: Site)

    /** Where a new root item goes: after everything in both tables (folders and root sites share one sequence). */
    @Query(
        "SELECT MAX(COALESCE((SELECT MAX(sortOrder) FROM sites), 0), COALESCE((SELECT MAX(sortOrder) FROM folders), 0)) + 1",
    )
    suspend fun nextRootOrder(): Int

    /** Where a site goes at the end of folder [folderId] (sites of one folder are numbered on their own). */
    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM sites WHERE folderId = :folderId")
    suspend fun nextOrderInFolder(folderId: Long): Int

    /** The ids of the sites in [folderId], in the order they are shown. */
    @Query("SELECT id FROM sites WHERE folderId = :folderId ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun idsInFolder(folderId: Long): List<Long>

    @Query("UPDATE sites SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    // Partial updates: a full-row update from a stale copy would overwrite what changed meanwhile (the reader saves
    // progress while the library edits the same site).
    @Query("UPDATE sites SET pinned = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    /** The fields the library's settings sheet edits, and nothing else: progress and folder stay as the reader left them. */
    @Query(
        "UPDATE sites SET name = :name, url = :url, sourceLang = :sourceLang, targetLang = :targetLang, " +
            "engineId = :engineId, model = :model, adBlockEnabled = :adBlockEnabled, pinned = :favorite WHERE id = :id",
    )
    suspend fun updateSettings(
        id: Long, name: String, url: String, sourceLang: Lang?, targetLang: Lang?,
        engineId: EngineId?, model: String?, adBlockEnabled: Boolean, favorite: Boolean,
    )

    @Query("UPDATE sites SET folderId = :folderId, sortOrder = :sortOrder WHERE id = :id")
    suspend fun setFolder(id: Long, folderId: Long?, sortOrder: Int)

    @Query(
        "UPDATE sites SET lastUrl = :url, lastTitle = :title, lastReadAt = :readAt, lastAnchorKey = :anchorKey, " +
            "lastAnchorOffset = :anchorOffset, lastScrollFraction = :scrollFraction WHERE id = :id",
    )
    suspend fun saveProgress(
        id: Long, url: String, title: String, readAt: Long,
        anchorKey: String?, anchorOffset: Float?, scrollFraction: Float?,
    )

    @Query(
        "UPDATE sites SET lastUrl = NULL, lastTitle = NULL, lastReadAt = NULL, lastAnchorKey = NULL, " +
            "lastAnchorOffset = NULL, lastScrollFraction = NULL WHERE id = :id",
    )
    suspend fun clearProgress(id: Long)

    @Query("UPDATE sites SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolder(folderId: Long)

    @Query("UPDATE sites SET engineId = :engineId, model = :model WHERE id = :id")
    suspend fun setEngine(id: Long, engineId: EngineId?, model: String?)

    @Query("UPDATE sites SET adBlockEnabled = :enabled WHERE id = :id")
    suspend fun setAdBlock(id: Long, enabled: Boolean)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<Folder>>

    @Query("SELECT * FROM folders")
    suspend fun all(): List<Folder>

    @Insert
    suspend fun insert(folder: Folder): Long

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE folders SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)
}

/** The folder named [name], ignoring case in every script (SQLite's NOCASE folds only ASCII, so "AÇÃO" and "ação" differ there). */
suspend fun FolderDao.byName(name: String): Folder? {
    val key = name.lowercase()
    return all().firstOrNull { it.name.lowercase() == key }
}

@Dao
interface SfxCacheDao {
    @Query("SELECT translated FROM sfx_cache WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM sfx_cache WHERE `key` IN (:keys)")
    suspend fun getAll(keys: List<String>): List<SfxCacheEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(entries: List<SfxCacheEntry>)

    @Query("DELETE FROM sfx_cache")
    suspend fun clear()
}

@Dao
interface TranslationMemoDao {
    @Query("SELECT * FROM translation_memo WHERE `key` IN (:keys)")
    suspend fun getAll(keys: List<String>): List<TranslationMemoEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(entries: List<TranslationMemoEntry>)

    @Query("UPDATE translation_memo SET usedAt = :now WHERE `key` IN (:keys)")
    suspend fun touch(keys: List<String>, now: Long)

    @Query("SELECT COUNT(*) FROM translation_memo")
    suspend fun count(): Int

    /** The [n] least recently used entries go. */
    @Query("DELETE FROM translation_memo WHERE `key` IN (SELECT `key` FROM translation_memo ORDER BY usedAt ASC LIMIT :n)")
    suspend fun evictOldest(n: Int)

    /** About what the rows take: their text in UTF-8 plus the timestamp. */
    @Query("SELECT COALESCE(SUM(LENGTH(CAST(`key` AS BLOB)) + LENGTH(CAST(translated AS BLOB)) + 8), 0) FROM translation_memo")
    suspend fun bytes(): Long

    @Query("DELETE FROM translation_memo")
    suspend fun clear()
}

@Dao
interface GlossaryDao {
    @Query("SELECT * FROM glossary WHERE seriesKey = :seriesKey ORDER BY source")
    fun observe(seriesKey: String): Flow<List<GlossaryEntry>>

    @Query("SELECT * FROM glossary WHERE seriesKey = :seriesKey")
    suspend fun forSeries(seriesKey: String): List<GlossaryEntry>

    /** Every series' terms (Settings › Backup & restore). */
    @Query("SELECT * FROM glossary ORDER BY seriesKey, source")
    suspend fun all(): List<GlossaryEntry>

    /** How many series have a glossary, and how many terms they hold together (Settings › Languages). */
    @Query("SELECT COUNT(DISTINCT seriesKey) AS series, COUNT(*) AS terms FROM glossary")
    fun observeSummary(): Flow<GlossarySummary>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: GlossaryEntry)

    @Delete
    suspend fun delete(entry: GlossaryEntry)
}

@Dao
interface SeriesNotesDao {
    @Query("SELECT notes FROM series_notes WHERE seriesKey = :seriesKey")
    fun observe(seriesKey: String): Flow<String?>

    @Query("SELECT notes FROM series_notes WHERE seriesKey = :seriesKey")
    suspend fun get(seriesKey: String): String?

    /** Every series' notes (Settings › Backup & restore). */
    @Query("SELECT * FROM series_notes ORDER BY seriesKey")
    suspend fun all(): List<SeriesNotes>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(notes: SeriesNotes)

    @Query("DELETE FROM series_notes WHERE seriesKey = :seriesKey")
    suspend fun delete(seriesKey: String)
}

const val HISTORY_LIMIT = 15

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT $HISTORY_LIMIT")
    fun observeRecent(): Flow<List<HistoryEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: HistoryEntry)

    /** Drops everything but the [HISTORY_LIMIT] most recent visits. */
    @Query("DELETE FROM history WHERE url NOT IN (SELECT url FROM history ORDER BY visitedAt DESC LIMIT $HISTORY_LIMIT)")
    suspend fun trim()

    /** Only the [HISTORY_LIMIT] most recent visits are kept on disk. */
    @Transaction
    suspend fun put(entry: HistoryEntry) {
        insert(entry)
        trim()
    }

    @Delete
    suspend fun delete(entry: HistoryEntry)

    @Query("DELETE FROM history")
    suspend fun clear()
}
