package io.github.buildinprogresstech.expenses

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        Robolectric.setupContentProvider(TestReceiptProvider::class.java, "test.receipts")
    }

    private fun share(name: String) = Intent(Intent.ACTION_SEND).setClass(app, ShareActivity::class.java)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://test.receipts/$name"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun waitForScans(n: Int) {
        repeat(200) {
            if (app.scans.scans.value.size >= n) return
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
    }

    @Test
    fun twoSharesOneAfterTheOtherAreBothQueued() {
        val before = app.scans.scans.value.size
        ActivityScenario.launch<ShareActivity>(share("one")).close()
        waitForScans(before + 1)
        ActivityScenario.launch<ShareActivity>(share("two")).close()
        waitForScans(before + 2)
        assertEquals(before + 2, app.scans.scans.value.size)
    }

    @Test
    fun aFileUriOrThisAppsOwnContentIsRefused() = runBlocking {
        val before = app.scans.scans.value.size
        val own = Uri.parse("content://${app.packageName}.provider/private")
        val file = Uri.fromFile(File(app.cacheDir, "secret.png").apply { writeBytes(byteArrayOf(1)) })
        for (uri in listOf(file, own, Uri.parse("content://test.receipts/untyped"))) {
            assertEquals("Only photos and PDFs can be added", importUri(app, app, uri))
        }
        assertEquals(before, app.scans.scans.value.size)
    }

    @Test
    fun anotherAppsPhotoIsAccepted() = runBlocking {
        val message = importUri(app, app, Uri.parse("content://test.receipts/ok"))
        assertTrue(message, message.startsWith("Receipt added"))
    }
}
