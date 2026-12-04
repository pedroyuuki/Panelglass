package com.smnexstudio.panelglass.core.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.smnexstudio.panelglass.core.data.db.PanelglassDb
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The translation memo: lookups, replacing, least-recently-used eviction in batches past the cap, clearing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationMemoRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, PanelglassDb::class.java).allowMainThreadQueries().build()
    private val memo = TranslationMemoRepository(db)

    @After fun close() = db.close()

    @Test fun storedEntriesAreFoundAndMissesAreAbsent() = runBlocking {
        memo.store(mapOf("a" to "Hello.", "b" to "Where?"))
        assertEquals(mapOf("a" to "Hello.", "b" to "Where?"), memo.lookup(listOf("a", "b", "c")))
        assertEquals(emptyMap<String, String>(), memo.lookup(emptyList()))
    }

    @Test fun storingAgainReplaces() = runBlocking {
        memo.store(mapOf("a" to "Hello."))
        memo.store(mapOf("a" to "Hi."))
        assertEquals("Hi.", memo.lookup(listOf("a"))["a"])
        assertEquals(1, memo.count())
    }

    @Test fun lookupsBeyondOneStatementsParametersWork() = runBlocking {
        memo.store((0 until 1_200).associate { "k$it" to "t$it" })
        assertEquals(1_200, memo.lookup((0 until 1_200).map { "k$it" }).size)
    }

    @Test fun pastTheCapTheLeastRecentlyUsedGoInABatch() = runBlocking {
        val max = TranslationMemoRepository.MAX_ROWS
        // Filled to the cap in a few stores, oldest first; "old0" is then used again, so it is kept.
        val chunk = TranslationMemoRepository.EVICT_BATCH
        for (start in 0 until max step chunk) memo.store((start until start + chunk).associate { "old$it" to "t" }, now = 1_000L + start)
        assertEquals(max, memo.count())
        memo.touch(listOf("old0"), now = 1_000_000L)
        memo.store(mapOf("new" to "fresh"), now = 2_000_000L)
        assertEquals(max + 1 - (1 + TranslationMemoRepository.EVICT_BATCH), memo.count())
        val left = memo.lookup(listOf("old0", "old1", "new", "old${max - 1}"))
        assertTrue("used again: kept", "old0" in left)
        assertTrue("least recently used: gone", "old1" !in left)
        assertTrue("new" in left && "old${max - 1}" in left)
    }

    @Test fun clearEmptiesItAndTheSizeFollows() = runBlocking {
        memo.store(mapOf("a" to "Hello."))
        assertTrue(memo.sizeBytes() > 0)
        memo.clear()
        assertEquals(0, memo.count())
        assertEquals(0L, memo.sizeBytes())
    }
}
