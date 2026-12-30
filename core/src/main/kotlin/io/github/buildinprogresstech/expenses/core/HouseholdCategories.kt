package io.github.buildinprogresstech.expenses.core

data class StarterCategory(val name: String, val emoji: String, val group: String, val hint: String)

/** Household budget template starters, offered in a checklist to add as normal categories. */
val HOUSEHOLD_CATEGORIES = listOf(
    StarterCategory("Housing", "🏠", "Needs", "Rent, mortgage, property tax, condo or HOA fees"),
    StarterCategory("Insurance", "💼", "Needs", "Car, home, tenant and life insurance premiums"),
    StarterCategory("Kids", "👶", "Needs", "Childcare, daycare, school fees, baby and kids' supplies"),
    StarterCategory("Pets", "🐾", "Needs", "Vet visits, pet food, grooming and boarding"),
    StarterCategory("Debt", "💸", "Needs", "Loan, student loan and credit card payments"),
    StarterCategory("Savings", "🏦", "Savings", "RRSP, TFSA, pension, brokerage and other savings deposits"),
)

/** Starters that aren't on the user's category list yet, ignoring case. */
fun missingStarters(categories: List<String>): List<StarterCategory> =
    HOUSEHOLD_CATEGORIES.filter { s -> categories.none { it.equals(s.name, ignoreCase = true) } }

/**
 * The starters from [picked] to add: only missing starters are chosen (picks already on the list or not starters are
 * skipped silently), each with its group resolved against [groups]. Refused when nothing valid is picked or when
 * adding them would push the list over [MAX_CATEGORIES].
 */
fun planStarters(categories: List<String>, groups: List<String>, picked: List<String>): Result<List<StarterCategory>> =
    runCatching {
        val chosen = missingStarters(categories).filter { s -> picked.any { it.clean().equals(s.name, ignoreCase = true) } }
        require(chosen.isNotEmpty()) { "Pick at least one category" }
        require(categories.size + chosen.size <= MAX_CATEGORIES) {
            "At most $MAX_CATEGORIES categories: remove some before adding these"
        }
        chosen.map { it.copy(group = groupFor(it.name, it.group, groups)) }
    }
