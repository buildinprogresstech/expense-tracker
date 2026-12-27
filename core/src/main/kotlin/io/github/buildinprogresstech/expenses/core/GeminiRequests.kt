package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One model reads both the receipt fields and the line items; the user can pick another in Settings. */
object GeminiModels {
    const val DEFAULT = "gemini-3.5-flash-lite"

    /** Models Google retires: a saved choice of one of these becomes [DEFAULT] when settings are read (ADR 0016). */
    val REPLACED: Map<String, String> = mapOf("gemini-3.5-flash" to DEFAULT)
}

// The boundaries keep a longer token (a hash, a password) from yielding a 39-character slice that looks like a key.
private val KEY_TOKEN = Regex("(?<![0-9A-Za-z_-])AIza[0-9A-Za-z_-]{35}(?![0-9A-Za-z_-])")
private val KEY_LIKE = Regex("[A-Za-z0-9_-]{30,100}")

/** What [pastedKey] found: a key shaped like Google's, or only some key-like text (in case Google changes the format). */
sealed interface PastedKey {
    val text: String

    /** `AIza…`, 39 characters: safe to check and save without asking. */
    data class Gemini(override val text: String) : PastedKey

    /** A single key-like token without the `AIza` start: fill it in, but let the user confirm it. */
    data class Maybe(override val text: String) : PastedKey
}

/** The key in text pasted from the clipboard: the first `AIza…` key, else a lone key-like token, else null. */
fun pastedKey(text: String): PastedKey? {
    KEY_TOKEN.find(text)?.let { return PastedKey.Gemini(it.value) }
    val bare = text.trim { it.isWhitespace() || it == '"' || it == '\'' || it == '`' }
    return bare.takeIf { KEY_LIKE.matches(it) }?.let { PastedKey.Maybe(it) }
}

/** [pastedKey]'s text, for callers that don't care how sure it is. */
fun keyFromPasted(text: String): String? = pastedKey(text)?.text

private val MODEL_NAME = Regex("^gemini-[a-z0-9.\\-]{1,60}$")

/** A model name is safe to put in the request URL path. */
fun isGeminiModelName(name: String): Boolean = MODEL_NAME.matches(name)

/** A model the user can pick: [id] goes in the URL, [displayName] is what Google calls it. */
data class GeminiModelInfo(val id: String, val displayName: String)

private val NOT_FOR_RECEIPTS = listOf("-tts", "-image", "-live", "embedding", "-audio", "-robotics", "-computer-use", "-customtools")

/**
 * Reads a `models.list` answer into the Flash models that can generateContent, newest version first.
 * Pro models are left out on purpose: much more expensive, no gain for receipts.
 */
fun pickableModels(listJson: String): List<GeminiModelInfo> {
    val models = runCatching { lenient.parseToJsonElement(listJson).jsonObject["models"] as? JsonArray }.getOrNull().orEmpty()
    return models.mapNotNull { m ->
        val o = m as? JsonObject ?: return@mapNotNull null
        val id = (o["name"] as? JsonPrimitive)?.contentOrNull?.removePrefix("models/") ?: return@mapNotNull null
        val methods = (o["supportedGenerationMethods"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val display = (o["displayName"] as? JsonPrimitive)?.contentOrNull?.clean().orEmpty().ifEmpty { id }
        if ("generateContent" !in methods || !isGeminiModelName(id) || "flash" !in id) return@mapNotNull null
        if (NOT_FOR_RECEIPTS.any { it in id }) return@mapNotNull null
        GeminiModelInfo(id, display)
    }.distinctBy { it.id }.sortedWith(compareByDescending<GeminiModelInfo> { versionOf(it.id) }.thenBy { it.id })
}

/** The first number in "gemini-3.5-flash" (3.5) as a sortable value; 0 when there is none. */
private fun versionOf(id: String): Double =
    Regex("""\d+(\.\d+)?""").find(id)?.value?.toDoubleOrNull() ?: 0.0

private val lenient = Json { ignoreUnknownKeys = true }

/**
 * The receipt-reading prompt, from the n8n Ingest's Analyze Receipt Image node (word for word). n8n then ran a
 * second model call (Information Extractor) over that text; here one call answers in JSON directly, with the
 * extractor's field descriptions as the schema's descriptions.
 */
internal const val FIELDS_PROMPT =
    "Read this receipt or invoice image literally and thoroughly. State the merchant/store name, the transaction date, " +
        "every line item with its price, the total amount, the currency, and the payment method if visible. Do not summarize " +
        "or skip numbers. State clearly whether this is a normal purchase or a return/refund receipt (look for words like " +
        "RETURN, REFUND, CREDIT, \"amount refunded\", or a negative total); for a return, state the total refunded. For the " +
        "currency: only state a specific currency code (e.g. USD, CAD, EUR) if it is explicitly printed as text or an " +
        "unambiguous symbol (e.g. US$, C$, €, £) on the receipt. If you only see a plain \"$\" with no qualifying text or " +
        "symbol, say the currency is not specified on the receipt — do not assume USD or any other currency. For the total " +
        "of a purchase: report the full total including taxes, BEFORE any gift card, store credit, promo balance or rewards " +
        "points are applied, and label it \"Total (before gift cards)\". Gift cards and store credit are payment methods, not " +
        "discounts: list each payment method with the amount it covered (e.g. \"Gift card: 21.21, Visa: 14.20\"). Real " +
        "discounts and coupons that lower the price (e.g. free shipping, promo codes, instant savings) are part of the price, " +
        "so do subtract those. Paying with a gift card or store credit does NOT make a receipt a return.\n\n" +
        "Answer with the fields of the JSON schema."

private const val HOME_IMPROVEMENT_HINT =
    "Use Home Improvement for renovation, repair and maintenance of the home: building materials, lumber, paint, " +
        "hardware, tools, plumbing/electrical parts, fixtures, flooring, appliances, garden/yard supplies, contractor or " +
        "trades invoices (e.g. most Home Depot, Lowe's, RONA purchases), and home networking upgrades: routers, gateways, " +
        "Wi-Fi access points and mesh systems, network switches, modems, network cabling (Ethernet/patch cables, keystones, " +
        "patch panels), PoE injectors, network racks and similar networking equipment. Use Shopping for general household " +
        "goods, clothing and other electronics (phones, computers, TVs, headphones, etc.). "

/** The category field's description: the user's categories, with the old backend's Home Improvement guidance when that category exists. */
internal fun categoryDescription(categories: List<String>, hints: Map<String, String> = emptyMap()): String {
    val hint = if (categories.any { it.equals("Home Improvement", ignoreCase = true) }) HOME_IMPROVEMENT_HINT else ""
    val own = categories.mapNotNull { c -> hints[c]?.trim()?.takeIf { it.isNotEmpty() }?.let { "$c: ${it.trimEnd('.')}. " } }.joinToString("")
    return "Best-fit expense category: " + categories.joinToString(", ") + ". " + own + hint +
        "For a return or refund, use the category the returned items would have had when bought."
}

private fun prop(type: String, description: String? = null, nullable: Boolean = false, enum: List<String>? = null) = buildJsonObject {
    put("type", type)
    if (description != null) put("description", description)
    if (nullable) put("nullable", true)
    if (enum != null) putJsonArray("enum") { enum.forEach { add(JsonPrimitive(it)) } }
}

private fun strings(vararg s: String) = buildJsonArray { s.forEach { add(JsonPrimitive(it)) } }

private fun request(mime: String, base64: String, prompt: String, schema: JsonObject, maxTokens: Int, thinkingBudget: Int?) = buildJsonObject {
    putJsonArray("contents") {
        add(buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                add(buildJsonObject { putJsonObject("inline_data") { put("mime_type", mime); put("data", base64) } })
                add(buildJsonObject { put("text", prompt) })
            }
        })
    }
    putJsonObject("generationConfig") {
        put("temperature", 0)
        put("maxOutputTokens", maxTokens)
        // Thinking tokens count against maxOutputTokens, so they are capped.
        if (thinkingBudget != null) putJsonObject("thinkingConfig") { put("thinkingBudget", thinkingBudget) }
        put("responseMimeType", "application/json")
        put("responseSchema", schema)
    }
}

/** A receipt's type as Gemini takes it: an image type or PDF, anything else is sent as JPEG. */
fun receiptMime(mime: String?): String {
    val m = mime.orEmpty().substringBefore(';').trim().lowercase()
    return if (m.startsWith("image/") || m == "application/pdf") m else "image/jpeg"
}

/** True for zone ids like "Asia/Tokyo"; false for "UTC", "GMT", "Etc/GMT+5" and plain offsets, which name no region. */
internal fun namesAPlace(zone: String): Boolean {
    val z = zone.trim()
    return z.matches(Regex("[A-Za-z_]+(/[A-Za-z_\\-]+)+")) && !z.startsWith("Etc/") && !z.startsWith("UTC") && !z.startsWith("GMT")
}

/**
 * The generateContent body that reads a receipt's fields (merchant, date, category, amount, return, currency,
 * payment, description). [categories] are the user's; [defaultCurrency] is used when none is printed.
 */
fun receiptFieldsRequest(base64: String, mime: String, categories: List<String>, defaultCurrency: String, timeZone: String? = null, hints: Map<String, String> = emptyMap()): JsonObject {
    // Where the phone is gives a hint for receipts that show no currency; the receipt itself still wins.
    val zoneHint = timeZone?.takeIf { namesAPlace(it) }?.let { " The phone's time zone is $it. A currency printed on the receipt always wins. If none is printed, or only a symbol several currencies share (such as a plain \$), use the currency of that time zone's region when it uses that symbol; otherwise use $defaultCurrency." } ?: ""
    val schema = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            put("date", prop("STRING", "Transaction date in YYYY-MM-DD format, exactly as shown on the receipt. If no date is visible anywhere on the receipt, leave this field empty — do not guess a date. Always write the year in the Gregorian calendar: convert a Buddhist-era (25xx) or other non-Gregorian year.", nullable = true))
            put("merchant", prop("STRING", "Name of the store, restaurant, or vendor"))
            put("category", prop("STRING", categoryDescription(categories, hints), enum = categories))
            put("amount", prop("NUMBER", "Total amount paid, as a plain positive number with no currency symbol. Use the full total including taxes BEFORE any gift card, store credit or rewards points were applied (those are payment methods, not discounts), e.g. if the total was 35.41 and a gift card covered 21.21, amount is 35.41, not 14.20. For a return or refund, the total refunded, also as a positive number."))
            put("isReturn", prop("BOOLEAN", "true if this is a return or refund receipt (money given back to the customer, e.g. RETURN/REFUND printed, or a negative total); false for a normal purchase. Paying for a purchase with a gift card or store credit is still a normal purchase (false)."))
            put("currency", prop("STRING", "Default to $defaultCurrency. Only use a different 3-letter currency code (e.g. USD, EUR, GBP) if the receipt explicitly states or clearly shows a different currency.$zoneHint"))
            put("paymentMethod", prop("STRING", "Payment method used, e.g. Cash, Visa, Mastercard, Debit Card. If a gift card or store credit covered part of it, give the split, e.g. \"Gift card \$21.21 + Visa \$14.20\". Use \"Unknown\" if not shown."))
            put("description", prop("STRING", "Short one-line summary of what was purchased (or, for a return, what was returned)"))
        }
        put("required", strings("merchant", "category", "amount", "isReturn", "currency"))
        put("propertyOrdering", strings("merchant", "date", "category", "amount", "isReturn", "currency", "paymentMethod", "description"))
    }
    return request(receiptMime(mime), base64, FIELDS_PROMPT, schema, maxTokens = 4096, thinkingBudget = null)
}

/**
 * The item-reading prompt from the n8n Build Gemini Request node, with the region's rates and names filled in.
 * For Ontario it is word for word the n8n prompt.
 */
internal fun itemsPrompt(region: TaxRegion): String {
    val full = TaxRegion.percent(region.fullRate)
    val reduced = TaxRegion.percent(region.reducedRate)
    val from = region.place?.let { "This is a shopping receipt or invoice from $it." } ?: "This is a shopping receipt or invoice."
    val legend = if (region.canadian) "Canadian receipts mark taxable lines with a code such as H, HST, T, G, P, a letter or a star, usually explained near the bottom"
    else "Receipts often mark taxable lines with a code such as T, a letter or a star, usually explained near the bottom"
    val example = when {
        region.fullName == "HST" -> "(e.g. \"H = HST $full\", \"G = GST $reduced\")"
        region.hasReduced -> "(e.g. \"G = GST $reduced\", \"P = ${region.fullName.substringAfter('+')} ${TaxRegion.percent(region.fullRate - region.reducedRate)}\")"
        else -> "(e.g. \"T = ${region.fullName} $full\")"
    }
    val answers = if (region.hasReduced) {
        val eg = if (region.reducedExamples.isNotEmpty()) ", e.g. ${region.reducedExamples}" else ""
        "\"yes\" if this line gets full ${region.fullName} ($full), \"gst\" if it gets only ${region.reducedName} ($reduced$eg), "
    } else {
        "\"yes\" if this line is taxed (${region.fullName} $full), "
    }
    return listOf(
        "$from List every purchased line item.",
        "Rules:",
        "- name: the item as a person would say it. Expand obvious till abbreviations (e.g. \"ORG BNNA\" -> \"Organic bananas\") and keep the brand when shown. Never invent items.",
        "- price: the final amount charged for that line (quantity x unit price), as a plain number. If a discount, coupon, \"instant savings\" or \"TPD\" line applies to the item right above it, subtract it from that item instead of listing it separately.",
        "- Deposits, environmental/eco fees and bag charges are their own items. A discount for the whole receipt is its own item with a negative price.",
        "- Do NOT list subtotal, tax, total, payment, change, points, balance or savings-summary lines as items.",
        "- taxed: $legend $example. Use that legend. " + answers +
            "\"no\" if the receipt shows such markers and this line has none (or is marked zero-rated/exempt), \"unknown\" if the receipt shows no per-line tax markers at all, or a marker you can't match to a rate.",
        "- taxMarkersShown: true if the receipt prints per-line tax markers.",
        "- subtotal: the amount before tax; tax: the sum of all sales-tax lines (HST, GST, PST, QST); total: the full total including tax, before any gift card or store credit payment. Use null when a value is not printed.",
        "- merchant: the store name.",
    ).joinToString("\n")
}

/**
 * The item-reading prompt for a receipt in another currency: no home-region tax legend (the split there is by share
 * of the paid total, see [computeShareSplit]), so only names, prices and the printed totals are asked for.
 */
internal fun foreignItemsPrompt(currency: String): String = listOf(
    "This is a shopping receipt or invoice, printed in $currency or in the local language. List every purchased line item.",
    "Rules:",
    "- name: the item as a person would say it, in English. Translate or romanise names in another language and keep the brand when shown. Never invent items.",
    "- price: the final amount charged for that line (quantity x unit price), as a plain number in the receipt's own currency with no currency symbol. If a discount, coupon or savings line applies to the item right above it, subtract it from that item instead of listing it separately.",
    "- Deposits, service charges and bag charges are their own items. A discount for the whole receipt is its own item with a negative price.",
    "- Do NOT list subtotal, tax, total, payment, change, points, balance or savings-summary lines as items.",
    "- taxed: always \"unknown\".",
    "- taxMarkersShown: false.",
    "- subtotal: the amount before tax; tax: the sum of all tax lines; total: the full total including tax, before any gift card or store credit payment. Use null when a value is not printed.",
    "- merchant: the store name.",
).joinToString("\n")

/**
 * The generateContent body that reads a receipt's line items (parsed by [parseReadItems]). A receipt in a currency
 * other than [home] uses [foreignItemsPrompt] instead of the region's tax prompt.
 */
fun receiptItemsRequest(base64: String, mime: String, region: TaxRegion, currency: String? = null, home: String? = null): JsonObject {
    val foreign = currency != null && home != null && !currency.equals(home, ignoreCase = true)
    val item = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            put("name", prop("STRING"))
            put("price", prop("NUMBER"))
            put("taxed", prop("STRING", enum = if (region.hasReduced) listOf("yes", "gst", "no", "unknown") else listOf("yes", "no", "unknown")))
        }
        put("required", strings("name", "price", "taxed"))
        put("propertyOrdering", strings("name", "price", "taxed"))
    }
    val schema = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            put("merchant", prop("STRING"))
            put("taxMarkersShown", prop("BOOLEAN"))
            put("items", buildJsonObject { put("type", "ARRAY"); put("items", item) })
            put("subtotal", prop("NUMBER", nullable = true))
            put("tax", prop("NUMBER", nullable = true))
            put("total", prop("NUMBER", nullable = true))
        }
        put("required", strings("merchant", "taxMarkersShown", "items", "subtotal", "tax", "total"))
        put("propertyOrdering", strings("merchant", "taxMarkersShown", "items", "subtotal", "tax", "total"))
    }
    return request(receiptMime(mime), base64, if (foreign) foreignItemsPrompt(currency!!) else itemsPrompt(region), schema, maxTokens = 12000, thinkingBudget = 1024)
}

/**
 * Parses the fields answer into [ReceiptFields] (checked afterwards by [finishReceipt]). Like the n8n Check Receipt
 * Date node, an amount given as text keeps only its digits, sign and point, and isReturn accepts "true".
 */
fun parseReceiptFields(responseJson: String): Result<ReceiptFields> = geminiText(responseJson).mapCatching { text ->
    val o = try {
        lenient.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        error("Gemini's answer wasn't valid JSON; try again")
    }
    fun s(k: String): String? = (o[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.clean()?.ifEmpty { null }
    val amountText = s("amount")?.replace(Regex("[^0-9.-]"), "").orEmpty()
    val ret = (o["isReturn"] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.trim()?.equals("true", ignoreCase = true) } ?: false
    ReceiptFields(
        merchant = s("merchant"),
        date = s("date"),
        amount = amountText.toDoubleOrNull()?.takeIf { it.isFinite() },
        category = s("category"),
        paymentMethod = s("paymentMethod"),
        description = s("description"),
        currency = s("currency"),
        isReturn = ret,
    )
}

/** Why a Gemini call failed, so the caller knows whether to ask for a new key, wait, or give up. */
sealed interface GeminiFailure {
    val message: String

    /** The key is missing, wrong or not allowed to use the API: the user has to fix it in Settings. */
    data class Key(override val message: String) : GeminiFailure

    /** A server error or overload: try again later. */
    data class Later(override val message: String) : GeminiFailure

    /**
     * The chosen model doesn't exist (any more): the user has to pick another in Settings. Receipts wait, like for a bad key.
     */
    data class Model(override val message: String) : GeminiFailure

    /**
     * A rate limit or quota (HTTP 429). [daily]: the per-day limit, which only resets at midnight Pacific time.
     * [retryAfter]: what Google said to wait, if it did. [limit]: the limit's value Google reported, e.g. 20.
     */
    data class Quota(
        override val message: String,
        val retryAfter: java.time.Duration? = null,
        val daily: Boolean = false,
        val limit: Long? = null,
    ) : GeminiFailure

    /** The request itself was refused (e.g. the file is too big or not a receipt Gemini can open). */
    data class Refused(override val message: String) : GeminiFailure
}

/** A 429: the details say which limit (a quotaId with "PerDay" is the daily one), what it is, and how long to wait. */
private fun quotaFailure(err: JsonObject?): GeminiFailure.Quota {
    val details = (err?.get("details") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val violations = details
        .filter { (it["@type"] as? JsonPrimitive)?.contentOrNull?.endsWith("QuotaFailure") == true }
        .flatMap { (it["violations"] as? JsonArray).orEmpty() }
        .mapNotNull { it as? JsonObject }
    val daily = violations.any { (it["quotaId"] as? JsonPrimitive)?.contentOrNull?.contains("PerDay") == true }
    val limit = violations.firstNotNullOfOrNull { (it["quotaValue"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }
    val retry = details
        .firstNotNullOfOrNull { (it["retryDelay"] as? JsonPrimitive)?.contentOrNull }
        ?.removeSuffix("s")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
        ?.let { java.time.Duration.ofMillis((it * 1000).toLong()) }
    val text = if (daily) "Gemini's daily limit for this model was reached" else "Gemini's per-minute limit was reached; will retry"
    return GeminiFailure.Quota(text, retry, daily, limit)
}

/** Classifies a non-200 generateContent answer from its HTTP code and error body ({"error":{code,message,status,details}}). */
fun geminiFailure(code: Int, body: String): GeminiFailure {
    val err = runCatching { lenient.parseToJsonElement(body).jsonObject["error"]?.jsonObject }.getOrNull()
    val message = (err?.get("message") as? JsonPrimitive)?.contentOrNull?.clean().orEmpty().take(200)
    val status = (err?.get("status") as? JsonPrimitive)?.contentOrNull.orEmpty()
    val reasons = (err?.get("details") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonObject)?.get("reason") as? JsonPrimitive }
        .mapNotNull { it.contentOrNull }
    val keyProblem = "API_KEY_INVALID" in reasons || "API_KEY_SERVICE_BLOCKED" in reasons ||
        (code == 400 && message.contains("API key", ignoreCase = true)) || code == 401 || code == 403 ||
        status == "UNAUTHENTICATED" || status == "PERMISSION_DENIED"
    return when {
        keyProblem -> GeminiFailure.Key("Gemini rejected the API key" + if (message.isNotEmpty()) ": $message" else "")
        code == 429 || status == "RESOURCE_EXHAUSTED" -> quotaFailure(err)
        code >= 500 || code == 408 -> GeminiFailure.Later("Gemini is unavailable (HTTP $code); will retry")
        code == 404 || status == "NOT_FOUND" ->
            GeminiFailure.Model("The Gemini model isn't available: choose another in Settings" + if (message.isNotEmpty()) " ($message)" else "")
        else -> GeminiFailure.Refused("Gemini refused the request (HTTP $code)" + if (message.isNotEmpty()) ": $message" else "")
    }
}
