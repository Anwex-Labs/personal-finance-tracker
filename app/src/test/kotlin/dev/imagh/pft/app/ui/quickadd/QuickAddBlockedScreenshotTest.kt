package dev.imagh.pft.app.ui.quickadd

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LIGHT = "w393dp-h851dp-notnight-xxhdpi"
private const val DARK = "w393dp-h851dp-night-xxhdpi"

/**
 * Golden screenshots of what quick add shows when it cannot offer the form (PFT-H1d), on a phone-sized xxhdpi screen
 * with the committed default scheme (dynamic colour off): each of its two messages, in light and dark. The screen
 * holds no data, so there are no fixtures. `QuickAddActivityTest` carries correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*QuickAddBlockedScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LIGHT)
class QuickAddBlockedScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun capture(
        name: String,
        @StringRes message: Int,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    QuickAddBlockedScreen(message, onClose = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun needsSetupLight() = capture("quick-add-needs-setup-light", R.string.quick_add_needs_setup)

    @Test
    @Config(qualifiers = DARK)
    fun needsSetupDark() = capture("quick-add-needs-setup-dark", R.string.quick_add_needs_setup)

    @Test
    fun needsScreenLockLight() = capture("quick-add-needs-screen-lock-light", R.string.quick_add_needs_screen_lock)

    @Test
    @Config(qualifiers = DARK)
    fun needsScreenLockDark() = capture("quick-add-needs-screen-lock-dark", R.string.quick_add_needs_screen_lock)
}
