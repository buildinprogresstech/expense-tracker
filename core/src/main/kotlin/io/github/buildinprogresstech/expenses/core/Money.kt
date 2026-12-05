package io.github.buildinprogresstech.expenses.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** Rounds to the cent. */
fun r2(x: Double): Double = round(x * 100) / 100.0

/** -$1,234.50 style, the sign in front of the dollar sign. */
fun Double.money(): String = (if (this < 0) "-$" else "$") + String.format(Locale.CANADA, "%,.2f", abs(this))

private val SYMBOLS = mapOf("JPY" to "¥", "THB" to "฿", "EUR" to "€", "GBP" to "£", "USD" to "US$")

/** Decimal places a currency is written with (JPY, KRW, VND: 0; most others 2). Unknown codes: 2. */
fun fractionDigits(currency: String): Int =
    runCatching { java.util.Currency.getInstance(currency.uppercase()).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

/**
 * An amount in [currency]. The [home] currency keeps today's look ("$1,234.50", whatever its code);
 * others get their symbol ("¥15,000", "฿420.00") or, without a known symbol, the code after ("15,000 KRW").
 */
fun formatMoney(amount: Double, currency: String, home: String): String {
    if (currency.equals(home, ignoreCase = true)) return amount.money()
    val digits = fractionDigits(currency)
    val number = String.format(Locale.CANADA, "%,.${digits}f", abs(amount))
    val code = currency.uppercase()
    val sign = if (amount < 0 && number.any { it in '1'..'9' }) "-" else ""
    return SYMBOLS[code]?.let { "$sign$it$number" } ?: "$sign$number $code"
}

/** A raw sanity limit for amounts in other currencies (2,500,000 VND and 150,000 KRW are normal). */
const val MAX_FOREIGN_AMOUNT = 1e10

/** The limit depends on the currency: a foreign amount can be large in numbers but small in value. */
fun amountTooLarge(amount: Double, currency: String, home: String): Boolean =
    abs(amount) >= if (currency.equals(home, ignoreCase = true)) MAX_AMOUNT else MAX_FOREIGN_AMOUNT

/** Collapses whitespace (including line breaks and tabs) to single spaces and trims. */
internal fun String?.clean(): String = (this ?: "").replace(Regex("\\s+"), " ").trim()

/**
 * A price typed in a field, for [currency]: currency symbols and spaces are ignored; in a currency without decimals
 * (JPY, KRW, VND) commas are thousands separators ("25,000"); otherwise a lone comma is a decimal comma ("4,50")
 * and "1,234.50" keeps its point. Rounded to the currency's decimals; null when it isn't a number.
 */
fun parsePrice(text: String, currency: String): Double? {
    var t = text.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
    t = when {
        fractionDigits(currency) == 0 || (',' in t && '.' in t) -> t.replace(",", "")
        else -> t.replace(',', '.')
    }
    val v = t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    val f = Math.pow(10.0, fractionDigits(currency).toDouble())
    return round(v * f) / f
}
