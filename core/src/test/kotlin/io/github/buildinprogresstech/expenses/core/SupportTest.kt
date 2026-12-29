package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SupportTest {
    @Test
    fun everyPlayPackageInEachPositionHidesTheLink() {
        for (play in PLAY_PACKAGES) {
            assertFalse(showSupportLink(play, null, null), "installing $play")
            assertFalse(showSupportLink(null, play, null), "initiating $play")
            assertFalse(showSupportLink(null, null, play), "originating $play")
        }
    }

    @Test
    fun thePlayPackagesAreTheKnownThree() {
        assertEquals(setOf("com.android.vending", "com.google.android.gms", "com.google.android.vending"), PLAY_PACKAGES)
    }

    @Test
    fun aPlayPackageInAnyPositionHidesItEvenWithAnotherInstaller() {
        assertFalse(showSupportLink("com.google.android.packageinstaller", "com.android.vending", null))
        assertFalse(showSupportLink("com.google.android.packageinstaller", null, "com.android.vending"))
    }

    @Test
    fun shownWhenNothingIsKnown() {
        assertTrue(showSupportLink(null, null, null))
        assertTrue(showSupportLink("", "", ""))
    }

    @Test
    fun shownForThePackageInstallerFileManagersAndOtherStores() {
        assertTrue(showSupportLink("com.google.android.packageinstaller", null, null))
        assertTrue(showSupportLink("com.google.android.packageinstaller", "com.google.android.documentsui", null))
        assertTrue(showSupportLink("org.fdroid.fdroid", "org.fdroid.fdroid", null))
        assertTrue(showSupportLink("com.android.vending.fake", null, null))
    }
}
