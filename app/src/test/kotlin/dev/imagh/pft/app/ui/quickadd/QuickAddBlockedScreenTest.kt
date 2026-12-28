package dev.imagh.pft.app.ui.quickadd

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The text colour of the blocked quick-add screen, hosted as `QuickAddActivity` hosts it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-night-xxhdpi")
class QuickAddBlockedScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    @Test
    fun `in the dark theme the message is drawn in onSurfaceVariant`() {
        var expected = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                expected = MaterialTheme.colorScheme.onSurfaceVariant
                Surface(Modifier.fillMaxSize(), color = PftTheme.surfaces.canvas) {
                    QuickAddBlockedScreen(R.string.quick_add_needs_setup, onClose = {})
                }
            }
        }

        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNode(hasText("finish setting up", substring = true))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val drawn = layouts.single().layoutInput.style
        drawn.color shouldBe expected
    }
}
