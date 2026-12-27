package io.github.buildinprogresstech.expenses

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** The wired Gemini key editor (Paste, Save key, Get a free key) against a fake Gemini and an in-memory key store. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class GeminiKeyEditorTest {
    @get:Rule val compose = createComposeRule()

    // Made-up keys for tests, not real credentials; split so secret scanners don't flag them.
    private val fakeKey = "AIza" + "FAKE_TEST_KEY_NOT_REAL_000000000000"
    private val oldKey = "AIza" + "OLD_FAKE_KEY_NOT_REAL_00000000000000"
    private val notAIza = "Correct-Horse_Battery-Staple_42x"

    private lateinit var server: MockWebServer
    private lateinit var app: ExpenseApp
    private val store = object : SecretStore {
        var value: String? = null
        override fun get() = value
        override fun set(value: String?) { this.value = value }
    }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        app = ApplicationProvider.getApplicationContext()
    }

    @After fun tearDown() { runCatching { server.close() } }

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun clipboardWith(text: String?): Clipboard {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entry = text?.let { ClipEntry(ClipData.newPlainText("test", it)) }
        return object : Clipboard {
            override suspend fun getClipEntry(): ClipEntry? = entry
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {}
            override val nativeClipboard: ClipboardManager get() = context.getSystemService(ClipboardManager::class.java)
        }
    }

    private fun show(clip: String?, uri: UriHandler? = null) {
        val gemini = GeminiClient({ store.value }, server.url("/").toString())
        compose.setContent {
            CompositionLocalProvider(
                LocalClipboard provides clipboardWith(clip),
                *(if (uri != null) arrayOf(LocalUriHandler provides uri) else emptyArray()),
            ) { GeminiKeyEditor(app, gemini = gemini, keys = store) }
        }
    }

    /** The check runs on real IO threads, so wait in real time, letting the screen redraw between looks. */
    private fun eventually(check: () -> Unit) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            compose.waitForIdle()
            if (runCatching(check).isSuccess) return
            if (System.currentTimeMillis() > end) check()
            Thread.sleep(50)
        }
    }

    private fun ok() = MockResponse.Builder().code(200).body("""{"models":[]}""").build()

    @Test
    fun pastingAKeyChecksAndSavesIt() {
        server.enqueue(ok())
        show(fakeKey)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("✓ Key works and is saved").assertExists() }
        assertEquals(fakeKey, store.value)
        assertEquals(fakeKey, server.takeRequest().headers["x-goog-api-key"])
    }

    @Test
    fun aKeyGoogleRefusesIsNotSaved() {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT"}}""").build())
        show(fakeKey)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("Not saved.", substring = true).assertExists() }
        assertEquals(null, store.value)
    }

    @Test
    fun anEmptyClipboardSaysThereIsNothingToPaste() {
        show(null)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("Nothing to paste: copy the key in AI Studio first.").assertExists() }
        assertEquals(0, server.requestCount)
        assertEquals(null, store.value)
    }

    @Test
    fun aTokenThatIsNotAGeminiKeyIsFilledInButNeitherCheckedNorSaved() {
        show(notAIza)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("This doesn't look like a Gemini key. Check it, then tap Save key.").assertExists() }
        assertEquals(0, server.requestCount)
        assertEquals(null, store.value)
    }

    @Test
    fun anUncheckablePasteDoesNotReplaceASavedKey() {
        store.value = oldKey
        server.close()
        show(fakeKey)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("Couldn't reach Gemini to check it. Tap Save key to keep it anyway.").assertExists() }
        assertEquals(oldKey, store.value)
    }

    @Test
    fun withNoKeySavedAnUncheckablePasteIsKeptLikeSaveKeyDoes() {
        server.close()
        show(fakeKey)
        compose.onNodeWithText("Paste").tap()
        eventually { compose.onNodeWithText("✓ Saved. Couldn't reach Gemini to check it", substring = true).assertExists() }
        assertEquals(fakeKey, store.value)
    }

    @Test
    fun theButtonsAreOffAsSoonAsAPasteStartsAndTheKeyIsCheckedOnce() {
        server.enqueue(MockResponse.Builder().code(200).body("""{"models":[]}""").headersDelay(1, TimeUnit.SECONDS).build())
        show(fakeKey)
        compose.onNodeWithText("Paste").tap()
        compose.onNodeWithText("Paste").assertIsNotEnabled()
        compose.onNodeWithText("Save key").assertIsNotEnabled()
        eventually { compose.onNodeWithText("✓ Key works and is saved").assertExists() }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun withNoBrowserGetAFreeKeyShowsWhereToGo() {
        val noBrowser = object : UriHandler {
            override fun openUri(uri: String) = throw IllegalArgumentException("Can't open $uri.")
        }
        show(null, noBrowser)
        compose.onNodeWithText("Get a free key", substring = true).tap()
        compose.onNodeWithText("Open aistudio.google.com/apikey in a browser.").assertExists()
    }
}
