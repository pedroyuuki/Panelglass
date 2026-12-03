package com.smnexstudio.panelglass.core.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.model.EngineId
import com.smnexstudio.panelglass.core.model.Folder
import com.smnexstudio.panelglass.core.model.Lang
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An installed version-5 database opened by the version-6 app: sites gain a folder, a model and reading progress; folders appear. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration5To6Test {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-5-6-test.db"

    @Before fun writeVersion5() {
        context.deleteDatabase(name)
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        V5_SCHEMA.forEach(db::execSQL)
        db.execSQL("INSERT INTO sites (name, url, pinned, sortOrder, sourceLang, targetLang, engineId, adBlockEnabled, autoTranslate) VALUES ('Example', 'https://example.org/', 1, 0, 'KO', 'PT', 'GEMINI', 1, 0)")
        db.version = 5
        db.close()
    }

    @After fun cleanUp() {
        context.deleteDatabase(name)
    }

    private fun open() = Room.databaseBuilder(context, PanelglassDb::class.java, name)
        .addMigrations(*PanelglassDb.MIGRATIONS)
        .allowMainThreadQueries()
        .build()

    @Test fun sitesSurviveWithFavoritesAndLanguages() = runBlocking {
        val db = open()
        try {
            val site = db.sites().all().single()
            assertTrue(site.favorite)
            assertEquals(Lang.KO, site.sourceLang)
            assertEquals(Lang.PT, site.targetLang)
            assertEquals(EngineId.GEMINI, site.engineId)
            assertNull(site.model)
            assertNull(site.folderId)
            assertNull(site.lastUrl)
        } finally {
            db.close()
        }
    }

    @Test fun foldersTableWorks() = runBlocking {
        val db = open()
        try {
            db.folders().insert(Folder(name = "Ação"))
            assertEquals("Ação", db.folders().observeAll().first().single().name)
        } finally {
            db.close()
        }
    }

    private companion object {
        val V5_SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS `sites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `iconUrl` TEXT, `pinned` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `sourceLang` TEXT, `targetLang` TEXT, `engineId` TEXT, `adBlockEnabled` INTEGER NOT NULL, `autoTranslate` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `sfx_cache` (`key` TEXT NOT NULL, `translated` TEXT NOT NULL, PRIMARY KEY(`key`))",
            "CREATE TABLE IF NOT EXISTS `glossary` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `seriesKey` TEXT NOT NULL, `source` TEXT NOT NULL, `target` TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `history` (`url` TEXT NOT NULL, `title` TEXT NOT NULL, `host` TEXT NOT NULL, `visitedAt` INTEGER NOT NULL, PRIMARY KEY(`url`))",
            "CREATE TABLE IF NOT EXISTS `studio_manga` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `altTitle` TEXT NOT NULL, `author` TEXT NOT NULL, `artist` TEXT NOT NULL, `summary` TEXT NOT NULL, `genres` TEXT NOT NULL, `status` TEXT NOT NULL, `srcLang` TEXT NOT NULL, `tgtLang` TEXT NOT NULL, `exportTreeUri` TEXT, `createdAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `studio_chapter` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `mangaId` INTEGER NOT NULL, `number` REAL, `volume` INTEGER, `title` TEXT NOT NULL, `language` TEXT, `releaseDate` TEXT NOT NULL, `notes` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`mangaId`) REFERENCES `studio_manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_studio_chapter_mangaId` ON `studio_chapter` (`mangaId`)",
            "CREATE TABLE IF NOT EXISTS `studio_page` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `chapterId` INTEGER NOT NULL, `index` INTEGER NOT NULL, `file` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `stages` TEXT NOT NULL, `failed` TEXT, FOREIGN KEY(`chapterId`) REFERENCES `studio_chapter`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_studio_page_chapterId` ON `studio_page` (`chapterId`)",
            "CREATE TABLE IF NOT EXISTS `studio_bubble` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pageId` INTEGER NOT NULL, `order` INTEGER NOT NULL, `kind` TEXT NOT NULL, `polygon` TEXT NOT NULL, `sourceText` TEXT NOT NULL, `translatedText` TEXT NOT NULL, `style` TEXT NOT NULL, `region` TEXT, `sfx` TEXT, `ignored` INTEGER NOT NULL, FOREIGN KEY(`pageId`) REFERENCES `studio_page`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_studio_bubble_pageId` ON `studio_bubble` (`pageId`)",
            "CREATE TABLE IF NOT EXISTS `user_font` (`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, `family` TEXT NOT NULL, `files` TEXT NOT NULL, `scripts` TEXT NOT NULL, `role` TEXT NOT NULL, `tags` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        ) + listOf(
            "ALTER TABLE glossary ADD COLUMN pronoun TEXT",
            "CREATE TABLE IF NOT EXISTS `series_notes` (`seriesKey` TEXT NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`seriesKey`))",
        )
    }
}
