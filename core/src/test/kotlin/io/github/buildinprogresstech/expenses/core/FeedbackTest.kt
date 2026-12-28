package io.github.buildinprogresstech.expenses.core

import kotlin.test.assertEquals
import kotlin.test.Test

class FeedbackTest {
    private fun email(fromPlay: Boolean? = true, manufacturer: String = "Acme", model: String = "Widget 3") =
        feedbackEmail("Sumbook", "0.11.0", 1100, fromPlay, "15", 35, manufacturer, model)

    @Test
    fun goesToSupportWithNameAndVersionInTheSubject() {
        val e = email()
        assertEquals("support@buildinprogress.ca", e.to)
        assertEquals("Sumbook 0.11.0 feedback", e.subject)
    }

    @Test
    fun bodyHasAppAndroidAndPhoneLinesInThatOrderAfterAPrompt() {
        val expected = """
            What happened, or your idea:


            ---
            App: Sumbook 0.11.0 (1100), from Google Play
            Android 15 (API 35)
            Phone: Acme Widget 3
        """.trimIndent()
        assertEquals(expected, email().body)
    }

    @Test
    fun saysAnotherSourceWhenNotFromPlayOrUnknown() {
        assertEquals(true, email(fromPlay = false).body.contains("(1100), from another source\n"))
        assertEquals(true, email(fromPlay = null).body.contains("(1100), from another source\n"))
    }

    @Test
    fun doesNotRepeatTheManufacturerWhenTheModelStartsWithIt() {
        assertEquals(true, email(manufacturer = "Acme", model = "Acme Widget 3").body.endsWith("Phone: Acme Widget 3"))
        assertEquals(true, email(manufacturer = "ACME", model = "Acme Widget 3").body.endsWith("Phone: Acme Widget 3"))
    }
}
