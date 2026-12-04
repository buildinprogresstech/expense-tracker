package io.github.buildinprogresstech.expenses

import org.junit.Assert.assertTrue
import org.junit.Test

class CancellationTest {
    @Test
    fun cancellationIsNotTurnedIntoAnIoException() {
        val src = java.io.File("src/main/java/io/github/buildinprogresstech/expenses/DriveAuth.kt").readText()
        val cancel = src.indexOf("catch (e: kotlinx.coroutines.CancellationException)")
        val general = src.indexOf("catch (e: Exception)")
        assertTrue(cancel in 0 until general)
    }
}
