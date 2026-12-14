package io.github.buildinprogresstech.expenses.core

/** The emojis a category can show: a curated grid, so every pick renders everywhere and is checked by exact match. */
val CATEGORY_EMOJIS: List<String> = listOf(
    "🛒", "🍽️", "🚗", "💡", "🛍️", "🔨", "✈️", "💊", "🎬", "🧾",
    "👶", "🍼", "🧸", "🐶", "🐱", "🎁", "🏋️", "🎓", "📚", "💼",
    "🏠", "🧹", "👕", "💇", "💄", "🦷", "👓", "🏥", "⛽", "🅿️",
    "🚌", "🚕", "🚲", "📱", "💻", "🎮", "🎵", "🎟️", "🍺", "☕",
    "🍕", "🧒", "🏫", "💸", "🏦", "📦", "🛠️", "🌱", "🐾", "⚽",
    "🏖️", "🏨", "🎄", "💍", "⛪", "🩺", "🧴", "🔌", "📺",
).distinct()

const val FALLBACK_CATEGORY_EMOJI = "🧾"

/** Longest hint for Gemini a category can have. */
const val MAX_CATEGORY_HINT_LENGTH = 120

private val BUILT_IN_EMOJIS = mapOf(
    "groceries" to "🛒", "dining" to "🍽️", "transport" to "🚗", "utilities" to "💡", "shopping" to "🛍️",
    "home improvement" to "🔨", "travel" to "✈️", "health" to "💊", "entertainment" to "🎬",
)

/** The emoji a category shows when the user hasn't picked one: the built-in one for the default names, else 🧾. */
fun defaultCategoryEmoji(name: String): String = BUILT_IN_EMOJIS[name.trim().lowercase()] ?: FALLBACK_CATEGORY_EMOJI

/** What the user set for one category; an empty value means "not set" (the default emoji, no hint). */
data class CategoryStyle(val emoji: String = "", val hint: String = "")

/** The emoji to show for [name]: the user's pick, else the default. [styles] is keyed by lower-case name. */
fun emojiFor(name: String, styles: Map<String, CategoryStyle>): String =
    styles[name.trim().lowercase()]?.emoji?.takeIf { it.isNotEmpty() } ?: defaultCategoryEmoji(name)

/** The hints for Gemini, keyed by the category's name as listed, in no particular order; blank ones left out. */
fun categoryHints(categories: List<String>, styles: Map<String, CategoryStyle>): Map<String, String> =
    categories.mapNotNull { c -> styles[c.lowercase()]?.hint?.trim()?.takeIf { it.isNotEmpty() }?.let { c to it } }.toMap()

/** Why a style can't be saved, or null when [emoji] and [hint] are fine. */
fun categoryStyleProblem(emoji: String, hint: String): String? = when {
    emoji.isNotEmpty() && emoji !in CATEGORY_EMOJIS -> "Pick an emoji from the list"
    hint.any { it.isISOControl() || it == '\u2028' || it == '\u2029' } -> "The hint must be a single line"
    hint.trim().length > MAX_CATEGORY_HINT_LENGTH -> "The hint can be at most $MAX_CATEGORY_HINT_LENGTH characters"
    else -> null
}

/** The category's spelling on [categories] for a name typed by the user (spaces cleaned, case ignored), or null. */
fun listedCategory(categories: List<String>, name: String): String? =
    name.clean().let { n -> categories.firstOrNull { it.equals(n, ignoreCase = true) } }

/**
 * Checks a change to one category's style. [emoji] or [hint] null = leave as it is ([current]). Returns the
 * category's spelling from [categories] and its new style, or a message the user can read.
 */
fun styleCategory(
    categories: List<String>,
    name: String,
    emoji: String?,
    hint: String?,
    current: CategoryStyle = CategoryStyle(),
): Result<Pair<String, CategoryStyle>> {
    val listed = listedCategory(categories, name)
        ?: return Result.failure(IllegalArgumentException("There's no category called \"${name.clean()}\""))
    val newEmoji = emoji ?: current.emoji
    val newHint = (hint ?: current.hint).trim()
    categoryStyleProblem(newEmoji, newHint)?.let { return Result.failure(IllegalArgumentException(it)) }
    return Result.success(listed to CategoryStyle(newEmoji, newHint))
}
