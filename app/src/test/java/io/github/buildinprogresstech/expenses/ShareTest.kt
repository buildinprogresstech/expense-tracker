package io.github.buildinprogresstech.expenses

import android.content.ContentProvider
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Serves made-up bytes as an image, standing in for another app's share (Gallery, Files). */
class TestReceiptProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = if (uri.lastPathSegment == "untyped") null else "image/png"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = File(context!!.cacheDir, "served-${uri.lastPathSegment}.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** A shared photo reaches the queue, whether or not the app is open; anything that isn't another app's content is refused. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ShareTest {
    private val app = ApplicationProvider.getApplicationContext<ExpenseApp>()

    @Before
    fun serve() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        Robolectric.setupContentProvider(TestReceiptProvider::class.java, "test.receipts")
        // Same provider under this app's own authority (the owner lookup isn't registered under Robolectric, so the name rule refuses these; the owner rule is tested in :core).
        Robolectric.setupContentProvider(TestReceiptProvider::class.java, "${app.packageName}.testshare")
    }

    private fun share(name: String) = Intent(Intent.ACTION_SEND).setClass(app, ShareActivity::class.java)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://test.receipts/$name"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Launches a share and waits until the activity has finished itself, i.e. the copy is done. */
    private fun shareAndWait(name: String) {
        ActivityScenario.launch<ShareActivity>(share(name)).use { scenario ->
            repeat(200) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                var done = false
                scenario.onActivity { done = it.isFinishing }
                if (done) return
                Thread.sleep(25)
            }
            fail("share '$name' did not finish within 5 s (state ${scenario.state}, scans ${app.scans.scans.value.size})")
        }
    }

    @Test
    fun twoSharesOneAfterTheOtherAreBothQueued() {
        val before = app.scans.scans.value.size
        shareAndWait("one")
        assertEquals("after the first share", before + 1, app.scans.scans.value.size)
        shareAndWait("two")
        assertEquals("after the second share", before + 2, app.scans.scans.value.size)
    }

    @Test
    fun eachRefusedKindOfUriIsRefusedByItsOwnRule() = runBlocking {
        val before = app.scans.scans.value.size
        val file = Uri.fromFile(File(app.cacheDir, "secret.png").apply { writeBytes(byteArrayOf(1)) })
        val refused = mapOf(
            "file:// (refused here by its missing type; the scheme rule itself is tested in :core)" to file,
            "own authority (typed png)" to Uri.parse("content://${app.packageName}.testshare/x"),
            "own authority behind a user id" to Uri.parse("content://0@${app.packageName}.testshare/x"),
            "no type" to Uri.parse("content://test.receipts/untyped"),
        )
        for ((why, uri) in refused) assertEquals(why, "Only photos and PDFs can be added", importUri(app, app, uri))
        assertEquals(before, app.scans.scans.value.size)
    }

    @Test
    fun anotherAppsPhotoIsAccepted() = runBlocking {
        val message = importUri(app, app, Uri.parse("content://test.receipts/ok"))
        assertTrue(message, message.startsWith("Receipt added"))
    }

    @Test
    fun shareActivityHasItsOwnTaskAndIsTheOnlyShareTarget() {
        val pm = app.packageManager
        val info = pm.getActivityInfo(ComponentName(app, ShareActivity::class.java), 0)
        assertTrue("taskAffinity is ${info.taskAffinity}", info.taskAffinity.isNullOrEmpty())
        for (type in listOf("image/png", "application/pdf")) {
            val send = Intent(Intent.ACTION_SEND).setType(type).setPackage(app.packageName)
            val names = pm.queryIntentActivities(send, 0).map { it.activityInfo.name }
            assertEquals("SEND $type", listOf(ShareActivity::class.java.name), names)
        }
    }
}
