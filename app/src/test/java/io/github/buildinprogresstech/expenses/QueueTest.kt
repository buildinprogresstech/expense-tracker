package io.github.buildinprogresstech.expenses

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class QueueTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun queueWithOne(): Triple<ReceiptQueue, QueuedReceipt, File> {
        val queue = ReceiptQueue(ApplicationProvider.getApplicationContext())
        val pdf = tmp.newFile("r.pdf").apply { writeText("%PDF-made-up") }
        queue.add(pdf, QueuedReceipt("c0ffee00-1111-2222-3333-444455556666", "2026-11-30T23:30:00-05:00", mimeType = "application/pdf"))
        val (meta, file) = queue.next()!!
        return Triple(queue, meta, file)
    }

    @Test
    fun rateLimitsAndNetworkErrorsDoNotCountAsBadAnswers() {
        val (queue, first, file) = queueWithOne()
        queue.noteError(file, first, "rate limit")
        val second = queue.next()!!.first
        queue.noteError(file, second, "offline")
        val third = queue.next()!!.first
        assertEquals(2, third.attempts)
        assertEquals(0, third.badAnswers)
    }

    @Test
    fun onlyBadAnswersAreCounted() {
        val (queue, first, file) = queueWithOne()
        queue.noteError(file, first, "garbled", badAnswer = true)
        val second = queue.next()!!.first
        queue.noteError(file, second, "rate limit")
        val third = queue.next()!!.first
        assertEquals(1, third.badAnswers)
        assertEquals(2, third.attempts)
    }

    @Test
    fun oldQueueFilesWithoutTheCountStillRead() {
        val queue = ReceiptQueue(ApplicationProvider.getApplicationContext())
        val pdf = tmp.newFile("old.pdf").apply { writeText("%PDF-made-up") }
        queue.add(pdf, QueuedReceipt("aaaa0000-1111-2222-3333-444455556666", "2026-11-30T23:30:00-05:00", mimeType = "application/pdf"))
        val (_, file) = queue.next()!!
        File(file.parentFile, file.nameWithoutExtension + ".json").writeText(
            """{"clientId":"aaaa0000-1111-2222-3333-444455556666","takenAt":"2026-11-30T23:30:00-05:00","mimeType":"application/pdf","attempts":2}""",
        )
        assertEquals(0, queue.next()!!.first.badAnswers)
    }
}
