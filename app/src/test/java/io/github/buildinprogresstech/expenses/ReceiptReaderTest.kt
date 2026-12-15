package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.GeminiModels
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.Tax
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.TimeUnit
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/**
 * Reading receipts against a fake Gemini (MockWebServer) and a real in-memory database.
 * Every receipt, key and answer here is made up.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReceiptReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo
    private lateinit var receipts: File
    private var key: String? = "test-key-123"
    private lateinit var reader: ReceiptReader
    private lateinit var store: FolderReceiptStore

    private val now = java.time.Instant.parse("2026-12-13T20:00:00Z") // 12:00 on the 13th, Pacific
    private val photoBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
    private val meta = QueuedReceipt("c0ffee00-1111-2222-3333-444455556666", "2026-11-30T23:30:00-05:00")

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 1) }
        receipts = tmp.newFolder("receipts")
        val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
        val gemini = GeminiClient({ key }, server.url("/").toString(), http, usage = { m, c, t -> repo.recordUsage(m, c, t, now) })
        store = FolderReceiptStore(receipts)
        reader = ReceiptReader(repo, gemini, store, { ZoneId.of("America/Toronto") })
    }

    @After
    fun tearDown() {
        db.close()
        server.close()
    }

    private fun photo(): File = tmp.newFile().apply { writeBytes(photoBytes) }

    /** A generateContent answer whose JSON text is [text]. */
    private fun answer(text: String, finish: String = "STOP") = MockResponse.Builder().code(200).body(
        buildJsonObject {
            putJsonArray("candidates") {
                add(buildJsonObject {
                    put("content", buildJsonObject { putJsonArray("parts") { add(buildJsonObject { put("text", text) }) } })
                    put("finishReason", finish)
                })
            }
        }.toString(),
    ).build()

    private fun failure(code: Int, status: String, message: String, reason: String? = null) = MockResponse.Builder().code(code).body(
        buildJsonObject {
            put("error", buildJsonObject {
                put("code", code); put("message", message); put("status", status)
                if (reason != null) put("details", buildJsonArray { add(buildJsonObject { put("reason", reason) }) })
            })
        }.toString(),
    ).build()

    private val groceries = """{"merchant":"Maple Market","date":"2026-11-30","category":"Groceries","amount":42.17,"isReturn":false,"currency":"CAD","paymentMethod":"Visa","description":"Weekly groceries"}"""

    @Test
    fun aReadReceiptIsStoredWithItsFile() = runTest {
        server.enqueue(answer(groceries))
        val out = reader.read(meta, photo()) as ReadOutcome.Logged

        val row = repo.expense("app-${meta.clientId}")!!
        assertEquals(out.expense, row)
        assertEquals(LocalDate.of(2026, 11, 30), row.date)
        assertEquals("Maple Market", row.merchant)
        assertEquals(42.17, row.amount, 0.0)
        assertEquals("app", row.source)
        assertTrue(row.hasReceipt)
        assertEquals("Expense app ${meta.clientId}.jpg", row.sourceFile)
        // The photo is saved under the expense's name, where the gallery and the receipt screen find it.
        val saved = store.find(row.fileId)!!
        assertEquals("receipt-app-${meta.clientId}.jpg", saved.name)
        assertTrue(photoBytes.contentEquals(File(receipts, saved.name).readBytes()))

        // The request: the fields model, the key in a header (never in the URL), the photo inline.
        val req = server.takeRequest()
        assertEquals("/v1beta/models/${GeminiModels.DEFAULT}:generateContent", req.url.encodedPath)
        assertNull(req.url.queryParameter("key"))
        assertEquals("test-key-123", req.headers["x-goog-api-key"])
        val body = kotlinx.serialization.json.Json.parseToJsonElement(req.body!!.utf8()).jsonObject
        val inline = body["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[0].jsonObject["inline_data"]!!.jsonObject
        assertEquals("image/jpeg", inline["mime_type"]!!.jsonPrimitive.content)
        assertEquals(Base64.getEncoder().encodeToString(photoBytes), inline["data"]!!.jsonPrimitive.content)
    }

    @Test
    fun theScanRowTextUsesTheReceiptsCurrencyAgainstTheHomeOne() = runTest {
        // Home is CAD (the default): a yen receipt reads as yen, a home receipt keeps the dollar look.
        server.enqueue(answer(groceries.replace("42.17", "2530").replace("\"CAD\"", "\"JPY\"")))
        assertEquals("¥2,530", (reader.read(meta, photo()) as ReadOutcome.Logged).amountText)
        server.enqueue(answer(groceries.replace("42.17", "1234.5")))
        assertEquals("$1,234.50", (reader.read(meta.copy(clientId = "other-scan-1"), photo()) as ReadOutcome.Logged).amountText)
    }

    @Test
    fun theCaptureDayIsTheUsersDayNotUtc() = runTest {
        // Taken 23:30 in Toronto on Nov 30 (04:30 UTC on Dec 1). Dec 25 is in the future and can't be swapped, so the
        // capture day is used: Nov 30 in Toronto, not Dec 1 in UTC.
        server.enqueue(answer(groceries.replace("2026-11-30", "2026-12-25")))
        val out = reader.read(meta, photo()) as ReadOutcome.Logged
        assertEquals(LocalDate.of(2026, 11, 30), out.expense.date)
        assertEquals("date read as 2026-12-25, used capture date", out.dateNote)
    }

    @Test
    fun theUsersCategoriesAreOffered() = runTest {
        repo.editCategories(CategoryEdit.Remove("Groceries")); repo.editCategories(CategoryEdit.Add("Food")); repo.editCategories(CategoryEdit.Add("Pets"))
        // Down to the three categories the test offers.
        listOf("Dining", "Transport", "Utilities", "Shopping", "Home Improvement", "Travel", "Health", "Entertainment").forEach { repo.editCategories(CategoryEdit.Remove(it)) }
        server.enqueue(answer(groceries.replace("Groceries", "Pets")))
        val out = reader.read(meta, photo()) as ReadOutcome.Logged
        assertEquals("Pets", out.expense.category)
        val body = server.takeRequest().body!!.utf8()
        assertTrue(""""enum":["Food","Pets","Other"]""" in body)
    }

    @Test
    fun theUsersCurrencyAndRegionAreUsed() = runTest {
        repo.saveSettings(io.github.buildinprogresstech.expenses.core.AppSettings(regionId = "QC", currency = "EUR"))
        server.enqueue(answer(groceries.replace("\"currency\":\"CAD\",", "")))
        val out = reader.read(meta, photo()) as ReadOutcome.Logged
        assertEquals("EUR", out.expense.currency)
        val sent = server.takeRequest().body!!.utf8()
        assertTrue("Default to EUR." in sent)
        assertTrue("America/Toronto" in sent)

        server.enqueue(answer(itemsAnswer))
        reader.readItems(out.expense.fileId, photo())
        assertTrue("from Quebec, Canada." in server.takeRequest().body!!.utf8())
    }

    @Test
    fun readingTheSameReceiptTwiceStoresItOnce() = runTest {
        server.enqueue(answer(groceries))
        server.enqueue(answer(groceries.replace("42.17", "99.99")))
        reader.read(meta, photo())
        val again = reader.read(meta, photo()) as ReadOutcome.Logged
        assertEquals(42.17, again.expense.amount, 0.0)
        assertEquals(1, db.dao().expenses().size)
    }

    @Test
    fun anUnreadableReceiptStoresNothing() = runTest {
        server.enqueue(answer("""{"merchant":"","category":"Other","amount":0,"isReturn":false,"currency":"CAD"}"""))
        assertEquals(ReadOutcome.Unreadable, reader.read(meta, photo()))
        assertTrue(db.dao().expenses().isEmpty())
        assertNull(store.find("app-${meta.clientId}"))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun aRejectedKeyNeedsTheUser() = runTest {
        server.enqueue(failure(400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key.", "API_KEY_INVALID"))
        val out = reader.read(meta, photo()) as ReadOutcome.Failed
        assertTrue(out.failure is GeminiFailure.Key)
        assertTrue(db.dao().expenses().isEmpty())
    }

    @Test
    fun withoutAKeyNothingIsSent() = runTest {
        key = null
        val out = reader.read(meta, photo()) as ReadOutcome.Failed
        assertEquals(GeminiFailure.Key(GeminiClient.NO_KEY), out.failure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun overloadIsRetriedLaterAndAPerMinuteLimitIsNotDaily() = runTest {
        server.enqueue(failure(429, "RESOURCE_EXHAUSTED", "Quota exceeded."))
        server.enqueue(failure(503, "UNAVAILABLE", "The model is overloaded."))
        val limit = (reader.read(meta, photo()) as ReadOutcome.Failed).failure
        assertTrue(limit is GeminiFailure.Quota && !limit.daily)
        assertTrue((reader.read(meta, photo()) as ReadOutcome.Failed).failure is GeminiFailure.Later)
        assertTrue(db.dao().expenses().isEmpty())
    }

    @Test
    fun theChosenModelReadsBothTheFieldsAndTheItems() = runTest {
        repo.saveSettings(io.github.buildinprogresstech.expenses.core.AppSettings(geminiModel = "gemini-3.1-flash-lite"))
        server.enqueue(answer(groceries))
        val out = reader.read(meta, photo()) as ReadOutcome.Logged
        assertEquals("/v1beta/models/gemini-3.1-flash-lite:generateContent", server.takeRequest().url.encodedPath)
        server.enqueue(answer(itemsAnswer))
        reader.readItems(out.expense.fileId, photo())
        assertEquals("/v1beta/models/gemini-3.1-flash-lite:generateContent", server.takeRequest().url.encodedPath)
    }

    @Test
    fun aMissingModelWaitsForTheUserInsteadOfFailingTheReceipt() = runTest {
        server.enqueue(failure(404, "NOT_FOUND", "models/gemini-9 is not found for API version v1beta"))
        val out = reader.read(meta, photo()) as ReadOutcome.Failed
        assertTrue(out.failure is GeminiFailure.Model)
        assertTrue(db.dao().expenses().isEmpty())
    }

    private fun dailyLimit() = MockResponse.Builder().code(429).body(
        """{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED","details":[
            {"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","quotaValue":"20"}]}]}}""",
    ).build()

    @Test
    fun aFailureNamesTheModelThatCalledNotTheOneChosenLater() = runTest {
        server.enqueue(dailyLimit())
        val first = reader.read(meta, photo()) as ReadOutcome.Failed
        assertEquals(GeminiModels.DEFAULT, first.model)
        repo.saveSettings(io.github.buildinprogresstech.expenses.core.AppSettings(geminiModel = "gemini-3.1-flash-lite"))
        server.enqueue(dailyLimit())
        val second = reader.read(meta, photo()) as ReadOutcome.Failed
        assertEquals("gemini-3.1-flash-lite", second.model)
        // a limit flagged for the model that was used leaves the other one free to read
        repo.flagDailyLimit(second.model, 20, now)
        assertTrue(repo.dailyLimitReached("gemini-3.1-flash-lite", now))
        assertFalse(repo.dailyLimitReached(GeminiModels.DEFAULT, now))
        assertFalse(repo.dailyLimitReached("gemini-3.1-flash-lite", now.plusSeconds(13 * 3600)))
    }

    @Test
    fun aDailyLimitIsToldFromAPerMinuteOneAndNamesTheResetTime() = runTest {
        server.enqueue(dailyLimit())
        val out = reader.read(meta, photo()) as ReadOutcome.Failed
        val q = out.failure as GeminiFailure.Quota
        assertTrue(q.daily)
        assertEquals(20L, q.limit)
        // reset 2026-12-14 08:00 UTC = 03:00 in Toronto
        val text = failureText(q, "gemini-3.5-flash", ZoneId.of("America/Toronto"), now)
        assertTrue(text, "gemini-3.5-flash" in text && "03:00" in text)
    }

    @Test
    fun aDailyLimitOnLineItemsSaysWhenItResets() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Maple Market", "Groceries", 8.13, source = "app", hasReceipt = true))
        server.enqueue(dailyLimit())
        val e = runCatching { reader.readItems("app-1", photo()) }.exceptionOrNull()
        assertTrue(e is IOException && "Daily limit" in e.message!!)
    }

    @Test
    fun everyAnswerIsCountedAndTokensOnlyFromASuccess() = runTest {
        val withTokens = MockResponse.Builder().code(200).body(
            """{"candidates":[{"content":{"parts":[{"text":${kotlinx.serialization.json.JsonPrimitive(groceries)}}]},"finishReason":"STOP"}],
               "usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":80,"thoughtsTokenCount":20}}""",
        ).build()
        server.enqueue(failure(429, "RESOURCE_EXHAUSTED", "Quota exceeded."))
        server.enqueue(withTokens)
        reader.read(meta, photo())
        reader.read(meta, photo())
        val row = db.dao().observeUsageSince("2026-12-13").first().single()
        assertEquals("2026-12-13", row.day)
        assertEquals(GeminiModels.DEFAULT, row.model)
        assertEquals(2L, row.requests)
        assertEquals(1L, row.limited)
        assertEquals(1200L, row.promptTokens)
        assertEquals(100L, row.outputTokens)
    }

    @Test
    fun aKeyProblemOrNoKeyIsNotCountedAsUse() = runTest {
        key = null
        reader.read(meta, photo())
        assertTrue(db.dao().observeUsageSince("2026-01-01").first().isEmpty())
    }

    private fun clientWith(sink: GeminiClient.UsageSink) =
        GeminiClient({ key }, server.url("/").toString(), OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build(), usage = sink)

    @Test
    fun aFailingUsageSinkDoesNotFailGenerate() = runTest {
        server.enqueue(answer(groceries))
        val client = clientWith { _, _, _ -> throw IllegalStateException("disk full") }
        assertTrue(client.generate(GeminiModels.DEFAULT, buildJsonObject { }) is GeminiClient.Answer.Ok)
    }

    @Test
    fun aCancellationFromTheUsageSinkIsRethrown() = runTest {
        server.enqueue(answer(groceries))
        val client = clientWith { _, _, _ -> throw CancellationException("stopped") }
        val e = runCatching { client.generate(GeminiModels.DEFAULT, buildJsonObject { }) }.exceptionOrNull()
        assertTrue(e is CancellationException)
    }

    @Test
    fun anAnswerIsCountedEvenIfTheReadIsCancelledMeanwhile() = runTest {
        // Gemini answers 500 ms after the request arrives; the read is cancelled while the call is in flight.
        server.enqueue(answer(groceries).newBuilder().headersDelay(500, TimeUnit.MILLISECONDS).build())
        val client = clientWith { m, c, t -> repo.recordUsage(m, c, t, now) }
        val read = CoroutineScope(Dispatchers.IO).launch { client.generate(GeminiModels.DEFAULT, buildJsonObject { }) }
        server.takeRequest() // the call is in flight
        read.cancel()
        read.join()
        assertTrue(read.isCancelled)
        val row = db.dao().observeUsageSince("2026-12-13").first().single()
        assertEquals(1L, row.requests)
    }

    @Test
    fun aCutOffAnswerIsWorthAnotherTry() = runTest {
        server.enqueue(answer("{\"merchant\":\"Ma", finish = "MAX_TOKENS"))
        assertEquals(ReadOutcome.BadAnswer("Gemini stopped early (MAX_TOKENS); try again"), reader.read(meta, photo()))
    }

    @Test(expected = IOException::class)
    fun noConnectionThrows() = runTest {
        server.close()
        reader.read(meta, photo())
    }

    // --- line items ---

    private val itemsAnswer = """{"merchant":"Maple Market","taxMarkersShown":true,"items":[
        {"name":"Organic bananas","price":2.49,"taxed":"no"},
        {"name":"Dish soap","price":4.99,"taxed":"yes"},
        {"name":"Subtotal","price":0,"taxed":"no"}],"subtotal":7.48,"tax":0.65,"total":8.13}"""

    @Test
    fun aForeignReceiptsItemsAreReadWithTheNeutralPrompt() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Ramen Shop", "Dining", 2200.0, "JPY", source = "app", hasReceipt = true))
        server.enqueue(answer(itemsAnswer))
        reader.readItems("app-1", photo())
        val sent = server.takeRequest().body!!.utf8()
        assertTrue("printed in JPY" in sent)
        assertTrue("HST" !in sent)
    }

    @Test
    fun changingTheCurrencyForgetsTheStoredItems() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Ramen Shop", "Dining", 2200.0, "JPY", source = "app", hasReceipt = true))
        server.enqueue(answer(itemsAnswer))
        reader.readItems("app-1", photo())
        assertTrue(repo.hasItems("app-1"))
        repo.save(io.github.buildinprogresstech.expenses.core.SaveRequest(fileId = "app-1", date = "2026-11-30", merchant = "Ramen Shop", category = "Dining", amount = 2200.0, currency = "CAD"))
        assertTrue(!repo.hasItems("app-1"))
    }

    @Test
    fun lineItemsAreReadOnceAndStored() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Maple Market", "Groceries", 8.13, source = "app", hasReceipt = true))
        server.enqueue(answer(itemsAnswer))
        val pdf = tmp.newFile().apply { writeBytes("%PDF-1.4 made up".toByteArray()) }

        val items = reader.readItems("app-1", pdf)
        assertEquals(listOf("Organic bananas", "Dish soap"), items.items.map { it.name })
        assertEquals(listOf(Tax.NONE, Tax.HST), items.items.map { it.tax })
        assertTrue(items.items.all { it.category == "Groceries" })
        assertEquals(0.65, items.receiptTax!!, 0.0)
        assertEquals(7.48, items.receiptSubtotal!!, 0.0)

        val req = server.takeRequest()
        assertEquals("/v1beta/models/${GeminiModels.DEFAULT}:generateContent", req.url.encodedPath)
        assertTrue(""""mime_type":"application/pdf"""" in req.body!!.utf8())
        // Stored: the next look doesn't ask Gemini again.
        assertEquals(items, repo.receiptItems("app-1"))
        assertTrue(repo.hasItems("app-1"))
    }

    @Test
    fun aFailedItemsReadStoresNothing() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Maple Market", "Groceries", 8.13, source = "app", hasReceipt = true))
        server.enqueue(failure(503, "UNAVAILABLE", "The model is overloaded."))
        val e = runCatching { reader.readItems("app-1", photo()) }.exceptionOrNull()
        assertTrue(e is IOException && "unavailable" in e.message!!)
        assertFalse(repo.hasItems("app-1"))
    }

    @Test
    fun theFileTypeComesFromItsFirstBytes() {
        assertEquals("application/pdf", ReceiptReader.fileType(tmp.newFile().apply { writeBytes("%PDF-1.7".toByteArray()) }))
        assertEquals("image/png", ReceiptReader.fileType(tmp.newFile().apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D)) }))
        assertEquals("image/webp", ReceiptReader.fileType(tmp.newFile().apply { writeBytes("RIFF\u0000\u0000\u0000\u0000WEBPVP8".toByteArray()) }))
        assertEquals("image/jpeg", ReceiptReader.fileType(photo()))
    }
}
