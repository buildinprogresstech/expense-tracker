package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BudgetPlanTest {
    private val groups = listOf("Needs", "Wants", "Savings")

    private fun err(edit: GroupEdit, list: List<String> = groups) = editGroups(list, edit).exceptionOrNull()?.message

    @Test
    fun `add appends a cleaned group`() {
        assertEquals(groups + "Gifts", editGroups(groups, GroupEdit.Add("  Gifts ")).getOrThrow())
    }

    @Test
    fun `add refuses duplicates ignoring case, blank, long names and a ninth group`() {
        assertEquals("wants is already a group", err(GroupEdit.Add("wants")))
        assertEquals("Type a name for the group", err(GroupEdit.Add("   ")))
        assertEquals("Group names can be at most 24 characters", err(GroupEdit.Add("x".repeat(25))))
        val eight = listOf("G1", "G2", "G3", "G4", "G5", "G6", "G7", "G8")
        assertEquals("At most 8 groups", err(GroupEdit.Add("G9"), eight))
    }

    @Test
    fun `rename keeps position, allows case-only change, refuses another group's name`() {
        assertEquals(listOf("Needs", "Fun", "Savings"), editGroups(groups, GroupEdit.Rename("wants", " Fun ")).getOrThrow())
        assertEquals(listOf("needs", "Wants", "Savings"), editGroups(groups, GroupEdit.Rename("Needs", "needs")).getOrThrow())
        assertEquals("savings is already a group", err(GroupEdit.Rename("Wants", "savings")))
        assertEquals("Type a name for the group", err(GroupEdit.Rename("Wants", " ")))
        assertEquals("Missing isn't a group", err(GroupEdit.Rename("Missing", "Fun")))
    }

    @Test
    fun `remove refuses last group, self target and unknown target`() {
        assertEquals(listOf("Wants", "Savings"), editGroups(groups, GroupEdit.Remove("Needs", "Wants")).getOrThrow())
        assertEquals("Keep at least one group", err(GroupEdit.Remove("Only", "Only"), listOf("Only")))
        assertEquals("Pick another group for its categories", err(GroupEdit.Remove("Wants", "wants")))
        assertEquals("Pick another group for its categories", err(GroupEdit.Remove("Wants", "Nope")))
        assertEquals("Missing isn't a group", err(GroupEdit.Remove("Missing", "Needs")))
    }

    @Test
    fun `move clamps to the ends`() {
        assertEquals(listOf("Wants", "Needs", "Savings"), editGroups(groups, GroupEdit.Move("Wants", -1)).getOrThrow())
        assertEquals(groups, editGroups(groups, GroupEdit.Move("Needs", -5)).getOrThrow())
        assertEquals(groups, editGroups(groups, GroupEdit.Move("Savings", 3)).getOrThrow())
        assertEquals("Missing isn't a group", err(GroupEdit.Move("Missing", 1)))
    }

    @Test
    fun `budget period and monthly equivalent`() {
        assertEquals(200.0, BudgetPlan(2400.0, BudgetPeriod.YEARLY).monthly)
        assertEquals(400.0, BudgetPlan(400.0).monthly)
        assertEquals(BudgetPeriod.YEARLY, BudgetPeriod.of("Yearly"))
        assertEquals(BudgetPeriod.MONTHLY, BudgetPeriod.of("MONTHLY"))
        assertEquals(null, BudgetPeriod.of("weekly"))
        assertTrue(DEFAULT_BUDGET_GROUPS == listOf("Needs", "Wants", "Savings"))
    }

    @Test
    fun `default group map covers all listed categories`() {
        val expected = mapOf(
            "groceries" to "Needs", "transport" to "Needs", "utilities" to "Needs",
            "home improvement" to "Needs", "health" to "Needs", "housing" to "Needs",
            "insurance" to "Needs", "kids" to "Needs", "pets" to "Needs", "debt" to "Needs",
            "dining" to "Wants", "shopping" to "Wants", "travel" to "Wants",
            "entertainment" to "Wants", "other" to "Wants",
            "savings" to "Savings",
        )
        assertEquals(expected, DEFAULT_GROUP_OF)
    }

    @Test
    fun `user category without assignment falls back to Wants or first group`() {
        assertEquals("Wants", groupFor("Hobby", null, groups))
        assertEquals("Wants", fallbackGroup(groups))
        val noWants = listOf("Essentials", "Fun")
        assertEquals("Essentials", groupFor("Hobby", null, noWants))
        assertEquals("Essentials", fallbackGroup(noWants))
        assertEquals("Needs", groupFor("Hobby", null, listOf("Needs", "Fun")))
        assertEquals("wants", fallbackGroup(listOf("Needs", "wants")))
    }

    @Test
    fun `assigned group wins over default and missing assigned group falls back to default`() {
        assertEquals("Savings", groupFor("Groceries", "Savings", groups))
        assertEquals("Needs", groupFor("Groceries", "OldGroup", groups))
        assertEquals("Wants", groupFor("Hobby", "OldGroup", groups))
        assertEquals("Needs", groupFor("Groceries", "needs", groups))
        assertEquals("Savings", groupFor("Savings", null, groups))
        assertEquals("Needs", groupFor("Groceries", "Savings", listOf("Needs", "Wants")))
    }

    @Test
    fun `categoryGroups resolves every category in order with lower-case keys`() {
        val cats = listOf("Groceries", "Dining", "Hobby")
        val resolved = categoryGroups(cats, mapOf("groceries" to "savings"), groups)
        assertEquals(LinkedHashMap(mapOf("Groceries" to "Savings", "Dining" to "Wants", "Hobby" to "Wants")), resolved)
        assertEquals(listOf("Groceries", "Dining", "Hobby"), resolved.keys.toList())
        assertEquals("Wants", resolved["Dining"])
        assertTrue(categoryGroups(emptyList(), emptyMap(), groups).isEmpty())
    }

    @Test
    fun `assignmentsAfterGroupEdit updates rename and remove and leaves add and move alone`() {
        val resolved = mapOf("Groceries" to "Needs", "Dining" to "Wants", "Other" to "Wants")
        val renamed = assignmentsAfterGroupEdit(resolved, GroupEdit.Rename("Wants", "Fun"), listOf("Needs", "Fun", "Savings"))
        assertEquals(mapOf("Groceries" to "Needs", "Dining" to "Fun", "Other" to "Fun"), renamed)
        val renamedCase = assignmentsAfterGroupEdit(mapOf("Dining" to "wants"), GroupEdit.Rename("Wants", "Fun"), listOf("Needs", "Fun"))
        assertEquals(mapOf("Dining" to "Fun"), renamedCase)

        val afterRemove = assignmentsAfterGroupEdit(resolved, GroupEdit.Remove("Wants", "Needs"), listOf("Needs", "Savings"))
        assertEquals(mapOf("Groceries" to "Needs", "Dining" to "Needs", "Other" to "Needs"), afterRemove)

        assertEquals(resolved, assignmentsAfterGroupEdit(resolved, GroupEdit.Add("Gifts"), groups + "Gifts"))
        assertEquals(resolved, assignmentsAfterGroupEdit(resolved, GroupEdit.Move("Needs", 1), listOf("Wants", "Needs", "Savings")))
    }

    @Test
    fun `parseIncome accepts numbers and blank or zero clears income`() {
        assertEquals(5200.0, parseIncome("5,200", "CAD").getOrThrow())
        assertEquals(5200.0, parseIncome("$5,200.00", "CAD").getOrThrow())
        assertEquals(null, parseIncome("", "CAD").getOrThrow())
        assertEquals(null, parseIncome("   ", "CAD").getOrThrow())
        assertEquals(null, parseIncome("0", "CAD").getOrThrow())
        assertEquals("Income: can't be negative", parseIncome("-1", "CAD").exceptionOrNull()?.message)
        assertEquals("Income: not a number", parseIncome("abc", "CAD").exceptionOrNull()?.message)
        assertEquals("Income: too large", parseIncome("100000", "CAD").exceptionOrNull()?.message)
    }

    @Test
    fun `incomeFromMeta keeps only finite positive numbers`() {
        assertEquals(5200.0, incomeFromMeta("5200.0"))
        assertEquals(null, incomeFromMeta(null))
        assertEquals(null, incomeFromMeta(""))
        assertEquals(null, incomeFromMeta("0"))
        assertEquals(null, incomeFromMeta("-10"))
        assertEquals(null, incomeFromMeta("NaN"))
        assertEquals(null, incomeFromMeta("Infinity"))
        assertEquals(null, incomeFromMeta("abc"))
    }

    private val sampleCatsGroups = mapOf("Groceries" to "Needs", "Rent" to "Needs", "Dining" to "Wants")
    private val sampleMonthly = mapOf("Groceries" to 400.0, "Rent" to 4250.0, "Dining" to 100.0)

    @Test
    fun `summary above the 5 percent target is not below target`() {
        val s = budgetSummary(5200.0, groups, sampleCatsGroups, sampleMonthly)
        assertEquals(4750.0, s.planned)
        assertEquals(listOf("Needs" to 4650.0, "Wants" to 100.0, "Savings" to 0.0), s.byGroup)
        assertEquals(450.0, s.left!!, 1e-9)
        assertEquals(0.0865, s.leftShare!!, 1e-4)
        assertEquals(false, s.belowTarget)
    }

    @Test
    fun `summary under 5 percent left flags below target`() {
        val s = budgetSummary(4900.0, groups, sampleCatsGroups, sampleMonthly)
        assertEquals(150.0, s.left!!, 1e-9)
        assertEquals(0.031, s.leftShare!!, 1e-3)
        assertEquals(true, s.belowTarget)
    }

    @Test
    fun `summary over income is not below target`() {
        val s = budgetSummary(4000.0, groups, sampleCatsGroups, sampleMonthly)
        assertEquals(-750.0, s.left!!, 1e-9)
        assertEquals(false, s.belowTarget)
    }

    @Test
    fun `summary without income has no left amount or target flag`() {
        val s = budgetSummary(null, groups, sampleCatsGroups, sampleMonthly)
        assertEquals(4750.0, s.planned)
        assertEquals(null, s.left)
        assertEquals(null, s.leftShare)
        assertEquals(false, s.belowTarget)
    }

    @Test
    fun `groupTotals orders groups and categories, drops empty groups and uses fallback for unknown categories`() {
        val spent = mapOf(
            "Groceries" to 120.0,
            "Dining" to 30.0,
            "RefundOnly" to -15.0,
            "Zero" to 0.0,
        )
        val monthly = mapOf(
            "Groceries" to 400.0,
            "Dining" to 100.0,
            "BudgetOnly" to 50.0,
        )
        val totals = groupTotals(groups, sampleCatsGroups, spent, monthly)
        assertEquals(listOf("Needs", "Wants"), totals.map { it.group })
        val needs = totals[0]
        assertEquals(listOf("Groceries"), needs.categories)
        assertEquals(120.0, needs.spent)
        assertEquals(400.0, needs.budget)
        val wants = totals[1]
        // Dining, plus ungrouped RefundOnly and BudgetOnly via fallback Wants; sorted by spent descending.
        assertEquals(listOf("Dining", "BudgetOnly", "RefundOnly"), wants.categories)
        assertEquals(15.0, wants.spent)
        assertEquals(150.0, wants.budget)
        assertTrue(totals.none { "Savings" == it.group })
        assertTrue(totals.none { "Zero" in it.categories })
    }

    @Test
    fun `groupTotals sorts categories within a group by spent descending`() {
        val totals = groupTotals(groups, mapOf("A" to "Needs", "B" to "Needs"), mapOf("A" to 10.0, "B" to 50.0), emptyMap())
        assertEquals(listOf("B", "A"), totals.single().categories)
        assertEquals(60.0, totals.single().spent)
    }
}
