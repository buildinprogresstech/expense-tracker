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

    @Test fun aGeminiShapedKeyIsMarkedAsOne() = assertEquals(PastedKey.Gemini(key), pastedKey("key: $key"))

    @Test fun aLongerTokenEndingInAKeyIsNotCutIntoOne() {
        listOf("x$key", "${key}x", "AIza" + "A".repeat(40)).forEach { text ->
            assertEquals(PastedKey.Maybe(text), pastedKey(text))   // never a 39-character Gemini slice
        }
    }

    @Test fun aKeyInAUrlIsStillFound() = assertEquals(key, keyFromPasted("https://example.test/v1/models?key=$key&alt=json"))

    @Test fun aKeyWithAnAIzaPrefixInsideALongerTokenFallsBackToKeyLike() {
        // 44 characters: not a Gemini key, but key-like, so the user is asked to confirm it.
        assertEquals(PastedKey.Maybe("x$key"), pastedKey("x$key"))
    }

    @Test fun keyLikeLengthsStopAtThirtyAndAHundred() {
        assertNull(pastedKey("a".repeat(29)))
        assertEquals(PastedKey.Maybe("a".repeat(30)), pastedKey("a".repeat(30)))
        assertEquals(PastedKey.Maybe("a".repeat(100)), pastedKey("a".repeat(100)))
        assertNull(pastedKey("a".repeat(101)))
    }

    @Test fun uuidsHashesAndPasswordsAreOnlyMaybes() {
        val shapes = listOf("123e4567-e89b-12d3-a456-426614174000", "a9993e364706816aba3e25717850c26c9cd0d89d", "Correct-Horse_Battery-Staple_42x")
        shapes.forEach { assertEquals(PastedKey.Maybe(it), pastedKey(it)) }
    }
}
