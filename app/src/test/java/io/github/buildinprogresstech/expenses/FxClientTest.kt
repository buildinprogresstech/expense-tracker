package io.github.buildinprogresstech.expenses

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** The exchange-rate client against a fake service (MockWebServer). */
class FxClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: FxClient

    private fun reply(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        client = FxClient(server.url("/").toString())
    }

    @After
    fun stop() = server.close()

    @Test
    fun aGoodAnswerIsTheRateAndOnlyCodesAndDateAreSent() {
        server.enqueue(reply("""{"date":"2026-11-21","base":"JPY","quote":"CAD","rate":0.0089846}"""))
        assertEquals(FxAnswer.Rate(0.0089846), client.rate(LocalDate.of(2026, 11, 21), "JPY", "CAD"))
        val r = server.takeRequest()
        assertEquals("/v2/rate/JPY/CAD", r.url.encodedPath)
        assertEquals("2026-11-21", r.url.queryParameter("date"))
        assertEquals(1, r.url.querySize)
        assertNull(r.headers["Authorization"])
    }

    @Test
    fun noDateAsksForTheLatestRate() {
        server.enqueue(reply("""{"date":"2026-12-04","base":"JPY","quote":"CAD","rate":0.009}"""))
        client.rate(null, "JPY", "CAD")
        assertEquals(0, server.takeRequest().url.querySize)
    }

    @Test
    fun anUnknownCurrencyAndAMissingDayAreAnswersNotErrors() {
        server.enqueue(reply("""{"status":422,"message":"invalid currency: XXX"}""", 422))
        server.enqueue(reply("""{"status":404,"message":"not found"}""", 404))
        assertEquals(FxAnswer.Unsupported, client.rate(LocalDate.of(2026, 11, 21), "XXX", "CAD"))
        assertEquals(FxAnswer.NoRate, client.rate(LocalDate.of(2026, 12, 30), "JPY", "CAD"))
    }

    @Test
    fun serverErrorsAndGarbageAreNetworkProblems() {
        server.enqueue(reply("oops", 503))
        server.enqueue(reply("""{"rate":"fast"}"""))
        server.enqueue(reply("""{"rate":0}"""))
        repeat(3) {
            try {
                client.rate(LocalDate.of(2026, 11, 21), "JPY", "CAD")
                fail("should have thrown")
            } catch (e: IOException) {
                assertTrue(e.message!!.isNotEmpty())
            }
        }
    }
}
