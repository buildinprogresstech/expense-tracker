package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Made-up app versions and phones only. */
class FeedbackTest {
    private fun email(fromPlay: Boolean? = true, manufacturer: String = "Acme", model: String = "Phone 7") =
        feedbackEmail("Sumslip", "1.2.3", 1203, fromPlay, "15", 35, manufacturer, model)

    @Test
    fun goesToTheSupportAddress() {
        assertEquals("support@buildinprogress.ca", SUPPORT_EMAIL)
        assertEquals(SUPPORT_EMAIL, email().to)
    }

    @Test
    fun subjectHasTheAppNameAndVersion() {
        assertEquals("Sumslip 1.2.3 feedback", email().subject)
    }

    @Test
    fun bodyLeavesRoomThenListsAppAndroidAndPhoneInThatOrder() {
        assertEquals(
            "What happened, or your idea:\n\n\n" +
                "---\n" +
                "App: Sumslip 1.2.3 (1203), from Google Play\n" +
                "Android 15 (API 35)\n" +
                "Phone: Acme Phone 7\n",
            email().body,
        )
    }

    @Test
    fun anotherSourceWhenNotPlayOrUnknown() {
        assertTrue("App: Sumslip 1.2.3 (1203), from another source\n" in email(fromPlay = false).body)
        assertTrue("App: Sumslip 1.2.3 (1203), from another source\n" in email(fromPlay = null).body)
        assertEquals("from Google Play", installSource(true))
        assertEquals("from another source", installSource(false))
        assertEquals("from another source", installSource(null))
    }

    @Test
    fun theManufacturerIsNotDoubled() {
        assertTrue("Phone: Acme Phone 7\n" in email(manufacturer = "Acme", model = "Acme Phone 7").body)
        assertEquals("Acme Phone 7", phoneName("acme", "Acme Phone 7"))
        assertEquals("Acme Phone 7", phoneName("acme", "Phone 7"))
        assertEquals("Phone 7", phoneName("", "Phone 7"))
        assertEquals("Acme", phoneName("Acme", " "))
    }

    @Test
    fun versionTextHasNameAndCode() {
        assertEquals("0.1.0 (1)", versionText("0.1.0", 1))
    }
}
