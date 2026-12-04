package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeminiItemsTest {
    /** A generateContent response whose answer is [parts], each a text part. */
    private fun response(vararg parts: String, finish: String = "STOP", extra: String = ""): String {
        val p = parts.joinToString(",") { """{"text":${JsonPrimitive(it)}}""" }
        return """{"candidates":[{"content":{"parts":[$extra$p]},"finishReason":"$finish"}]}"""
    }

    private val answer = """{"items":[
        {"name":"Crewneck","price":17.99,"taxed":"gst"},
        {"name":"Tape","price":"12.99","taxed":"yes"},
        {"name":"Bananas","price":1.49,"taxed":"no"},
        {"name":"Mystery","price":3.00,"taxed":"unknown"},
        {"name":"","price":2.00,"taxed":"no"},
        {"name":"Free bag","price":0,"taxed":"no"}
      ],"subtotal":35.47,"tax":2.59,"total":38.06}"""

    @Test
    fun `reads items, maps tax answers and drops empty ones`() {
        val r = parseReadItems(response(answer), "Groceries").getOrThrow()
        assertEquals(listOf("Crewneck", "Tape", "Bananas", "Mystery"), r.items.map { it.name })
        assertEquals(listOf(Tax.GST, Tax.HST, Tax.NONE, null), r.items.map { it.tax })
        assertEquals(12.99, r.items[1].price)
        assertTrue(r.items.all { it.category == "Groceries" })
        assertEquals(2.59, r.tax)
        assertEquals(38.06, r.total)
    }

    @Test
    fun `joins an answer split across parts and skips thoughts and signatures`() {
        val cut = answer.length / 2
        val extra = """{"text":"thinking...","thought":true},{"thoughtSignature":"abc"},"""
        val r = parseReadItems(response(answer.substring(0, cut), answer.substring(cut), extra = extra), "Groceries").getOrThrow()
        assertEquals(4, r.items.size)
    }

    @Test
    fun `a cut-off answer fails`() {
        val r = parseReadItems(response(answer.take(40), finish = "MAX_TOKENS"), "Groceries")
        assertEquals("Gemini stopped early (MAX_TOKENS); try again", r.exceptionOrNull()?.message)
    }

    @Test
    fun `invalid JSON and no items fail with a message`() {
        assertEquals("Gemini's answer wasn't valid JSON; try again", parseReadItems(response("not json"), "X").exceptionOrNull()?.message)
        assertEquals("No line items could be read from this receipt", parseReadItems(response("""{"items":[]}"""), "X").exceptionOrNull()?.message)
        assertTrue(parseReadItems("""{"candidates":[]}""", "X").isFailure)
    }

    @Test
    fun `unknown tax means none when the receipt printed zero tax`() {
        val zero = """{"items":[{"name":"Apples","price":4.00,"taxed":"unknown"}],"tax":0,"total":4.00}"""
        assertEquals(Tax.NONE, parseReadItems(response(zero), "Groceries").getOrThrow().items.single().tax)
    }

    @Test
    fun `geminiText joins only text parts`() {
        assertEquals("ab", geminiText(response("a", "b")).getOrThrow())
        // sanity: the helper builds valid JSON
        Json.parseToJsonElement(response("x\"y"))
    }
}
