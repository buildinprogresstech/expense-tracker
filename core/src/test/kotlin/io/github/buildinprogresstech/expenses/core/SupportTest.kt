package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SupportTest {
    @Test
    fun hiddenWhenGooglePlayInstalledTheApp() {
        assertFalse(showSupportLink("com.android.vending"))
        assertFalse(showSupportLink(PLAY_INSTALLER))
    }

    @Test
    fun shownWhenTheInstallerIsUnknown() {
        assertTrue(showSupportLink(null))
        assertTrue(showSupportLink(""))
    }

    @Test
    fun shownForThePackageInstallerAndOtherStores() {
        assertTrue(showSupportLink("com.google.android.packageinstaller"))
        assertTrue(showSupportLink("org.fdroid.fdroid"))
        assertTrue(showSupportLink("com.android.vending.fake"))
    }

    @Test
    fun theSupportPageIsOnTheDocsSite() {
        assertEquals("https://buildinprogress.ca/expense-tracker/support", SUPPORT_URL)
    }
}
