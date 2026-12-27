package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Finding a key in pasted text. Every key here is made up. */
class GeminiKeyTest {
    // Made-up keys for tests, not real credentials; split so secret scanners don't flag them.
    private val key = "AIza" + "FAKE_TEST_KEY_NOT_REAL_000000000000"
    private val other = "AIza" + "OTHER_FAKE_KEY_NOT_REAL_00000000000"

    @Test fun aBareKeyComesBackAsIs() = assertEquals(key, keyFromPasted(key))

    @Test fun spacesNewlinesAndQuotesAreDropped() {
        assertEquals(key, keyFromPasted("  $key\n"))
        assertEquals(key, keyFromPasted("\"$key\""))
        assertEquals(key, keyFromPasted("'$key'\r\n"))
    }

    @Test fun aKeyInsideASentenceIsFound() = assertEquals(key, keyFromPasted("API key: $key (keep it secret)"))

    @Test fun twoKeysTakeTheFirst() = assertEquals(key, keyFromPasted("$key and $other"))

    @Test fun emptyAndBlankTextHaveNoKey() {
        assertNull(keyFromPasted(""))
        assertNull(keyFromPasted("  \n\t "))
    }

    @Test fun proseHasNoKey() = assertNull(keyFromPasted("Remember to buy milk and call the dentist on Monday"))

    @Test fun aKeyLikeTokenWithoutTheUsualStartIsStillOffered() {
        val token = "zz9Plural_Z_Alpha-0123456789abcdefghij"
        assertEquals(token, keyFromPasted(" \"$token\" "))
    }

    @Test fun aTooShortTokenHasNoKey() = assertNull(keyFromPasted("abc123"))

    @Test fun aTwoHundredCharacterTokenHasNoKey() = assertNull(keyFromPasted("a".repeat(200)))
}
