package io.github.buildinprogresstech.expenses

import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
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
 * Draws each Gallery item (the same ones the @Previews show) to a PNG: ./gradlew recordRoborazziDebug, then
 * app/build/outputs/roborazzi/. Only recorded, not compared: fonts differ between macOS and Linux.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-normal-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun recordGallery() {
        var current by mutableStateOf(0)
        compose.setContent {
            ExpenseTheme { Surface { Column(Modifier.padding(16.dp)) { Gallery.items[current].second() } } }
        }
        Gallery.items.forEachIndexed { i, (name, _) ->
            current = i
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        }
    }
}
