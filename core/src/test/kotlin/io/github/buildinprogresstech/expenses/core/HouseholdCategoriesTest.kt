package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HouseholdCategoriesTest {
    private val groups = listOf("Needs", "Wants", "Savings")

    @Test
    fun `all six starters have curated emojis and valid hints`() {
        assertEquals(
            listOf("Housing", "Insurance", "Kids", "Pets", "Debt", "Savings"),
            HOUSEHOLD_CATEGORIES.map { it.name },
        )
        for (s in HOUSEHOLD_CATEGORIES) {
            assertTrue(s.emoji in CATEGORY_EMOJIS, "${s.name} emoji ${s.emoji} not in CATEGORY_EMOJIS")
            assertNull(categoryStyleProblem(s.emoji, s.hint))
            assertTrue(s.hint.length <= MAX_CATEGORY_HINT_LENGTH)
        }
    }

    @Test
    fun `missingStarters skips existing names ignoring case`() {
        assertEquals(HOUSEHOLD_CATEGORIES, missingStarters(listOf("Groceries", "Other")))
        val existing = listOf("housing", "INSURANCE", "Savings", "Groceries")
        assertEquals(listOf("Kids", "Pets", "Debt"), missingStarters(existing).map { it.name })
        assertEquals(emptyList(), missingStarters(HOUSEHOLD_CATEGORIES.map { it.name.lowercase() }))
    }

    @Test
    fun `planStarters refuses an empty or invalid pick`() {
        assertEquals(
            "Pick at least one category",
            planStarters(listOf("Housing"), groups, listOf("Housing", "NonStarter")).exceptionOrNull()?.message,
        )
        assertEquals(
            "Pick at least one category",
            planStarters(emptyList(), groups, emptyList()).exceptionOrNull()?.message,
        )
    }

    @Test
    fun `planStarters skips existing names and resolves groups`() {
        val r = planStarters(listOf("housing"), groups, listOf("housing", "Pets", "Savings")).getOrThrow()
        assertEquals(listOf("Pets", "Savings"), r.map { it.name })
        assertEquals(listOf("Needs", "Savings"), r.map { it.group })
    }

    @Test
    fun `planStarters refuses going over MAX_CATEGORIES as a whole`() {
        val twentyNine = (1..29).map { "Category $it" }
        assertEquals(
            "At most 30 categories: remove some before adding these",
            planStarters(twentyNine, groups, listOf("Housing", "Pets")).exceptionOrNull()?.message,
        )
        // Exactly 30 is allowed.
        assertEquals(1, planStarters(twentyNine, groups, listOf("Housing")).getOrThrow().size)
    }

    @Test
    fun `planStarters falls back when Needs was renamed`() {
        val renamed = listOf("Essentials", "Fun", "Savings")
        val r = planStarters(emptyList(), renamed, listOf("Housing", "Savings")).getOrThrow()
        assertEquals(listOf("Essentials", "Savings"), r.map { it.group })
        assertTrue(r.all { it.group in renamed })
    }
}
