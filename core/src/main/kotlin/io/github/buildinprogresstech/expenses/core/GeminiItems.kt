package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

private val lenient = Json { ignoreUnknownKeys = true }

/**
 * The text of a Gemini generateContent response. Newer models split one answer across several parts
 * (some only carry a thoughtSignature), so every text part that isn't a thought is joined.
 * Fails when the answer was cut off (finishReason other than STOP).
 */
fun geminiText(responseJson: String): Result<String> = runCatching {
    val root = lenient.parseToJsonElement(responseJson).jsonObject
    val cand = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        ?: error("Gemini returned no answer")
    val finish = cand.str("finishReason")
    if (finish.isNotEmpty() && finish != "STOP") error("Gemini stopped early ($finish); try again")
    val parts = ((cand["content"] as? JsonObject)?.get("parts") as? JsonArray).orEmpty()
    parts.mapNotNull { it as? JsonObject }
        .filter { (it["thought"] as? JsonPrimitive)?.booleanOrNull != true }
        .mapNotNull { (it["text"] as? JsonPrimitive)?.contentOrNull }
        .joinToString("")
}

/** Line items read from a receipt; every item starts in the receipt's own category (no split). */
data class ReadItems(
    val items: List<SplitItem>,
    val subtotal: Double?,
    val tax: Double?,
    val total: Double?,
)

/**
 * Parses the item-reading answer: {"items":[{"name","price","taxed":"yes|gst|no|unknown"}],"subtotal","tax","total"}.
 * taxed yes = HST, gst = GST only, no = none, anything else = unknown (the user is asked).
 * When the receipt printed $0 tax, unknown means none. Items without a name or a price are dropped.
 *
 * Ported from the n8n Parse Items node.
 */
fun parseReadItems(responseJson: String, baseCategory: String): Result<ReadItems> = geminiText(responseJson).mapCatching { text ->
    val o = try {
        lenient.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        error("Gemini's answer wasn't valid JSON; try again")
    }
    val tax = o.num("tax")
    val items = (o["items"] as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }
        .mapNotNull { it ->
            val name = it.str("name").take(80)
            val price = it.num("price")
            if (name.isEmpty() || price == null || price == 0.0) return@mapNotNull null
            val read = when (it.str("taxed").lowercase()) {
                "yes" -> Tax.HST
                "gst" -> Tax.GST
                "no" -> Tax.NONE
                else -> null
            }
            SplitItem(name = name, price = price, tax = read ?: if (tax == 0.0) Tax.NONE else null, category = baseCategory)
        }
        .take(MAX_ITEMS)
    if (items.isEmpty()) error("No line items could be read from this receipt")
    ReadItems(items, o.num("subtotal"), tax, o.num("total"))
}

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.clean()

private fun JsonObject.num(key: String): Double? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p.contentOrNull.isNullOrBlank()) return null
    return p.doubleOrNull?.takeIf { it.isFinite() }?.let { r2(it) }
}
