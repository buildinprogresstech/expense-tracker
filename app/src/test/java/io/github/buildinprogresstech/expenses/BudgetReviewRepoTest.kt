package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.Backup
import io.github.buildinprogresstech.expenses.core.DEFAULT_REVIEW_THRESHOLD
import io.github.buildinprogresstech.expenses.core.META_REVIEW_THRESHOLD
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

/** Budget review threshold persistence on an in-memory Room database. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetReviewRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 10) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun defaultIs15() = runTest {
        assertEquals(15, repo.data.first().reviewThreshold)
    }

    @Test
    fun saving20ReadsBack20AndSavingNullReadsBackNullAndStoresOff() = runTest {
        repo.saveReviewThreshold(20)
        assertEquals(20, repo.data.first().reviewThreshold)
        assertEquals("20", repo.meta(META_REVIEW_THRESHOLD))

        repo.saveReviewThreshold(null)
        assertEquals(null, repo.data.first().reviewThreshold)
        assertEquals("off", repo.meta(META_REVIEW_THRESHOLD))
    }

    @Test
    fun saving7ThrowsIOExceptionAndChangesNothing() = runTest {
        repo.saveReviewThreshold(20)
        val e = runCatching { repo.saveReviewThreshold(7) }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals(20, repo.data.first().reviewThreshold)
        assertEquals("20", repo.meta(META_REVIEW_THRESHOLD))
    }

    @Test
    fun snapshotThenRestoreOnFreshDbKeepsOff() = runTest {
        repo.saveReviewThreshold(null)
        val snap = repo.snapshot(Instant.parse("2026-12-10T12:00:00Z"))
        assertEquals("off", snap.meta[META_REVIEW_THRESHOLD])

        val freshDb = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        try {
            val freshRepo = ExpenseRepo(freshDb) { LocalDate.of(2026, 12, 10) }
            freshRepo.restore(snap)
            assertEquals(null, freshRepo.data.first().reviewThreshold)
            assertEquals("off", freshRepo.meta(META_REVIEW_THRESHOLD))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun backupWithoutTheKeyRestoresToDefault15() = runTest {
        repo.saveReviewThreshold(25)
        val backup = Backup(
            createdAt = "2026-12-10T12:00:00Z",
            meta = mapOf("currency" to "CAD"),
        )
        assertTrue(META_REVIEW_THRESHOLD !in backup.meta)

        repo.restore(backup)
        assertEquals(DEFAULT_REVIEW_THRESHOLD, repo.data.first().reviewThreshold)
        assertEquals(15, repo.data.first().reviewThreshold)
    }
}
