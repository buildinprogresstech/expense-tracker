package io.github.buildinprogresstech.expenses

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** A store that can hold two files with the same name: an app-owned copy in Restored/ and the original. Made-up data. */
private class TwoCopiesStore : ReceiptStore {
    val files = mutableListOf<ReceiptFile>()
    val refusing = mutableSetOf<String>()

    fun add(where: String, name: String, savedAt: Instant, deletable: Boolean = true) {
        files += ReceiptFile(Uri.parse("content://fake/$where/$name"), name, "image/jpeg", savedAt, 1000, deletable)
    }

    override suspend fun list() = files.toList()
    override suspend fun find(fileId: String) = files.firstOrNull { it.name == "receipt-$fileId.jpg" }
    override suspend fun save(fileId: String, source: File, pdf: Boolean, savedAt: Instant) = Unit
    override suspend fun copy(file: ReceiptFile, dest: File) = Unit
    override suspend fun delete(file: ReceiptFile): Boolean {
        if (file.uri.toString() in refusing) return false
        files.remove(file)
        return true
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SameNameReceiptsTest {
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private fun ago(days: Long) = now - Duration.ofDays(days)
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo
    private val store = TwoCopiesStore()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 4) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `deleting an expense's receipt removes every copy of it and nothing else`() = runTest {
        store.add("restored", "receipt-app-1.jpg", ago(2))
        store.add("folder", "receipt-app-1.jpg", ago(60))
        store.add("folder", "receipt-app-2.jpg", ago(60))
        assertTrue(deleteReceiptFiles(store, "app-1").isEmpty())
        assertEquals(listOf("receipt-app-2.jpg"), store.files.map { it.name })
    }

    @Test
    fun `deleting a tile removes its same-named copy and returns the ones that need confirming`() = runTest {
        store.add("restored", "receipt-app-1.jpg", ago(2), deletable = true)
        store.add("folder", "receipt-app-1.jpg", ago(60), deletable = false)
        store.refusing += "content://fake/folder/receipt-app-1.jpg"
        val tile = store.files.first { it.uri.toString().contains("restored") }
        val confirm = deleteNamed(store, listOf(tile))
        assertEquals(listOf("content://fake/folder/receipt-app-1.jpg"), confirm.map { it.uri.toString() })
        assertEquals(1, store.files.size)
    }

    @Test
    fun `the clean-up deletes both copies of an old receipt`() = runTest {
        store.add("restored", "receipt-app-1.jpg", ago(45))
        store.add("folder", "receipt-app-1.jpg", ago(45))
        store.add("folder", "receipt-app-new.jpg", ago(3))
        val out = PhotoCleaner(repo, store) { now }.clean()
        assertEquals(2, out.deleted)
        assertEquals(listOf("receipt-app-new.jpg"), store.files.map { it.name })
    }

    @Test
    fun `the clean-up lists a same-named file that needs confirming, once each`() = runTest {
        store.add("restored", "receipt-app-1.jpg", ago(45), deletable = false)
        store.add("folder", "receipt-app-1.jpg", ago(45), deletable = false)
        val out = PhotoCleaner(repo, store) { now }.clean()
        assertEquals(0, out.deleted)
        assertEquals(2, out.needsConfirm.size)
    }

    @Test
    fun `the clean-up keeps both copies while the newest one isn't due`() = runTest {
        store.add("restored", "receipt-app-1.jpg", ago(40))   // an old v0.8.0 copy
        store.add("folder", "receipt-app-1.jpg", ago(2))      // the original, found through a grant two days ago
        val out = PhotoCleaner(repo, store) { now }.clean()
        assertEquals(0, out.deleted)
        assertEquals(2, store.files.size)
    }

    @Test
    fun `only this app's receipt names are matched to same-named files`() = runTest {
        store.add("restored", "IMG_1.jpg", ago(2))
        store.add("folder", "IMG_1.jpg", ago(60))
        val tile = store.files.first { it.uri.toString().contains("folder") }
        assertTrue(deleteNamed(store, listOf(tile)).isEmpty())
        assertEquals(listOf("content://fake/restored/IMG_1.jpg"), store.files.map { it.uri.toString() })   // the other IMG_1.jpg isn't ours
    }
}
