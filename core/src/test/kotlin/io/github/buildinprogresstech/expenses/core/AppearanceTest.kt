package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AppearanceTest {
    @Test
    fun missingOrUnknownIsSystem() {
        assertEquals(ThemeMode.SYSTEM, themeModeFrom(null))
        assertEquals(ThemeMode.SYSTEM, themeModeFrom(""))
        assertEquals(ThemeMode.SYSTEM, themeModeFrom("garbage"))
        assertEquals(ThemeMode.SYSTEM, themeModeFrom("DARK"))
    }

    @Test
    fun everyIdRoundTrips() {
        for (m in ThemeMode.entries) assertEquals(m, themeModeFrom(m.id))
    }

    @Test
    fun orderIsSystemLightDark() {
        assertEquals(listOf("System", "Light", "Dark"), ThemeMode.entries.map { it.label })
    }
}
