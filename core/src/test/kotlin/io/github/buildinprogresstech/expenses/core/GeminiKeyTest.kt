package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Finding a key in pasted text. Every key here is made up. */
class GeminiKeyTest {
    private val key = "AIzaSyA1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q"
    private val other = "AIzaSyZ9y8X7w6V5u4T3s2R1q0P9o8N7m6L5k4J"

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
