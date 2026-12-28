package dev.imagh.pft.app.ui.startup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.TextLayoutResult
import dev.imagh.pft.app.security.DbKeyUnavailable.Reason
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The fail-closed screen shown when the data cannot be opened: a plain explanation, the warning, and
 * a fixed code, and nothing else. Two consumers: the key variant (A4b) and the inconsistent-identity
 * variant (A5). It never shows paths, key material, names or the underlying exception.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class DataUnavailableScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun show(reason: Reason) =
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                DataUnavailableScreen(DataUnavailableCause.KeyUnavailable(reason))
            }
        }

    private fun showIdentityCorrupt() =
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                DataUnavailableScreen(DataUnavailableCause.IdentityCorrupt)
            }
        }

    /** Hosted as the two activities host it: the canvas is no M3 colour role, so it gives no content colour. */
    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xxhdpi")
    fun `in the dark theme the title, explanation and warning are drawn in onSurface`() {
        var onSurface = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                onSurface = MaterialTheme.colorScheme.onSurface
                Surface(Modifier.fillMaxSize(), color = PftTheme.surfaces.canvas) {
                    DataUnavailableScreen(DataUnavailableCause.IdentityCorrupt)
                }
            }
        }

        listOf("Your data can't be opened", "who uses this phone", "uninstall it").forEach { text ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNode(hasText(text, substring = true))
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val drawn = layouts.single().layoutInput.style
            withClue(text) { drawn.color shouldBe onSurface }
        }
    }

    @Test
    fun `the key variant says the data is safe and shows the reason code`() {
        show(Reason.KEK_MISSING)

        compose.onNodeWithText("Your data can't be opened").assertIsDisplayed()
        compose.onNodeWithText("Code: KEK_MISSING").assertIsDisplayed()
        compose.onNode(hasText("could not get the key", substring = true)).assertIsDisplayed()
        compose.onNode(hasText("has not been changed or deleted", substring = true)).assertIsDisplayed()
    }

    @Test
    fun `the identity variant has the same title and warning, its own explanation and its own code`() {
        showIdentityCorrupt()

        compose.onNodeWithText("Your data can't be opened").assertIsDisplayed()
        compose.onNodeWithText("Code: IDENTITY_CORRUPT").assertIsDisplayed()
        compose.onNode(hasText("who uses this phone", substring = true)).assertIsDisplayed()
        compose.onNode(hasText("has not been changed or deleted", substring = true)).assertIsDisplayed()
        compose
            .onNode(hasText("clear the app's storage or uninstall it", substring = true, ignoreCase = true))
            .assertIsDisplayed()
    }

    @Test
    fun `the identity variant does not show the key explanation`() {
        showIdentityCorrupt()

        compose.onRoot().printToString() shouldNotContain "could not get the key"
    }

    @Test
    fun `each cause carries its own fixed code, derived from an enum name or a constant`() {
        DataUnavailableCause.KeyUnavailable(Reason.KEY_FILE_IO).code shouldBe "KEY_FILE_IO"
        DataUnavailableCause.IdentityCorrupt.code shouldBe "IDENTITY_CORRUPT"
    }

    @Test
    fun `a failed start shows neither the path nor the payee of the exception behind it`() {
        val failure = IllegalStateException("/data/user/0/dev.imagh.pft/databases/pft.db: paid Ramesh")
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                DataUnavailableScreen(DataUnavailableCause.StartFailed(StartFailure.of(failure)))
            }
        }

        val shown = compose.onRoot().printToString()
        shown shouldContain "Code: START_FAILED"
        shown shouldNotContain "Ramesh"
        shown shouldNotContain "/data/"
        shown shouldNotContain "Exception"
    }

    @Test
    fun `each start failure has its own name as its code and its own explanation`() {
        val causes = StartFailure.entries.map { DataUnavailableCause.StartFailed(it) }

        causes.map { it.code }.toSet() shouldBe setOf("BACKUP_FAILED", "DATABASE_UNOPENABLE", "START_FAILED")
        causes.map { it.explanation }.toSet().size shouldBe causes.size
    }

    @Test
    fun `it warns against clearing storage or uninstalling`() {
        show(Reason.KEY_FILE_MISSING)

        compose
            .onNode(hasText("clear the app's storage or uninstall it", substring = true, ignoreCase = true))
            .assertIsDisplayed()
    }

    @Test
    fun `it shows no path, key or exception detail`() {
        show(Reason.KEY_FILE_AUTH_FAILED)

        val shown = compose.onRoot().printToString()
        shown shouldNotContain "/data/"
        shown shouldNotContain ".bin"
        shown shouldNotContain "pft_db"
        shown shouldNotContain "Exception"
    }

    @Test
    fun `the code is shown exactly as given`() {
        show(Reason.KEY_FILE_AUTH_FAILED)

        compose.onNodeWithText("Code: KEY_FILE_AUTH_FAILED").assertIsDisplayed()
    }
}
