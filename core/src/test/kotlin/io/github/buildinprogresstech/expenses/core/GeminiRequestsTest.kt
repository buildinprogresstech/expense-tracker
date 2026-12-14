package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Request building and answer parsing for the receipt reads. Every receipt and answer here is made up. */
class GeminiRequestsTest {
    /** A generateContent answer whose text is [text]. */
    private fun answer(text: String, finish: String = "STOP") = buildJsonObject {
        putJsonArray("candidates") {
            add(buildJsonObject {
                put("content", buildJsonObject { putJsonArray("parts") { add(buildJsonObject { put("text", text) }) } })
                put("finishReason", finish)
            })
        }
    }.toString()

    private fun JsonObject.obj(vararg path: String): JsonObject = path.fold(this) { o, k -> o[k]!!.jsonObject }

    @Test
    fun `the fields request sends the file and asks for JSON with the user's categories`() {
        val cats = listOf("Groceries", "Pets", "Other")
        val r = receiptFieldsRequest("QUJD", "image/jpeg", cats, "CAD")
        val parts = r["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("image/jpeg", parts[0].jsonObject.obj("inline_data")["mime_type"]!!.jsonPrimitive.content)
        assertEquals("QUJD", parts[0].jsonObject.obj("inline_data")["data"]!!.jsonPrimitive.content)
        assertTrue(parts[1].jsonObject["text"]!!.jsonPrimitive.content.startsWith("Read this receipt or invoice image literally"))

        val config = r.obj("generationConfig")
        assertEquals("application/json", config["responseMimeType"]!!.jsonPrimitive.content)
        val props = config.obj("responseSchema", "properties")
        assertEquals(cats, props.obj("category")["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(props.obj("currency")["description"]!!.jsonPrimitive.content.startsWith("Default to CAD."))
        assertEquals(true, props.obj("date")["nullable"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun `the time zone is a hint for the currency and dates are Gregorian`() {
        fun props(zone: String?) = receiptFieldsRequest("QUJD", "image/jpeg", listOf("Other"), "CAD", zone).obj("generationConfig", "responseSchema", "properties")
        val withZone = props("Asia/Tokyo").obj("currency")["description"]!!.jsonPrimitive.content
        assertTrue("Asia/Tokyo" in withZone && withZone.startsWith("Default to CAD."))
        assertFalse("time zone" in props(null).obj("currency")["description"]!!.jsonPrimitive.content)
        for (z in listOf("", "  ", "UTC", "GMT", "Etc/GMT+5", "+05:30")) assertFalse("time zone" in props(z).obj("currency")["description"]!!.jsonPrimitive.content, z)
        assertTrue("Gregorian" in props(null).obj("date")["description"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the Home Improvement guidance is only given when that category exists`() {
        assertTrue("Home Depot" in categoryDescription(DEFAULT_CATEGORIES))
        assertFalse("Home Depot" in categoryDescription(listOf("Groceries", "Other")))
        assertTrue(categoryDescription(listOf("Groceries", "Other")).startsWith("Best-fit expense category: Groceries, Other."))
    }

    @Test
    fun `a category's hint follows the list, before the Home Improvement guidance, and blank hints are skipped`() {
        val cats = listOf("Groceries", "Baby", "Home Improvement", "Other")
        val d = categoryDescription(cats, mapOf("Baby" to "diapers, formula.", "Groceries" to "  "))
        assertTrue(d.startsWith("Best-fit expense category: Groceries, Baby, Home Improvement, Other. Baby: diapers, formula. Use Home Improvement"), d)
        assertFalse("Groceries:" in d)
        assertEquals(categoryDescription(cats), categoryDescription(cats, emptyMap()))
    }

    @Test
    fun `hints reach the fields request but the category enum is unchanged`() {
        val cats = listOf("Groceries", "Baby", "Other")
        val body = receiptFieldsRequest("x", "image/jpeg", cats, "CAD", hints = mapOf("Baby" to "diapers")).toString()
        assertTrue("Baby: diapers." in body)
        assertEquals(receiptFieldsRequest("x", "image/jpeg", cats, "CAD").toString(), receiptFieldsRequest("x", "image/jpeg", cats, "CAD", hints = emptyMap()).toString())
    }

    @Test
    fun `a file that isn't an image or PDF is sent as JPEG`() {
        assertEquals("application/pdf", receiptMime("application/pdf"))
        assertEquals("image/png", receiptMime("Image/PNG; charset=binary"))
        assertEquals("image/jpeg", receiptMime("application/octet-stream"))
        assertEquals("image/jpeg", receiptMime(null))
    }

    @Test
    fun `the items request matches the old backend's settings`() {
        val r = receiptItemsRequest("QUJD", "application/pdf", TaxRegions.ONTARIO)
        val config = r.obj("generationConfig")
        assertEquals(12000, config["maxOutputTokens"]!!.jsonPrimitive.int)
        assertEquals(1024, config.obj("thinkingConfig")["thinkingBudget"]!!.jsonPrimitive.int)
        assertEquals(0, config["temperature"]!!.jsonPrimitive.int)
        val taxed = config.obj("responseSchema", "properties", "items", "items", "properties", "taxed")
        assertEquals(listOf("yes", "gst", "no", "unknown"), taxed["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
        val prompt = r["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[1].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(prompt.startsWith("This is a shopping receipt or invoice from Ontario, Canada."))
        assertTrue("full HST (13%)" in prompt && "only GST (5%" in prompt)
    }

    @Test
    fun `Ontario's items prompt is still word for word the n8n one`() {
        val n8n = javaClass.getResource("/items-prompt-ontario.txt")!!.readText()
        assertEquals(n8n, itemsPrompt(TaxRegions.ONTARIO))
    }

    @Test
    fun `the fields prompt is still word for word the n8n one`() {
        assertEquals(javaClass.getResource("/fields-prompt.txt")!!.readText(), FIELDS_PROMPT)
    }

    @Test
    fun `other regions get their own rates in the items prompt`() {
        val bc = itemsPrompt(TaxRegions.byId("BC")!!)
        assertTrue("from British Columbia, Canada." in bc)
        assertTrue("full GST+PST (12%)" in bc && "only GST (5%, e.g. children's clothing, restaurant meals, bicycles)" in bc)
        assertTrue("\"P = PST 7%\"" in bc)
        val qc = itemsPrompt(TaxRegions.byId("QC")!!)
        assertTrue("full GST+QST (14.975%)" in qc && "\"P = QST 9.975%\"" in qc)
        val ab = itemsPrompt(TaxRegions.byId("AB")!!)
        assertTrue("\"yes\" if this line is taxed (GST 5%)" in ab)
        assertFalse("\"gst\" if" in ab)
        val custom = itemsPrompt(TaxRegions.custom(0.2, 0.0))
        assertTrue(custom.startsWith("This is a shopping receipt or invoice. List every"))
        assertFalse("Canad" in custom)
    }

    @Test
    fun `a named other region tells Gemini where the receipt is from, not that it's Canadian`() {
        val named = itemsPrompt(TaxRegions.custom("Washington, USA", 0.1025, 0.0))
        assertTrue("from Washington, USA." in named)
        assertFalse("Canad" in named)
    }

    @Test
    fun `without a reduced rate Gemini can't answer gst`() {
        val r = receiptItemsRequest("QUJD", "image/jpeg", TaxRegions.byId("AB")!!)
        val taxed = r.obj("generationConfig", "responseSchema", "properties", "items", "items", "properties", "taxed")
        assertEquals(listOf("yes", "no", "unknown"), taxed["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `fields are read from the JSON answer`() {
        val f = parseReceiptFields(answer("""{"merchant":"  Maple   Market ","date":"2026-11-30","category":"Groceries","amount":42.17,"isReturn":false,"currency":"CAD","paymentMethod":"Visa","description":"Weekly groceries"}""")).getOrThrow()
        assertEquals(ReceiptFields("Maple Market", "2026-11-30", 42.17, "Groceries", "Visa", "Weekly groceries", "CAD", false), f)
    }

    @Test
    fun `an amount given as text keeps its digits, and isReturn may be text`() {
        val f = parseReceiptFields(answer("""{"merchant":"Shoe Barn","amount":"${'$'}-25.00","isReturn":"TRUE","category":"Shopping","currency":"CAD","date":null}""")).getOrThrow()
        assertEquals(-25.0, f.amount)
        assertTrue(f.isReturn)
        assertNull(f.date)
        assertNull(f.description)
    }

    @Test
    fun `a missing or empty amount stays null, so the receipt counts as unreadable`() {
        val f = parseReceiptFields(answer("""{"merchant":"Cafe","amount":"","category":"Dining","isReturn":false,"currency":"CAD"}""")).getOrThrow()
        assertNull(f.amount)
        assertEquals(ReceiptOutcome.Unreadable, finishReceipt("app-1", f, java.time.LocalDate.of(2026, 11, 2), ""))
    }

    @Test
    fun `a cut-off or non-JSON answer is an error`() {
        assertEquals("Gemini stopped early (MAX_TOKENS); try again", parseReceiptFields(answer("{", "MAX_TOKENS")).exceptionOrNull()?.message)
        assertEquals("Gemini's answer wasn't valid JSON; try again", parseReceiptFields(answer("Merchant: Cafe")).exceptionOrNull()?.message)
    }

    // --- geminiFailure ---

    private fun error(code: Int, status: String, message: String, reason: String? = null) = buildJsonObject {
        put("error", buildJsonObject {
            put("code", code)
            put("message", message)
            put("status", status)
            if (reason != null) put("details", buildJsonArray { add(buildJsonObject { put("reason", reason) }) })
        })
    }.toString()

    @Test
    fun `a bad key needs the user`() {
        val f = geminiFailure(400, error(400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key.", "API_KEY_INVALID"))
        assertIs<GeminiFailure.Key>(f)
        assertTrue("API key not valid" in f.message)
        assertIs<GeminiFailure.Key>(geminiFailure(403, error(403, "PERMISSION_DENIED", "Method doesn't allow unregistered callers.")))
    }

    @Test
    fun `server errors are retried later`() {
        assertIs<GeminiFailure.Later>(geminiFailure(503, error(503, "UNAVAILABLE", "The model is overloaded.")))
        assertIs<GeminiFailure.Later>(geminiFailure(502, "<html>Bad Gateway</html>"))
    }

    private fun quotaError(quotaId: String?, value: String? = null, retryDelay: String? = null) = buildJsonObject {
        put("error", buildJsonObject {
            put("code", 429)
            put("message", "You exceeded your current quota.")
            put("status", "RESOURCE_EXHAUSTED")
            put("details", buildJsonArray {
                if (quotaId != null) add(buildJsonObject {
                    put("@type", "type.googleapis.com/google.rpc.QuotaFailure")
                    put("violations", buildJsonArray {
                        add(buildJsonObject {
                            put("quotaId", quotaId)
                            if (value != null) put("quotaValue", value)
                        })
                    })
                })
                if (retryDelay != null) add(buildJsonObject {
                    put("@type", "type.googleapis.com/google.rpc.RetryInfo")
                    put("retryDelay", retryDelay)
                })
            })
        })
    }.toString()

    @Test
    fun `a daily limit is told apart from a per-minute one`() {
        val daily = geminiFailure(429, quotaError("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "20", "37s"))
        assertIs<GeminiFailure.Quota>(daily)
        assertTrue(daily.daily)
        assertEquals(20L, daily.limit)
        assertEquals(java.time.Duration.ofSeconds(37), daily.retryAfter)
        val minute = geminiFailure(429, quotaError("GenerateRequestsPerMinutePerProjectPerModel-FreeTier", "5", "12.5s"))
        assertIs<GeminiFailure.Quota>(minute)
        assertFalse(minute.daily)
        assertEquals(java.time.Duration.ofMillis(12500), minute.retryAfter)
    }

    @Test
    fun `a 429 without details is a per-minute limit`() {
        val f = geminiFailure(429, error(429, "RESOURCE_EXHAUSTED", "Quota exceeded."))
        assertIs<GeminiFailure.Quota>(f)
        assertFalse(f.daily)
        assertNull(f.limit)
        assertNull(f.retryAfter)
    }

    @Test
    fun `a missing model waits for the user, a bad key still wins`() {
        assertIs<GeminiFailure.Model>(geminiFailure(404, error(404, "NOT_FOUND", "models/gemini-9 is not found for API version v1beta")))
        assertIs<GeminiFailure.Key>(geminiFailure(403, error(403, "PERMISSION_DENIED", "denied")))
    }

    private val modelList = """{"models":[
        {"name":"models/gemini-3.1-flash-lite","displayName":"Gemini 3.1 Flash-Lite","supportedGenerationMethods":["generateContent","countTokens"]},
        {"name":"models/gemini-3.5-flash","displayName":"Gemini 3.5 Flash","supportedGenerationMethods":["generateContent"]},
        {"name":"models/gemini-3.5-pro","displayName":"Gemini 3.5 Pro","supportedGenerationMethods":["generateContent"]},
        {"name":"models/gemini-3.5-flash-preview-tts","displayName":"TTS","supportedGenerationMethods":["generateContent"]},
        {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","supportedGenerationMethods":["generateContent"]},
        {"name":"models/gemini-embedding-flash","displayName":"Embed","supportedGenerationMethods":["embedContent"]},
        {"name":"models/gemini-3.6-flash-image","displayName":"Img","supportedGenerationMethods":["generateContent"]}
    ]}"""

    @Test
    fun `only Flash models that can generate are offered, newest first`() {
        assertEquals(
            listOf("gemini-3.5-flash", "gemini-3.1-flash-lite", "gemini-2.5-flash"),
            pickableModels(modelList).map { it.id },
        )
        assertEquals("Gemini 3.5 Flash", pickableModels(modelList).first().displayName)
        assertEquals(emptyList(), pickableModels("not json"))
    }

    @Test
    fun `model names are safe for a URL path`() {
        assertTrue(isGeminiModelName("gemini-3.5-flash"))
        assertFalse(isGeminiModelName("gemini-3.5-flash/../x"))
        assertFalse(isGeminiModelName("gpt-4"))
        assertFalse(isGeminiModelName("gemini-3.5-flash:generateContent?x"))
    }

    @Test
    fun `any other refusal is reported with Gemini's message`() {
        val f = geminiFailure(400, error(400, "INVALID_ARGUMENT", "Request payload size exceeds the limit."))
        assertIs<GeminiFailure.Refused>(f)
        assertEquals("Gemini refused the request (HTTP 400): Request payload size exceeds the limit.", f.message)
    }

    @Test
    fun `a foreign receipt gets the neutral items prompt, a home one the region's`() {
        fun prompt(r: JsonObject) = r["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString("\n")
        val on = TaxRegions.ONTARIO
        assertEquals(itemsPrompt(on), prompt(receiptItemsRequest("QUJD", "image/jpeg", on, "CAD", "CAD")))
        assertEquals(itemsPrompt(on), prompt(receiptItemsRequest("QUJD", "image/jpeg", on)))
        val foreign = prompt(receiptItemsRequest("QUJD", "image/jpeg", on, "JPY", "CAD"))
        assertEquals(foreignItemsPrompt("JPY"), foreign)
        assertTrue("JPY" in foreign)
        assertFalse("HST" in foreign || "Canadian" in foreign)
    }
}
