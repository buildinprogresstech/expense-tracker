package io.github.buildinprogresstech.expenses

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.Tax
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** A gallery stand-in: files with a saved time and whether the app may delete them; can be told to fail. */
class FakeGallery : ReceiptStore {
    val files = linkedMapOf<String, ReceiptFile>()
    val failing = mutableSetOf<String>()
    /** Listed as the app's, but Android refuses to delete them without the user (its ownership was out of date). */
    val refusing = mutableSetOf<String>()

    fun add(name: String, savedAt: Instant, deletable: Boolean = true) {
        files[name] = ReceiptFile(Uri.parse("content://media/fake/$name"), name, if (name.endsWith(".pdf")) PDF else "image/jpeg", savedAt, 1000, deletable)
    }

    override suspend fun list() = files.values.sortedByDescending { it.savedAt }
    override suspend fun find(fileId: String) = files.values.firstOrNull { it.name.removePrefix("receipt-").substringBeforeLast('.') == fileId }
    override suspend fun save(fileId: String, source: File, pdf: Boolean, savedAt: Instant) = add("receipt-$fileId." + if (pdf) "pdf" else "jpg", savedAt)
    override suspend fun copy(file: ReceiptFile, dest: File) = dest.writeText(file.name)
    override suspend fun delete(file: ReceiptFile): Boolean {
        if (file.name in failing) throw IOException("storage error")
        if (!file.deletable || file.name in refusing) return false
        files.remove(file.name)
        return true
    }
}

/** The receipt photo clean-up against a fake gallery and a real in-memory database, made-up data only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PhotoCleanerTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo
    private val gallery = FakeGallery()
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val day = LocalDate.of(2026, 10, 20)
    private fun ago(days: Long) = now - Duration.ofDays(days)
    private val cleaner get() = PhotoCleaner(repo, gallery) { now }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 4) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun oldPhotosGoAndEverythingElseStays() = runTest {
        gallery.add("receipt-app-old.jpg", ago(45))
        gallery.add("receipt-app-oldpdf.pdf", ago(31))
        gallery.add("receipt-app-new.jpg", ago(3))
        gallery.add("receipt-app-kept.jpg", ago(200))
        gallery.add("IMG_2041.jpg", ago(400))            // the user's own file in the folder
        repo.setKept(listOf("app-kept"), keep = true)

        val out = cleaner.clean()
        assertEquals(2, out.deleted)
        assertTrue(out.needsConfirm.isEmpty())
        assertEquals(setOf("receipt-app-new.jpg", "receipt-app-kept.jpg", "IMG_2041.jpg"), gallery.files.keys)
        assertEquals(now.toString(), repo.meta(PhotoCleaner.LAST_CLEANUP))
    }

    @Test
    fun theCleanUpNeverTouchesExpensesSplitsOrItems() = runTest {
        repo.addRead(CoreExpense("app-1", day, "Corner Grocer", "Groceries", 50.0, source = "app", hasReceipt = true))
        val items = listOf(SplitItem("Bread", 20.0, Tax.NONE, "Groceries"), SplitItem("Tape", 30.0, Tax.HST, "Groceries"))
        repo.storeReadItems("app-1", items, 50.0, 0.0, 50.0)
        repo.saveSplit("app-1", listOf(items[0], items[1].copy(category = "Shopping")))
        gallery.add("receipt-app-1.jpg", ago(40))
        val before = repo.snapshot(now)

        assertEquals(1, cleaner.clean().deleted)
        assertNull(gallery.find("app-1"))
        assertEquals(before, repo.snapshot(now))
        assertEquals(2, repo.receiptItems("app-1")!!.items.size)
    }

    @Test
    fun photosFromBeforeAReinstallWaitForTheUser() = runTest {
        gallery.add("receipt-app-mine.jpg", ago(40))
        gallery.add("receipt-app-before.jpg", ago(40), deletable = false)
        val out = cleaner.clean()
        assertEquals(1, out.deleted)
        assertEquals(listOf("receipt-app-before.jpg"), out.needsConfirm.map { it.name })
        assertTrue("receipt-app-before.jpg" in gallery.files)
    }

    @Test
    fun aDeleteAndroidRefusesGoesToTheUserToo() = runTest {
        gallery.add("receipt-app-a.jpg", ago(40))
        gallery.refusing += "receipt-app-a.jpg"
        val out = cleaner.clean()
        assertEquals(0, out.deleted)
        assertEquals(listOf("receipt-app-a.jpg"), out.needsConfirm.map { it.name })
    }

    @Test
    fun theSettingDecidesTheAgeAndZeroTurnsItOff() = runTest {
        gallery.add("receipt-app-a.jpg", ago(10))
        gallery.add("receipt-app-b.jpg", ago(100))
        repo.saveSettings(AppSettings(photoDays = 0))
        assertEquals(0, cleaner.clean().deleted)
        assertEquals(2, gallery.files.size)
        repo.saveSettings(AppSettings(photoDays = 7))
        assertEquals(2, cleaner.clean().deleted)
        assertTrue(gallery.files.isEmpty())
    }

    @Test
    fun oneFailedDeleteDoesntStopTheRest() = runTest {
        gallery.add("receipt-app-a.jpg", ago(40))
        gallery.add("receipt-app-b.jpg", ago(41))
        gallery.failing += "receipt-app-a.jpg"
        val out = cleaner.clean()
        assertEquals(CleanupResult(1, emptyList(), failed = 1), out)
        assertEquals(setOf("receipt-app-a.jpg"), gallery.files.keys)
    }

    @Test
    fun cleanUpBookkeepingIsNotInBackups() = runTest {
        cleaner.clean()
        assertFalse(repo.snapshot(now).meta.containsKey(PhotoCleaner.LAST_CLEANUP))
    }

    @Test
    fun theFolderStoreSavesOnceUnderTheReceiptsName() = runTest {
        val store = FolderReceiptStore(tmp.newFolder("gallery"))
        val photo = tmp.newFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        store.save("app-1~groceries", photo, pdf = false, savedAt = ago(5))
        store.save("app-1", tmp.newFile().apply { writeBytes(byteArrayOf(9)) }, pdf = false, savedAt = now)
        val f = store.find("app-1")!!
        assertEquals("receipt-app-1.jpg", f.name)
        assertEquals(3L, f.size)                     // the second save didn't overwrite it
        assertEquals(ago(5), f.savedAt)
        assertTrue(store.delete(f))
        assertNull(store.find("app-1"))
    }
}
