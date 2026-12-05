import io.github.buildinprogresstech.expenses.core.GeminiModels
import io.github.buildinprogresstech.expenses.core.parseReceiptFields
import io.github.buildinprogresstech.expenses.core.receiptFieldsRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import kotlin.system.exitProcess

/**
 * Reads the made-up receipts in eval/receipts/ with the app's own request and parser and compares the answers with
 * the .expected.json next to each. Not part of `test`: it calls the real Gemini API with the key in GEMINI_API_KEY.
 * Run: ./gradlew :core:evalGemini   (prints a table, exits 1 if a field is wrong)
 */
fun main(args: Array<String>) {
    val key = System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() } ?: run { System.err.println("Set GEMINI_API_KEY"); exitProcess(2) }
    val dir = File(args.firstOrNull() ?: "eval/receipts")
    val categories = listOf("Groceries", "Dining", "Transport", "Shopping", "Home Improvement", "Health", "Entertainment", "Other")
    val http = HttpClient.newHttpClient()
    var wrong = 0
    var errors = 0
    val files = dir.listFiles { f -> f.extension == "png" }.orEmpty().sortedBy { it.name }
    for (img in files) {
        val expected = Json.parseToJsonElement(File(dir, img.nameWithoutExtension + ".expected.json").readText()).jsonObject
        val body = receiptFieldsRequest(Base64.getEncoder().encodeToString(img.readBytes()), "image/png", categories, "CAD")
        val req = HttpRequest.newBuilder(URI("https://generativelanguage.googleapis.com/v1beta/models/${GeminiModels.FIELDS}:generateContent"))
            .header("x-goog-api-key", key).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build()
        val res = http.send(req, HttpResponse.BodyHandlers.ofString())
        if (res.statusCode() != 200) { println("${img.name}: HTTP ${res.statusCode()}"); errors++; continue }
        val got = parseReceiptFields(res.body()).getOrElse { println("${img.name}: ${it.message}"); errors++; continue }
        val actual = mapOf<String, Any?>(
            "merchant" to got.merchant, "date" to got.date, "amount" to got.amount,
            "category" to got.category, "isReturn" to got.isReturn, "currency" to got.currency,
        )
        val bad = expected.filter { (k, v) -> !matches(k, v, actual[k]) }.keys
        if (bad.isNotEmpty()) wrong++
        println("${if (bad.isEmpty()) "ok   " else "WRONG"} ${img.nameWithoutExtension}" + bad.joinToString("") { "\n         $it: expected ${expected[it]}, got ${actual[it]}" })
    }
    println("\n${files.size - wrong - errors}/${files.size} receipts fully right, $wrong with wrong fields, $errors failed to read")
    if (wrong + errors > 0) exitProcess(1)
}

private fun matches(key: String, want: Any, got: Any?): Boolean {
    val w = want as? JsonPrimitive
    return when {
        w == null || w is JsonNull -> got == null
        key == "merchant" -> (got as? String)?.contains(w.content, ignoreCase = true) == true
        key == "amount" -> (got as? Double)?.let { kotlin.math.abs(it - w.doubleOrNull!!) < 0.005 } == true
        key == "isReturn" -> got == w.booleanOrNull
        else -> (got as? String).equals(w.contentOrNull, ignoreCase = true)
    }
}
