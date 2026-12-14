package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CategoryStylesTest {
    private val cats = listOf("Groceries", "Baby", "Other")

    private fun ok(name: String, emoji: String?, hint: String?, current: CategoryStyle = CategoryStyle()) =
        styleCategory(cats, name, emoji, hint, current).getOrThrow()

    private fun error(name: String, emoji: String?, hint: String?) =
        styleCategory(cats, name, emoji, hint).exceptionOrNull()?.message

    @Test
    fun `built-in names keep their emoji, any case, and others get the receipt`() {
        assertEquals("🛒", defaultCategoryEmoji("Groceries"))
        assertEquals("🛒", defaultCategoryEmoji("groceries"))
        assertEquals("🔨", defaultCategoryEmoji("Home Improvement"))
        assertEquals("🧾", defaultCategoryEmoji("Baby"))
        assertEquals("🧾", defaultCategoryEmoji("Other"))
    }

    @Test
    fun `the user's pick wins over the default, an empty pick falls back`() {
        val styles = mapOf("groceries" to CategoryStyle("🍕"), "baby" to CategoryStyle("", "diapers"))
        assertEquals("🍕", emojiFor("Groceries", styles))
        assertEquals("🧾", emojiFor("Baby", styles))
        assertEquals("🚗", emojiFor("Transport", styles))
    }

    @Test
    fun `the grid has no duplicates and holds every built-in emoji`() {
        assertEquals(CATEGORY_EMOJIS.size, CATEGORY_EMOJIS.toSet().size)
        listOf("Groceries", "Dining", "Transport", "Utilities", "Shopping", "Home Improvement", "Travel", "Health", "Entertainment")
            .forEach { assertTrue(defaultCategoryEmoji(it) in CATEGORY_EMOJIS, it) }
    }

    @Test
    fun `a valid style is saved under the list's spelling, with the hint trimmed`() {
        assertEquals("Baby" to CategoryStyle("👶", "diapers, formula"), ok(" baby ", "👶", "  diapers, formula  "))
    }

    @Test
    fun `null leaves a part as it was and an empty emoji resets it`() {
        val cur = CategoryStyle("👶", "diapers")
        assertEquals(CategoryStyle("🍼", "diapers"), ok("Baby", "🍼", null, cur).second)
        assertEquals(CategoryStyle("👶", "formula"), ok("Baby", null, "formula", cur).second)
        assertEquals(CategoryStyle("", "diapers"), ok("Baby", "", null, cur).second)
        assertEquals(CategoryStyle("👶", ""), ok("Baby", null, "", cur).second)
    }

    @Test
    fun `an emoji outside the list, a long or multi-line hint, or an unknown category is refused`() {
        assertEquals("Pick an emoji from the list", error("Baby", "🦄", null))
        assertEquals("Pick an emoji from the list", error("Baby", "abc", null))
        assertEquals("The hint must be a single line", error("Baby", null, "a\nb"))
        assertTrue(error("Baby", null, "a".repeat(MAX_CATEGORY_HINT_LENGTH + 1))!!.contains("at most"))
        assertEquals(null, error("Baby", null, "a".repeat(MAX_CATEGORY_HINT_LENGTH)))
        assertEquals("There's no category called \"Pets\"", error("Pets", "👶", null))
    }

    @Test
    fun `a name with extra spaces or other case finds the listed category, and odd line breaks are refused`() {
        assertEquals("Home Gym", styleCategory(listOf("Home Gym"), " home   gym ", "🏋️", null).getOrThrow().first)
        assertEquals("The hint must be a single line", error("Baby", null, "a\u2028b"))
        assertEquals("The hint must be a single line", error("Baby", null, "a\tb"))
    }

    @Test
    fun `hints for Gemini keep the listed spelling and skip blank ones`() {
        val styles = mapOf("baby" to CategoryStyle("👶", "diapers"), "groceries" to CategoryStyle("🍕", "  "))
        assertEquals(mapOf("Baby" to "diapers"), categoryHints(cats, styles))
        assertFalse(categoryHints(cats, emptyMap()).isNotEmpty())
    }
}
