package io.github.buildinprogresstech.expenses

import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws each Gallery item (the same ones the @Previews show) and compares it with the PNG in
 * app/src/test/screenshots/ (./gradlew verifyRoborazziDebug, run by CI). [recordGallery] draws Gallery.items in
 * an 800dp-tall window and [recordTallGallery] draws Gallery.tall in a 3200dp-tall window. Those references must
 * be recorded on Linux, because fonts differ between macOS and Linux: run the "Record screenshots" workflow and
 * copy its artifact into that folder. Plain `./gradlew test` neither records nor compares.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-normal-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun recordGallery() = capture(Gallery.items)

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h3200dp-normal-xxhdpi")
    fun recordTallGallery() = capture(Gallery.tall)

    private fun capture(items: List<Pair<String, @Composable () -> Unit>>) {
        var current by mutableStateOf(0)
        compose.setContent {
            ExpenseTheme { Surface { Column(Modifier.padding(16.dp)) { items[current].second() } } }
        }
        items.forEachIndexed { i, (name, _) ->
            current = i
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
        }
    }
}
