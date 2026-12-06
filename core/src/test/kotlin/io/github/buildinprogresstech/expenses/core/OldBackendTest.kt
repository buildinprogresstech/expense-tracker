package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OldBackendTest {
    @Test fun `cached history is deleted once the import left its marker`() {
        assertTrue(mayDeleteCachedHistory("2026-12-05T12:00:00Z"))
    }

    @Test fun `cached history is kept when the import never finished`() {
        assertFalse(mayDeleteCachedHistory(null))
        assertFalse(mayDeleteCachedHistory(""))
        assertFalse(mayDeleteCachedHistory("  "))
    }
}
