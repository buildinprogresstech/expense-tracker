package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ShareRulesTest {
    private val me = "io.example.app"
    private fun ok(scheme: String?, authority: String?, owner: String? = null) = isShareableSource(scheme, authority, owner, me)

    @Test fun anotherAppsContentIsAllowed() {
        assertEquals(true, ok("content", "media"))
        assertEquals(true, ok("content", "com.android.providers.downloads.documents", "com.android.providers.downloads"))
    }

    @Test fun anotherAppWhoseAuthorityOnlyStartsWithOurNameIsAllowed() = assertEquals(true, ok("content", "${me}plus.provider"))

    @Test fun anAuthorityEqualToOurPackageIsRefused() = assertEquals(false, ok("content", me))

    @Test fun aFileUriIsRefused() = assertEquals(false, ok("file", null))

    @Test fun noSchemeOrNoAuthorityIsRefused() {
        assertEquals(false, ok(null, "media"))
        assertEquals(false, ok("content", null))
    }

    @Test fun thisAppsOwnAuthorityIsRefused() = assertEquals(false, ok("content", "$me.provider"))

    @Test fun aUserIdPrefixDoesNotHideThisAppsAuthority() = assertEquals(false, ok("content", "0@$me.provider"))

    @Test fun anAuthorityOwnedByThisAppIsRefusedWhateverItIsCalled() = assertEquals(false, ok("content", "files", me))
}
