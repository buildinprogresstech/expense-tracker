package io.github.buildinprogresstech.expenses.core

import kotlin.math.round

/**
 * A sales-tax region. Receipt items are taxed at the full rate (HST, or GST plus the provincial tax), at the
 * reduced rate (GST only, e.g. children's clothing in Ontario), or not at all. In a GST-only region the two rates
 * are the same and there is no reduced choice. The stored answers keep the keys hst / gst / none ([Tax]).
 */
data class TaxRegion(
    val id: String,
    val name: String,
    /** Where receipts come from, for Gemini ("Ontario, Canada"); null for custom rates. */
    val place: String?,
    /** What the full rate is called: HST, GST+PST, GST+QST, GST, Tax. */
    val fullName: String,
    val fullRate: Double,
    val reducedName: String = "GST",
    val reducedRate: Double = 0.05,
    /** Items that usually get only the reduced rate, as a hint for Gemini. */
    val reducedExamples: String = "children's clothing, books",
    /** Canadian receipts: Gemini is told about their tax codes. False for the user's own "Other region". */
    val canadian: Boolean = true,
) {
    val hasReduced: Boolean get() = reducedRate > 0 && reducedRate != fullRate

    /** The answers a user can pick here: full, reduced (when it exists), none. */
    val choices: List<Tax> get() = if (hasReduced) listOf(Tax.HST, Tax.GST, Tax.NONE) else listOf(Tax.HST, Tax.NONE)

    fun rate(t: Tax): Double = when (t) {
        Tax.HST -> fullRate
        Tax.GST -> if (hasReduced) reducedRate else fullRate
        Tax.NONE -> 0.0
    }

    /** "HST", "GST", "no tax": the answer's short name. */
    fun shortName(t: Tax): String = when (t) {
        Tax.HST -> fullName
        Tax.GST -> if (hasReduced) reducedName else fullName
        Tax.NONE -> "no tax"
    }

    /** "HST 13%", "GST 5%", "No tax": the answer's chip label. */
    fun label(t: Tax): String = if (t == Tax.NONE) "No tax" else "${shortName(t)} ${percent(rate(t))}"

    /** "HST, GST or no tax", for the error asking the user to answer. */
    fun choiceList(): String {
        val names = choices.map { shortName(it) }
        return names.dropLast(1).joinToString(", ") + " or " + names.last()
    }

    companion object {
        /** A rate as people write it: 0.13 -> "13%", 0.14975 -> "14.975%". */
        fun percent(rate: Double): String {
            val p = round(rate * 100_000) / 1000.0
            return (if (p % 1.0 == 0.0) p.toLong().toString() else p.toString().trimEnd('0').trimEnd('.')) + "%"
        }
    }
}

/** Canada's provinces and territories (rates as of 2026) and custom rates. Ontario is the default. */
object TaxRegions {
    private const val ON_EXAMPLES = "children's clothing, diapers, car seats, books"
    private fun hst(id: String, name: String, rate: Double, examples: String = ON_EXAMPLES) =
        TaxRegion(id, name, "$name, Canada", "HST", rate, reducedExamples = examples)
    private fun pst(id: String, name: String, label: String, rate: Double, examples: String) =
        TaxRegion(id, name, "$name, Canada", label, rate, reducedExamples = examples)
    private fun gstOnly(id: String, name: String) = TaxRegion(id, name, "$name, Canada", "GST", 0.05)

    val ONTARIO = hst("ON", "Ontario", 0.13)

    val all: List<TaxRegion> = listOf(
        gstOnly("AB", "Alberta"),
        pst("BC", "British Columbia", "GST+PST", 0.12, "children's clothing, restaurant meals, bicycles"),
        pst("MB", "Manitoba", "GST+RST", 0.12, "children's clothing, books"),
        hst("NB", "New Brunswick", 0.15, "children's clothing, books"),
        hst("NL", "Newfoundland and Labrador", 0.15, "children's clothing, books"),
        gstOnly("NT", "Northwest Territories"),
        hst("NS", "Nova Scotia", 0.14, "children's clothing, diapers, books"),
        gstOnly("NU", "Nunavut"),
        ONTARIO,
        hst("PE", "Prince Edward Island", 0.15, "children's clothing, books"),
        pst("QC", "Quebec", "GST+QST", 0.14975, "books"),
        pst("SK", "Saskatchewan", "GST+PST", 0.11, "children's clothing, books"),
        gstOnly("YT", "Yukon"),
    )

    fun byId(id: String?): TaxRegion? = all.firstOrNull { it.id == id }

    /**
     * "Other region": a name (optional) and the rates the user types in, for anywhere else. reduced = 0 means there
     * is no reduced rate. With a name, Gemini is told where the receipt is from; without, it isn't.
     */
    fun custom(name: String, fullRate: Double, reducedRate: Double): TaxRegion {
        val place = name.clean().takeIf { it.isNotEmpty() }
        return TaxRegion(
            CUSTOM, place ?: OTHER_NAME, place, "Tax", fullRate, reducedName = "Reduced", reducedRate = reducedRate,
            reducedExamples = "", canadian = false,
        )
    }

    fun custom(fullRate: Double, reducedRate: Double) = custom("", fullRate, reducedRate)

    const val CUSTOM = "custom"
    const val OTHER_NAME = "Other region"
    const val MAX_NAME = 60
}

/** The user's settings. Stored as text in the database's meta table ([toMeta] / [settingsFromMeta]). */
data class AppSettings(
    val regionId: String = TaxRegions.ONTARIO.id,
    val customFullRate: Double = 0.13,
    val customReducedRate: Double = 0.05,
    val currency: String = "CAD",
    /** Receipt photos older than this are deleted by the clean-up; 0 = never. */
    val photoDays: Int = DEFAULT_PHOTO_DAYS,
    /** The clean-up runs by itself once a day (otherwise only from the button in Settings). */
    val autoPhotoCleanup: Boolean = false,
    /** What the user calls their "Other region" ("Washington, USA"); empty = no name. */
    val customRegionName: String = "",
    /** Fetch exchange rates for foreign expenses automatically (sends only currency codes and dates). */
    val fxAuto: Boolean = true,
    /** Rates the user typed: 1 unit of the key currency = value units of [currency]. Used before fetching. */
    val fxManual: Map<String, Double> = emptyMap(),
    /** The Gemini model that reads receipt fields and line items. */
    val geminiModel: String = GeminiModels.DEFAULT,
) {
    val region: TaxRegion
        get() = if (regionId == TaxRegions.CUSTOM) TaxRegions.custom(customRegionName, customFullRate, customReducedRate)
        else TaxRegions.byId(regionId) ?: TaxRegions.ONTARIO

    fun toMeta(): Map<String, String> = mapOf(
        KEY_REGION to regionId,
        KEY_FULL to customFullRate.toString(),
        KEY_REDUCED to customReducedRate.toString(),
        KEY_CURRENCY to currency,
        KEY_PHOTO_DAYS to photoDays.toString(),
        KEY_AUTO_CLEANUP to autoPhotoCleanup.toString(),
        KEY_CUSTOM_NAME to customRegionName,
        KEY_FX_AUTO to fxAuto.toString(),
        KEY_GEMINI_MODEL to geminiModel,
    ) + fxManual.mapKeys { (code, _) -> KEY_FX_MANUAL + code }.mapValues { (_, rate) -> rate.toString() }

    companion object {
        const val KEY_FX_AUTO = "setting.fx.auto"
        const val KEY_GEMINI_MODEL = "setting.geminiModel"
        /** Followed by the currency code. */
        const val KEY_FX_MANUAL = "setting.fx.manual."
        const val KEY_CUSTOM_NAME = "setting.customRegionName"
        const val KEY_REGION = "setting.taxRegion"
        const val KEY_FULL = "setting.customFullRate"
        const val KEY_REDUCED = "setting.customReducedRate"
        const val KEY_CURRENCY = "setting.currency"
        const val KEY_PHOTO_DAYS = "setting.photoDays"
        const val KEY_AUTO_CLEANUP = "setting.autoPhotoCleanup"
    }
}

/** Reads settings back; anything missing or unreadable keeps its default. */
fun settingsFromMeta(meta: Map<String, String>): AppSettings {
    val d = AppSettings()
    fun rate(k: String, default: Double) = meta[k]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..MAX_RATE } ?: default
    val region = meta[AppSettings.KEY_REGION]?.takeIf { it == TaxRegions.CUSTOM || TaxRegions.byId(it) != null } ?: d.regionId
    val currency = meta[AppSettings.KEY_CURRENCY]?.takeIf { CURRENCY_CODE.matches(it) } ?: d.currency
    val days = meta[AppSettings.KEY_PHOTO_DAYS]?.toIntOrNull()?.takeIf { it in 0..MAX_PHOTO_DAYS } ?: d.photoDays
    val auto = meta[AppSettings.KEY_AUTO_CLEANUP]?.toBooleanStrictOrNull() ?: d.autoPhotoCleanup
    val name = meta[AppSettings.KEY_CUSTOM_NAME].clean().take(TaxRegions.MAX_NAME).trim()
    val fxAuto = meta[AppSettings.KEY_FX_AUTO]?.toBooleanStrictOrNull() ?: d.fxAuto
    val fxManual = meta.mapNotNull { (k, v) ->
        val code = k.removePrefix(AppSettings.KEY_FX_MANUAL)
        val rate = v.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= MAX_FX_RATE }
        if (k.startsWith(AppSettings.KEY_FX_MANUAL) && CURRENCY_CODE.matches(code) && rate != null) code to rate else null
    }.toMap()
    val model = meta[AppSettings.KEY_GEMINI_MODEL]?.takeIf { isGeminiModelName(it) }?.let { GeminiModels.REPLACED[it] ?: it } ?: d.geminiModel
    return AppSettings(
        region, rate(AppSettings.KEY_FULL, d.customFullRate), rate(AppSettings.KEY_REDUCED, d.customReducedRate), currency,
        photoDays = days, autoPhotoCleanup = auto, customRegionName = name, fxAuto = fxAuto, fxManual = fxManual,
        geminiModel = model,
    )
}

private const val MAX_RATE = 0.5
private const val MAX_FX_RATE = 1e9
private val CURRENCY_CODE = Regex("^[A-Z]{3}$")

/** Checks settings before they're saved; empty = fine. The currency is upper-cased first ([normalized]). */
fun validateSettings(s: AppSettings): List<String> {
    val errors = mutableListOf<String>()
    if (!CURRENCY_CODE.matches(s.currency)) errors += "Currency must be a 3-letter code, like CAD or USD"
    if (s.regionId != TaxRegions.CUSTOM && TaxRegions.byId(s.regionId) == null) errors += "Unknown tax region"
    if (!isGeminiModelName(s.geminiModel)) errors += "That isn't a Gemini model name"
    if (s.photoDays !in 0..MAX_PHOTO_DAYS) errors += "Photos can be kept for at most $MAX_PHOTO_DAYS days"
    for ((code, rate) in s.fxManual) {
        if (!CURRENCY_CODE.matches(code)) errors += "$code isn't a 3-letter currency code"
        else if (code == s.currency) errors += "No exchange rate is needed for $code, it is your own currency"
        if (!rate.isFinite() || rate <= 0 || rate > MAX_FX_RATE) errors += "The $code exchange rate must be more than 0"
    }
    if (s.regionId == TaxRegions.CUSTOM) {
        if (s.customRegionName.clean().length > TaxRegions.MAX_NAME) errors += "The region name can be at most ${TaxRegions.MAX_NAME} characters"
        if (s.customFullRate !in 0.0..MAX_RATE) errors += "The tax rate must be between 0 and 50 %"
        if (s.customReducedRate !in 0.0..MAX_RATE) errors += "The reduced rate must be between 0 and 50 %"
        else if (s.customReducedRate > s.customFullRate) errors += "The reduced rate can't be more than the full rate"
    }
    return errors
}

fun AppSettings.normalized(): AppSettings = copy(
    currency = currency.clean().uppercase(),
    customRegionName = customRegionName.clean(),
    fxManual = (fxManual.mapKeys { (code, _) -> code.clean().uppercase() } - currency.clean().uppercase()),
)

/** A change to the category list. */
sealed interface CategoryEdit {
    data class Add(val name: String) : CategoryEdit
    data class Remove(val name: String) : CategoryEdit
    /** Moves a category one place up (-1) or down (+1). */
    data class Move(val name: String, val by: Int) : CategoryEdit
}

const val MAX_CATEGORIES = 30
const val MAX_CATEGORY_LENGTH = 40

/** Receipts whose category isn't on the list land here, so it can't be removed. */
const val FALLBACK_CATEGORY = "Other"

/**
 * Applies one change to the category list. Expenses keep whatever category they have: removing a category only
 * takes it off the list (and out of the choices), it never changes stored rows.
 */
fun editCategories(current: List<String>, edit: CategoryEdit): Result<List<String>> = runCatching {
    fun index(name: String) = current.indexOfFirst { it.equals(name.clean(), ignoreCase = true) }
    when (edit) {
        is CategoryEdit.Add -> {
            val name = edit.name.clean()
            require(name.isNotEmpty()) { "Type a name for the category" }
            require(name.length <= MAX_CATEGORY_LENGTH) { "Category names can be at most $MAX_CATEGORY_LENGTH characters" }
            require(!name.contains(Expense.SPLIT_SEPARATOR)) { "Category names can't contain ${Expense.SPLIT_SEPARATOR}" }
            require(categorySlug(name).isNotEmpty()) { "Category names need at least one letter or digit" }
            require(index(name) < 0) { "$name is already a category" }
            require(current.size < MAX_CATEGORIES) { "At most $MAX_CATEGORIES categories" }
            // Kept above Other, which stays last.
            val other = index(FALLBACK_CATEGORY)
            if (other >= 0 && other == current.lastIndex) current.dropLast(1) + name + current.last() else current + name
        }
        is CategoryEdit.Remove -> {
            val i = index(edit.name)
            require(i >= 0) { "${edit.name} isn't a category" }
            require(!current[i].equals(FALLBACK_CATEGORY, ignoreCase = true)) { "$FALLBACK_CATEGORY can't be removed: receipts that fit nothing else go there" }
            current.filterIndexed { j, _ -> j != i }
        }
        is CategoryEdit.Move -> {
            val i = index(edit.name)
            require(i >= 0) { "${edit.name} isn't a category" }
            val j = (i + edit.by).coerceIn(0, current.lastIndex)
            current.toMutableList().apply { add(j, removeAt(i)) }
        }
    }
}
