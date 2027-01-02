package io.github.buildinprogresstech.expenses.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BudgetLinesTest {
    private val cats = listOf("Groceries", "Utilities", "Transport", "Travel", "Dining", "Health", "Other", "Savings")
    private val region = TaxRegions.ONTARIO
    private val elsewhere = TaxRegions.custom("Elsewhere", 0.1, 0.0)

    private fun line(
        id: String,
        category: String,
        name: String,
        amount: Double,
        period: BudgetPeriod = BudgetPeriod.MONTHLY,
        kind: LineKind = LineKind.LINE,
        position: Int = 0,
        removedFrom: String = "",
    ) = BudgetLine(id, category, name, amount, period, kind, position, removedFrom)

    private fun edit(
        lines: List<BudgetLine>,
        e: LineEdit,
        plans: Map<String, BudgetPlan> = emptyMap(),
        categories: List<String> = cats,
        r: TaxRegion = region,
    ) = editLines(categories, plans, lines, e, r, "CAD")

    private fun error(lines: List<BudgetLine>, e: LineEdit, plans: Map<String, BudgetPlan> = emptyMap()): String? =
        edit(lines, e, plans).exceptionOrNull()?.message

    // ---------- Part 1 ----------

    @Test
    fun `LineKind parses ids ignoring case`() {
        assertEquals(LineKind.LINE, LineKind.of("Line"))
        assertEquals(LineKind.ADJUSTMENT, LineKind.of("ADJUSTMENT"))
        assertNull(LineKind.of("other"))
        assertNull(LineKind.of(null))
    }

    @Test
    fun `derivedPlan sums monthly lines and rounds once`() {
        val lines = listOf(
            line("a", "Utilities", "Hydro", 120.0, position = 0),
            line("b", "Utilities", "Heating", 90.0, position = 1),
            line("c", "Utilities", "Water", 40.0, position = 2),
            line("d", "Utilities", "Phone & internet", 160.0, position = 3),
        )
        assertEquals(BudgetPlan(410.0, BudgetPeriod.MONTHLY), derivedPlan(lines))

        val pennies = listOf(
            line("a", "Groceries", "A", 0.1),
            line("b", "Groceries", "B", 0.2),
        )
        assertEquals(0.3, derivedPlan(pennies)!!.amount)
    }

    @Test
    fun `derivedPlan with a yearly line is yearly with monthly lines times 12`() {
        val lines = listOf(
            line("a", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, position = 0),
            line("b", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, position = 1),
        )
        val p = derivedPlan(lines)!!
        assertEquals(BudgetPeriod.YEARLY, p.period)
        assertEquals(4160.0, p.amount)
        assertTrue(abs(p.monthly - 346.67) < 0.01)
    }

    @Test
    fun `derivedPlan counts the Adjustment and handles null totals`() {
        val lines = listOf(
            line("a", "Groceries", "Weekly shop", 600.0, position = 0),
            line("b", "Groceries", "Bulk", 100.0, position = 1),
            line("adj", "Groceries", ADJUSTMENT_NAME, -50.0, kind = LineKind.ADJUSTMENT, position = 2),
        )
        assertEquals(650.0, derivedPlan(lines)!!.amount)

        assertNull(derivedPlan(emptyList()))
        assertNull(derivedPlan(listOf(line("a", "Groceries", "A", 50.0), line("b", "Groceries", "B", -50.0))))
        assertNull(derivedPlan(listOf(line("adj", "Groceries", ADJUSTMENT_NAME, -20.0, kind = LineKind.ADJUSTMENT))))
    }

    @Test
    fun `a yearly line at 0 does not make the total yearly (D1)`() {
        val lines = listOf(
            line("a", "Transport", "Gas", 200.0, BudgetPeriod.MONTHLY),
            line("b", "Transport", "Car maintenance", 0.0, BudgetPeriod.YEARLY),
        )
        assertEquals(BudgetPlan(200.0, BudgetPeriod.MONTHLY), derivedPlan(lines))
    }

    @Test
    fun `linesOf matches ignoring case and puts Adjustment last`() {
        val lines = listOf(
            line("adj", "utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 0),
            line("b", "Utilities", "Water", 40.0, position = 1),
            line("a", "UTILITIES", "Hydro", 120.0, position = 0),
            line("other", "Other", "Other", 10.0),
            line("u", "", "Hydro", 50.0, removedFrom = "Utilities"),
        )
        assertEquals(listOf("a", "b", "adj"), linesOf("Utilities", lines).map { it.id })
        assertEquals(listOf("other"), linesOf("other", lines).map { it.id })
    }

    @Test
    fun `plansWithLines overrides lined categories and drops null or unlisted plans in listed order`() {
        val lines = listOf(
            line("u1", "utilities", "Hydro", 100.0),
            line("u2", "Utilities", "Water", 50.0),
            line("d1", "Dining", "Coffee", 0.0),
        )
        val plans = mapOf(
            "utilities" to BudgetPlan(999.0),
            "Dining" to BudgetPlan(200.0),
            "Travel" to BudgetPlan(1200.0, BudgetPeriod.YEARLY),
            "Old" to BudgetPlan(500.0),
        )
        val out = plansWithLines(cats, plans, lines)
        assertEquals(listOf("Utilities", "Travel"), out.keys.toList())
        assertEquals(BudgetPlan(150.0), out["Utilities"])
        assertEquals(BudgetPlan(1200.0, BudgetPeriod.YEARLY), out["Travel"])
    }

    @Test
    fun `linesAfterCategoryEdit moves ordinary lines of a removed category and drops its Adjustment`() {
        val healthAdj = line("ha", "Health", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 2)
        val lines = listOf(
            line("h1", "Health", "Prescriptions", 40.0, position = 0),
            line("u1", "Utilities", "Hydro", 120.0, position = 0),
            healthAdj,
            line("h2", "health", "Dental", 30.0, BudgetPeriod.YEARLY, position = 1),
            line("u-old", "", "Water", 5.0, position = 3, removedFrom = "Old"),
        )
        val out = linesAfterCategoryEdit(listOf("Utilities"), lines)
        assertEquals(listOf("h1", "u1", "h2", "u-old"), out.map { it.id })
        assertEquals("", out[0].category)
        assertEquals("Health", out[0].removedFrom)
        assertEquals(40.0, out[0].amount)
        assertEquals("health", out[2].removedFrom)
        assertEquals(BudgetPeriod.YEARLY, out[2].period)
        assertEquals(listOf(0, 1), out.filter { it.removedFrom.equals("Health", ignoreCase = true) }.map { it.position })
        // Listed and already-unassigned lines are untouched.
        assertEquals(lines[1], out[1])
        assertEquals(lines[4], out[3])
    }

    @Test
    fun `starterLines follow region for Utilities and Savings and period for Travel`() {
        val utilCa = starterLines("utilities", TaxRegions.ONTARIO)
        assertEquals("Hydro", utilCa.first().first)
        assertEquals(4, utilCa.size)
        assertEquals("Electricity", starterLines("UTILITIES", elsewhere).first().first)

        assertEquals(listOf("RRSP", "TFSA", "FHSA", "Emergency fund"), starterLines("Savings", region).map { it.first })
        assertEquals(listOf("Retirement", "Investments", "Emergency fund"), starterLines("savings", elsewhere).map { it.first })

        assertEquals("Big trip" to BudgetPeriod.YEARLY, starterLines("Travel", region).first())
        assertTrue(starterLines("Other", region).isEmpty())
        assertTrue(starterLines("Custom hobby", region).isEmpty())
    }

    // ---------- Part 2 ----------

    @Test
    fun `Split with a budget creates Budget so far and zero starters keeping the total`() {
        val r = edit(emptyList(), LineEdit.Split("Utilities", listOf("s0", "s1", "s2", "s3", "s4")),
            plans = mapOf("Utilities" to BudgetPlan(390.0)))
            .getOrThrow()
        assertEquals(listOf("Budget so far", "Hydro", "Heating", "Water", "Phone & internet"), r.lines.map { it.name })
        assertEquals(listOf("s0", "s1", "s2", "s3", "s4"), r.lines.map { it.id })
        assertEquals(listOf(0, 1, 2, 3, 4), r.lines.map { it.position })
        assertEquals(390.0, r.lines.first().amount)
        assertTrue(r.lines.drop(1).all { it.amount == 0.0 })
        assertEquals(BudgetPlan(390.0), r.plans["Utilities"])
    }

    @Test
    fun `Split Transport with monthly budget stays MONTHLY despite yearly zero starter`() {
        val r = edit(emptyList(), LineEdit.Split("Transport", listOf("t0", "t1", "t2", "t3", "t4")),
            plans = mapOf("Transport" to BudgetPlan(200.0))).getOrThrow()
        assertEquals(BudgetPlan(200.0, BudgetPeriod.MONTHLY), r.plans["Transport"])
        assertEquals("Car maintenance", r.lines.last().name)
        assertEquals(BudgetPeriod.YEARLY, r.lines.last().period)
    }

    @Test
    fun `Split without a budget creates starters only with no plan`() {
        val r = edit(emptyList(), LineEdit.Split("Dining", listOf("a", "b", "c"))).getOrThrow()
        assertEquals(listOf("Restaurants", "Takeout", "Coffee"), r.lines.map { it.name })
        assertTrue(r.lines.all { it.amount == 0.0 })
        assertTrue(r.plans.isEmpty())
    }

    @Test
    fun `Split refusals for already lined and too few ids`() {
        val lined = listOf(line("a", "Utilities", "Hydro", 10.0))
        assertEquals("Utilities is already broken down", error(lined, LineEdit.Split("utilities", listOf("x"))))
        assertTrue(edit(emptyList(), LineEdit.Split("Utilities", listOf("x1", "x2"))).isFailure)
        assertTrue(edit(emptyList(), LineEdit.Split("Utilities", listOf("x1", "x1", "x2", "x3", "x4"))).isFailure)
    }

    @Test
    fun `Split a category without starters or budget`() {
        val withBudget = edit(emptyList(), LineEdit.Split("Other", listOf("o1", "o2")),
            plans = mapOf("Other" to BudgetPlan(50.0))).getOrThrow()
        assertEquals(listOf("Budget so far"), withBudget.lines.map { it.name })
        assertEquals(50.0, withBudget.plans["Other"]!!.amount)

        val noBudget = edit(emptyList(), LineEdit.Split("Other", listOf("o1"))).getOrThrow()
        assertEquals(listOf(line("o1", "Other", "Other", 0.0, position = 0)), noBudget.lines)
        assertTrue(noBudget.plans.isEmpty())

        val namedAdjustment = edit(emptyList(), LineEdit.Split("Adjustment", listOf("b1")),
            categories = cats + "Adjustment").getOrThrow()
        assertEquals("Budget", namedAdjustment.lines.single().name)
    }

    @Test
    fun `UseOneAmount keeps derived plan and deletes lines including a yearly mix`() {
        val lines = listOf(
            line("a", "Utilities", "Hydro", 120.0),
            line("b", "Utilities", "Water", 80.0),
        )
        val r = edit(lines, LineEdit.UseOneAmount("utilities")).getOrThrow()
        assertTrue(r.lines.isEmpty())
        assertEquals(BudgetPlan(200.0, BudgetPeriod.MONTHLY), r.plans["Utilities"])

        val travel = listOf(
            line("t1", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, position = 0),
            line("t2", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, position = 1),
        )
        val rt = edit(travel, LineEdit.UseOneAmount("Travel")).getOrThrow()
        assertTrue(rt.lines.isEmpty())
        assertEquals(BudgetPlan(4160.0, BudgetPeriod.YEARLY), rt.plans["Travel"])

        assertEquals("Utilities isn't broken down into items", error(emptyList(), LineEdit.UseOneAmount("Utilities")))
    }

    @Test
    fun `Add appends before Adjustment, allows blank amount, and validates rules`() {
        val base = listOf(
            line("a", "Utilities", "Hydro", 100.0, position = 0),
            line("adj", "Utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 1),
        )
        val r = edit(base, LineEdit.Add("utilities", "new", "  Phone   ", "", BudgetPeriod.MONTHLY)).getOrThrow()
        assertEquals(listOf("Hydro", "Phone", ADJUSTMENT_NAME), r.lines.map { it.name })
        assertEquals(listOf(0, 1, 2), r.lines.map { it.position })
        assertEquals(0.0, r.lines[1].amount)
        assertEquals(BudgetPeriod.MONTHLY, r.lines[1].period)
        assertEquals(90.0, r.plans["Utilities"]!!.amount)

        assertEquals("hydro is already an item in Utilities", error(base, LineEdit.Add("Utilities", "n1", "hydro", "5", BudgetPeriod.MONTHLY)))
        assertEquals("Adjustment is used by the budget review", error(base, LineEdit.Add("Utilities", "n1", "adjustment", "5", BudgetPeriod.MONTHLY)))
        assertEquals("Utilities · Extra: not a number", error(base, LineEdit.Add("Utilities", "n1", "Extra", "abc", BudgetPeriod.MONTHLY)))
        assertEquals("Utilities isn't broken down into items", error(emptyList(), LineEdit.Add("Utilities", "n1", "Extra", "5", BudgetPeriod.MONTHLY)))

        val twenty = (1..20).map { line("l$it", "Utilities", "Line $it", 10.0, position = it - 1) }
        val twentyPlusAdj = twenty + line("adj", "Utilities", ADJUSTMENT_NAME, -5.0, kind = LineKind.ADJUSTMENT, position = 20)
        assertEquals("At most 20 items in Utilities", error(twentyPlusAdj, LineEdit.Add("Utilities", "n21", "Extra", "5", BudgetPeriod.MONTHLY)))
        assertTrue(edit(twenty, LineEdit.Add("Utilities", "l1", "Unique", "5", BudgetPeriod.MONTHLY)).isFailure) // duplicate id
    }

    @Test
    fun `Add accepts Budget so far as an ordinary name and counts ordinary lines only`() {
        val lines = listOf(line("adj", "Utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT))
        val r = edit(lines, LineEdit.Add("Utilities", "b", "Budget so far", "10", BudgetPeriod.MONTHLY)).getOrThrow()
        assertEquals(2, r.lines.size)
    }

    @Test
    fun `Rename keeps position allows case-only change and refuses Adjustment`() {
        val lines = listOf(
            line("a", "Utilities", "Hydro", 100.0, position = 0),
            line("b", "Utilities", "Water", 50.0, position = 1),
            line("adj", "Utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 2),
        )
        val r = edit(lines, LineEdit.Rename("b", "  Water bill  ")).getOrThrow()
        assertEquals("Water bill", r.lines.first { it.id == "b" }.name)
        assertEquals(1, r.lines.first { it.id == "b" }.position)

        val caseOnly = edit(lines, LineEdit.Rename("a", "hydro")).getOrThrow()
        assertEquals("hydro", caseOnly.lines.first { it.id == "a" }.name)

        assertEquals("hydro is already an item in Utilities", error(lines, LineEdit.Rename("b", "hydro")))
        assertEquals("The adjustment can't be renamed; remove it instead", error(lines, LineEdit.Rename("adj", "Fix")))
        assertEquals("That item no longer exists", error(lines, LineEdit.Rename("missing", "Fix")))
    }

    @Test
    fun `Remove last line drops plan and other removals renumber 0 to n`() {
        val lines = listOf(
            line("a", "Groceries", "Weekly shop", 300.0, position = 0),
            line("b", "Groceries", "Bulk", 200.0, position = 1),
            line("adj", "Groceries", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 2),
        )
        val r = edit(lines, LineEdit.Remove("a")).getOrThrow()
        assertEquals(listOf("b", "adj"), r.lines.map { it.id })
        assertEquals(listOf(0, 1), r.lines.map { it.position })
        assertEquals(190.0, r.plans["Groceries"]!!.amount)

        val empty = edit(listOf(line("only", "Other", "Other", 40.0)), LineEdit.Remove("only")).getOrThrow()
        assertTrue(empty.lines.isEmpty())
        assertTrue(empty.plans.isEmpty())
    }

    @Test
    fun `MoveTo a plain category with a budget splits it with Budget so far and drops source total`() {
        val lines = listOf(
            line("h", "Utilities", "Hydro", 120.0, position = 0),
            line("p", "Utilities", "Phone", 160.0, position = 1),
        )
        val plans = mapOf("Utilities" to BudgetPlan(280.0), "Other" to BudgetPlan(200.0))
        val r = edit(lines, LineEdit.MoveTo("p", "other", "bs"), plans).getOrThrow()
        val other = linesOf("Other", r.lines)
        assertEquals(listOf("Budget so far", "Phone"), other.map { it.name })
        assertEquals(listOf(200.0, 160.0), other.map { it.amount })
        assertEquals("", other[1].removedFrom)
        assertEquals(360.0, r.plans["Other"]!!.amount)
        assertEquals(120.0, r.plans["Utilities"]!!.amount)
    }

    @Test
    fun `MoveTo refusals and constraints with Adjustment and 20-line limit`() {
        val adj = line("adj", "Utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 2)
        val lines = listOf(
            line("h", "Utilities", "Hydro", 120.0, position = 0),
            line("p", "Utilities", "Phone", 160.0, position = 1),
            adj,
        )
        assertEquals("Pick another category", error(lines, LineEdit.MoveTo("h", "utilities", "x")))
        assertEquals("The adjustment can't be moved; remove it instead", error(lines, LineEdit.MoveTo("adj", "Other", "x")))
        assertEquals("Nope isn't a category", error(lines, LineEdit.MoveTo("h", "Nope", "x")))

        val targetWithDup = lines + line("h2", "Other", "hydro", 10.0)
        assertEquals("Hydro is already an item in Other", error(targetWithDup, LineEdit.MoveTo("h", "Other", "x")))

        val twentyTarget = lines + (1..20).map { line("t$it", "Other", "Other $it", 10.0, position = it - 1) }
        assertEquals("At most 20 items in Other", error(twentyTarget, LineEdit.MoveTo("h", "Other", "x")))
    }

    @Test
    fun `MoveTo into a lined target keeps target Adjustment last and source with only Adjustment has no plan`() {
        val source = listOf(
            line("s1", "Utilities", "Hydro", 200.0, position = 0),
            line("sadj", "Utilities", ADJUSTMENT_NAME, -50.0, kind = LineKind.ADJUSTMENT, position = 1),
        )
        val target = listOf(
            line("t1", "Other", "Misc", 30.0, position = 0),
            line("tadj", "Other", ADJUSTMENT_NAME, 15.0, kind = LineKind.ADJUSTMENT, position = 1),
        )
        val r = edit(source + target, LineEdit.MoveTo("s1", "Other", "unused")).getOrThrow()
        val other = linesOf("Other", r.lines)
        assertEquals(listOf("Misc", "Hydro", ADJUSTMENT_NAME), other.map { it.name })
        assertEquals(listOf(0, 1, 2), other.map { it.position })

        val sourceAfter = linesOf("Utilities", r.lines)
        assertEquals(listOf("sadj"), sourceAfter.map { it.id })
        assertFalse(r.plans.containsKey("Utilities"))
        assertEquals(245.0, r.plans["Other"]!!.amount)
    }

    @Test
    fun `Reorder clamps reorders ordinary lines and leaves Adjustment last`() {
        val lines = listOf(
            line("a", "Utilities", "A", 10.0, position = 0),
            line("b", "Utilities", "B", 20.0, position = 1),
            line("c", "Utilities", "C", 30.0, position = 2),
            line("adj", "Utilities", ADJUSTMENT_NAME, 5.0, kind = LineKind.ADJUSTMENT, position = 3),
        )
        fun ordinaryIds(lines: List<BudgetLine>) = linesOf("Utilities", lines).filter { it.kind == LineKind.LINE }.map { it.id }
        assertEquals(listOf("a", "c", "b"), ordinaryIds(edit(lines, LineEdit.Reorder("c", -1)).getOrThrow().lines))
        assertEquals(listOf("a", "b", "c"), ordinaryIds(edit(lines, LineEdit.Reorder("a", -5)).getOrThrow().lines))
        assertEquals(listOf("a", "b", "c"), ordinaryIds(edit(lines, LineEdit.Reorder("c", 99)).getOrThrow().lines))
        assertEquals(listOf("a", "b", "c"), ordinaryIds(edit(lines, LineEdit.Reorder("b", 0)).getOrThrow().lines))
        assertEquals("adj", linesOf("Utilities", edit(lines, LineEdit.Reorder("c", 99)).getOrThrow().lines).last().id)
        assertEquals("The adjustment can't be moved; remove it instead", error(lines, LineEdit.Reorder("adj", -1)))
    }

    @Test
    fun `AssignRemoved moves Health lines to Other with split rule and clears removedFrom`() {
        val lines = listOf(
            line("u1", "Utilities", "Hydro", 100.0, position = 0),
            line("h1", "Health", "Prescriptions", 40.0, position = 0),
            line("h2", "Health", "Dental", 30.0, position = 1),
            line("hadj", "Health", ADJUSTMENT_NAME, -5.0, kind = LineKind.ADJUSTMENT, position = 2),
        )
        val afterRemoval = linesAfterCategoryEdit(listOf("Utilities", "Other"), lines)
        assertEquals(listOf("h1", "h2"), afterRemoval.filter { it.removedFrom == "Health" }.map { it.id })

        val r = edit(afterRemoval, LineEdit.AssignRemoved("health", "Other", "bs"),
            plans = mapOf("Other" to BudgetPlan(80.0))).getOrThrow()
        val other = linesOf("Other", r.lines)
        assertEquals(listOf("Budget so far", "Prescriptions", "Dental"), other.map { it.name })
        assertTrue(other.all { it.removedFrom.isEmpty() && it.category == "Other" })
        assertTrue(r.lines.none { it.id == "hadj" })
        assertEquals(150.0, r.plans["Other"]!!.amount)
        assertEquals(100.0, r.plans["Utilities"]!!.amount)
    }

    @Test
    fun `AssignRemoved into a re-added Health works and checks collisions and limit`() {
        val unassigned = listOf(
            line("h1", "", "Prescriptions", 40.0, position = 0, removedFrom = "Health"),
            line("h2", "", "Dental", 30.0, position = 1, removedFrom = "Health"),
        )
        val reAdded = cats
        val r = edit(unassigned, LineEdit.AssignRemoved("Health", "Health", "unused"), categories = reAdded).getOrThrow()
        assertEquals(listOf("h1", "h2"), linesOf("Health", r.lines).map { it.id })
        assertTrue(linesOf("Health", r.lines).all { it.removedFrom == "" })

        val colliding = unassigned + line("h3", "Health", "prescriptions", 10.0)
        assertEquals("Prescriptions is already an item in Health", error(colliding, LineEdit.AssignRemoved("Health", "Health", "x")))

        val full = unassigned + (1..19).map { line("o$it", "Other", "O$it", 1.0, position = it - 1) }
        assertEquals("At most 20 items in Other", error(full, LineEdit.AssignRemoved("Health", "Other", "x")))

        assertEquals("That item no longer exists", error(unassigned, LineEdit.AssignRemoved("Travel", "Other", "x")))
    }

    @Test
    fun `DeleteRemoved deletes only that removed group`() {
        val lines = listOf(
            line("h1", "", "Prescriptions", 40.0, position = 0, removedFrom = "Health"),
            line("p1", "", "Big trip", 100.0, position = 0, removedFrom = "Travel"),
            line("u1", "Utilities", "Hydro", 50.0, position = 0),
        )
        val r = edit(lines, LineEdit.DeleteRemoved("health")).getOrThrow()
        assertEquals(listOf("p1", "u1"), r.lines.map { it.id })
        assertEquals("That item no longer exists", error(r.lines, LineEdit.DeleteRemoved("Health")))
    }

    @Test
    fun `RemoveAdjustment removes the adjustment and is refused when missing or no lines`() {
        val lines = listOf(
            line("u1", "Utilities", "Hydro", 120.0, position = 0),
            line("adj", "Utilities", ADJUSTMENT_NAME, -20.0, kind = LineKind.ADJUSTMENT, position = 1),
        )
        val r = edit(lines, LineEdit.RemoveAdjustment("utilities")).getOrThrow()
        assertEquals(listOf("u1"), r.lines.map { it.id })
        assertEquals(120.0, r.plans["Utilities"]!!.amount)
        assertEquals("Utilities isn't broken down into items", error(emptyList(), LineEdit.RemoveAdjustment("Utilities")))
        assertEquals("That item no longer exists", error(listOf(lines[0]), LineEdit.RemoveAdjustment("Utilities")))
    }

    // ---------- Part 3 ----------

    @Test
    fun `editLineAmounts changes several amounts and periods in one call`() {
        val lines = listOf(
            line("w", "Utilities", "Water", 40.0, position = 0),
            line("p", "Utilities", "Phone & internet", 160.0, position = 1),
            line("u", "Utilities", "Heating", 50.0, position = 2),
        )
        val r = editLineAmounts(cats, emptyMap(), lines, mapOf("w" to " 45.50 ", "p" to ""), mapOf("w" to BudgetPeriod.YEARLY, "u" to BudgetPeriod.YEARLY), "CAD").getOrThrow()
        val byId = r.lines.associateBy { it.id }
        assertEquals(45.5, byId.getValue("w").amount)
        assertEquals(BudgetPeriod.YEARLY, byId.getValue("w").period)
        assertEquals(0.0, byId.getValue("p").amount)
        assertEquals(BudgetPeriod.MONTHLY, byId.getValue("p").period)
        assertEquals(50.0, byId.getValue("u").amount)
        assertEquals(BudgetPeriod.YEARLY, byId.getValue("u").period)
        // Yearly total: w 45.5 (yearly) + u 50 (yearly) + p 0 (monthly) = 95.5
        assertEquals(BudgetPlan(95.5, BudgetPeriod.YEARLY), r.plans["Utilities"])

        val periodOnly = editLineAmounts(cats, emptyMap(), listOf(lines[1]), emptyMap(), mapOf("p" to BudgetPeriod.YEARLY), "CAD").getOrThrow()
        assertEquals(BudgetPlan(160.0, BudgetPeriod.YEARLY), periodOnly.plans["Utilities"])
    }

    @Test
    fun `editLineAmounts reports all problems in line order and changes nothing`() {
        val lines = listOf(
            line("a", "Utilities", "Hydro", 120.0, position = 0),
            line("w", "Utilities", "Water", 40.0, position = 1),
            line("p", "Utilities", "Phone & internet", 160.0, position = 2),
        )
        val res = editLineAmounts(cats, emptyMap(), lines,
            mapOf("w" to "abc", "p" to "-5", "h1" to "10", "h2" to "20"), emptyMap(), "CAD")
        val msg = res.exceptionOrNull()!!.message!!
        assertEquals(
            listOf(
                "Utilities · Water: not a number",
                "Utilities · Phone & internet: can't be negative",
                "That item no longer exists",
            ),
            msg.lines(),
        )
    }

    @Test
    fun `editLineAmounts refuses Adjustment ids and allows typing unassigned lines`() {
        val adj = line("adj", "Utilities", ADJUSTMENT_NAME, -20.0, kind = LineKind.ADJUSTMENT)
        val lines = listOf(line("u", "Utilities", "Hydro", 100.0), adj)
        val res = editLineAmounts(cats, emptyMap(), lines, mapOf("adj" to "10", "missing" to "5"), emptyMap(), "CAD")
        assertEquals(
            "Adjustment is used by the budget review\nThat item no longer exists",
            res.exceptionOrNull()!!.message,
        )

        val unassigned = listOf(line("x", "", "Old bill", 25.0, removedFrom = "Health"))
        val r = editLineAmounts(cats, emptyMap(), unassigned, mapOf("x" to "  "), emptyMap(), "CAD").getOrThrow()
        assertEquals(1, r.lines.size)
        assertEquals(0.0, r.lines[0].amount)
        assertTrue(r.plans.isEmpty())
    }

    @Test
    fun `adjustTo on a plain category sets the target and removes non-positive targets`() {
        val plans = mapOf("Dining" to BudgetPlan(500.0))
        val r = adjustTo(cats, plans, emptyList(), mapOf("dining" to 640.0, "Unknown" to 50.0, "Travel" to Double.NaN)) { "id-$it" }
        assertEquals(BudgetPlan(640.0, BudgetPeriod.MONTHLY), r.plans["Dining"])
        assertFalse(r.plans.containsKey("Travel"))
        assertFalse(r.plans.containsKey("Unknown"))

        val yearlyPlan = mapOf("Dining" to BudgetPlan(1200.0, BudgetPeriod.YEARLY))
        assertEquals(BudgetPeriod.YEARLY, adjustTo(cats, yearlyPlan, emptyList(), mapOf("Dining" to 1300.0)) { "x" }.plans["Dining"]!!.period)

        val zero = adjustTo(cats, plans, emptyList(), mapOf("Dining" to 0.0)) { "x" }
        assertFalse(zero.plans.containsKey("Dining"))
    }

    @Test
    fun `adjustTo on lined Groceries upserts and removes the Adjustment`() {
        val lines = listOf(
            line("a", "Groceries", "Weekly shop", 600.0, position = 0),
            line("b", "Groceries", "Bulk", 100.0, position = 1),
        )
        var counter = 0
        val newId: (String) -> String = { counter++; "adj-$counter" }

        val r1 = adjustTo(cats, emptyMap(), lines, mapOf("groceries" to 650.0), newId)
        val adj1 = linesOf("Groceries", r1.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals(ADJUSTMENT_NAME, adj1.name)
        assertEquals(-50.0, adj1.amount)
        assertEquals(BudgetPeriod.MONTHLY, adj1.period)
        assertEquals("adj-1", adj1.id)
        assertEquals(BudgetPlan(650.0), r1.plans["Groceries"])

        // Reusing the existing Adjustment id while adjusting to another target.
        val rReuse = adjustTo(cats, r1.plans, r1.lines, mapOf("Groceries" to 660.0), newId)
        assertEquals("adj-1", linesOf("Groceries", rReuse.lines).single { it.kind == LineKind.ADJUSTMENT }.id)
        assertEquals(-40.0, linesOf("Groceries", rReuse.lines).single { it.kind == LineKind.ADJUSTMENT }.amount)

        val r2 = adjustTo(cats, r1.plans, r1.lines, mapOf("Groceries" to 700.0), newId)
        assertTrue(linesOf("Groceries", r2.lines).none { it.kind == LineKind.ADJUSTMENT })
        assertEquals(BudgetPlan(700.0), r2.plans["Groceries"])

        val r3 = adjustTo(cats, r2.plans, r2.lines, mapOf("Groceries" to 760.0), newId)
        val adj3 = linesOf("Groceries", r3.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals("adj-2", adj3.id)
        assertEquals(60.0, adj3.amount)
        assertEquals(760.0, r3.plans["Groceries"]!!.amount)
    }

    @Test
    fun `adjustTo respects yearly periods and negative adjustments and only-adjustment target`() {
        val travel = listOf(
            line("t1", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, position = 0),
            line("t2", "Travel", "Weekend trips", 80.0, position = 1),
        )
        val rt = adjustTo(cats, emptyMap(), travel, mapOf("Travel" to 4400.0)) { "adj-t" }
        val adjT = linesOf("Travel", rt.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals(240.0, adjT.amount)
        assertEquals(BudgetPeriod.YEARLY, adjT.period)
        assertEquals(BudgetPlan(4400.0, BudgetPeriod.YEARLY), rt.plans["Travel"])

        val transport = listOf(line("tr1", "Transport", "Gas", 200.0))
        val rtr = adjustTo(cats, emptyMap(), transport, mapOf("Transport" to 100.0)) { "adj-tr" }
        val adjTr = linesOf("Transport", rtr.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals(-100.0, adjTr.amount)
        assertEquals(BudgetPlan(100.0), rtr.plans["Transport"])

        val onlyAdj = adjustTo(cats, mapOf("Groceries" to BudgetPlan(100.0)),
            listOf(line("a-only", "Groceries", ADJUSTMENT_NAME, 100.0, kind = LineKind.ADJUSTMENT)),
            mapOf("Groceries" to 0.0)) { "new" }
        assertTrue(onlyAdj.lines.isEmpty())
        assertTrue(onlyAdj.plans.isEmpty())
    }

    @Test
    fun `addLineProblem and renameLineProblem match editLines refusals`() {
        val full = (1..20).map { line("t$it", "Transport", "Line $it", 10.0, position = it - 1) }
        val lines = listOf(
            line("u1", "Utilities", "Hydro", 120.0, position = 0),
            line("u2", "Utilities", "Water", 40.0, position = 1),
            line("uadj", "Utilities", ADJUSTMENT_NAME, -10.0, kind = LineKind.ADJUSTMENT, position = 2),
        ) + full

        data class AddRefusal(val message: String, val category: String, val name: String, val amount: String)
        val addRefusals = listOf(
            AddRefusal("Type a name for the item", "Utilities", "  ", "10"),
            AddRefusal("hydro is already an item in Utilities", "Utilities", "hydro", "10"),
            AddRefusal("Adjustment is used by the budget review", "Utilities", "Adjustment", "10"),
            AddRefusal("Item names can be at most 40 characters", "Utilities", "x".repeat(41), "10"),
            AddRefusal("At most 20 items in Transport", "Transport", "Gas", "10"),
            AddRefusal("Utilities · Gas: not a number", "Utilities", "Gas", "abc"),
            AddRefusal("Nope isn't a category", "Nope", "Gas", "10"),
        )
        for (r in addRefusals) {
            assertEquals(r.message, addLineProblem(cats, lines, r.category, r.name, r.amount, "CAD"))
            assertEquals(r.message, error(lines, LineEdit.Add(r.category, "new-1", r.name, r.amount, BudgetPeriod.MONTHLY)))
        }
        assertNull(addLineProblem(cats, lines, "Utilities", "Gas", "50", "CAD"))

        val renameRefusals = listOf(
            Triple("u2", "Hydro", "Hydro is already an item in Utilities"),
            Triple("uadj", "Heating", "The adjustment can't be renamed; remove it instead"),
            Triple("missing", "Heating", "That item no longer exists"),
        )
        for ((id, name, message) in renameRefusals) {
            assertEquals(message, renameLineProblem(cats, lines, id, name))
            assertEquals(message, error(lines, LineEdit.Rename(id, name)))
        }
        assertNull(renameLineProblem(cats, lines, "u1", "HYDRO"))
        assertNull(error(lines, LineEdit.Rename("u1", "HYDRO")))
    }

    @Test
    fun `a yearly Adjustment doesn't decide the period (ADR 0031)`() {
        val a = listOf(
            line("t1", "Travel", "Big trip", 270.0, BudgetPeriod.MONTHLY, position = 0),
            line("t2", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, position = 1),
            line("adj", "Travel", ADJUSTMENT_NAME, -100.0, BudgetPeriod.YEARLY, kind = LineKind.ADJUSTMENT, position = 2),
        )
        assertEquals(BudgetPlan(341.67, BudgetPeriod.MONTHLY), derivedPlan(a))

        val b = listOf(
            line("t1", "Travel", "Big trip", 3240.0, BudgetPeriod.YEARLY, position = 0),
            line("t2", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, position = 1),
            line("adj", "Travel", ADJUSTMENT_NAME, -100.0, BudgetPeriod.YEARLY, kind = LineKind.ADJUSTMENT, position = 2),
        )
        assertEquals(BudgetPlan(4100.0, BudgetPeriod.YEARLY), derivedPlan(b))

        val onlyAdj = listOf(
            line("adj", "Travel", ADJUSTMENT_NAME, 1200.0, BudgetPeriod.YEARLY, kind = LineKind.ADJUSTMENT, position = 0),
        )
        assertEquals(BudgetPlan(100.0, BudgetPeriod.MONTHLY), derivedPlan(onlyAdj))

        val start = listOf(
            line("t1", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, position = 0),
            line("t2", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, position = 1),
            line("adj", "Travel", ADJUSTMENT_NAME, -100.0, BudgetPeriod.YEARLY, kind = LineKind.ADJUSTMENT, position = 2),
        )
        val edited = editLineAmounts(
            cats, emptyMap(), start, mapOf("t1" to "270"), mapOf("t1" to BudgetPeriod.MONTHLY), "CAD",
        ).getOrThrow()
        assertEquals(BudgetPlan(341.67, BudgetPeriod.MONTHLY), edited.plans["Travel"])
        val editedAdj = linesOf("Travel", edited.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals(-100.0, editedAdj.amount)
        assertEquals(BudgetPeriod.YEARLY, editedAdj.period)

        val adjusted = adjustTo(cats, emptyMap(), a, mapOf("Travel" to 400.0)) { "new-adj" }
        val newAdj = linesOf("Travel", adjusted.lines).single { it.kind == LineKind.ADJUSTMENT }
        assertEquals("adj", newAdj.id)
        assertEquals(50.0, newAdj.amount)
        assertEquals(BudgetPeriod.MONTHLY, newAdj.period)
        assertEquals(BudgetPlan(400.0, BudgetPeriod.MONTHLY), adjusted.plans["Travel"])
    }
}
