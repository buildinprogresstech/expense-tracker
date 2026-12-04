package io.github.buildinprogresstech.expenses.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** Rounds to the cent. */
fun r2(x: Double): Double = round(x * 100) / 100.0

/** -$1,234.50 style, the sign in front of the dollar sign. */
fun Double.money(): String = (if (this < 0) "-$" else "$") + String.format(Locale.CANADA, "%,.2f", abs(this))

/** Collapses whitespace (including line breaks and tabs) to single spaces and trims. */
internal fun String?.clean(): String = (this ?: "").replace(Regex("\\s+"), " ").trim()
