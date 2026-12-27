package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the goal form (slice G5b) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off): a new goal in light and dark (every field empty, "Not set" for the date, the line under
 * "Already saved"), an existing goal being edited (every field filled, with the button that clears the date), one with
 * a refused name and target, and the filled form at 200% text on a 1100dp screen. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*GoalEditScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden. `GoalEditScreenTest` and
 * `GoalEditFlowTest` carry correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalEditScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val create = GoalEditUiState(loaded = true)

    private val edit =
        create.copy(
            editing = true,
            name = FieldState("Emergency fund"),
            target = FieldState("1,00,000.00"),
            targetDate = LocalDate.of(2027, 3, 31),
            savedBefore = FieldState("40,000.00"),
        )

    private val errors =
        edit.copy(
            name = FieldState("Goa trip", FieldError.Duplicate),
            target = FieldState("0", FieldError.InvalidAmount),
        )

    private fun capture(
        name: String,
        state: GoalEditUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        GoalEditScreen(
                            state,
                            GoalEditActions(onChange = {}, save = {}),
                            today = LocalDate.of(2026, 12, 8),
                            onBack = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun createLight() = capture("goal-edit-create-light", create)

    @Test
    @Config(qualifiers = "+night")
    fun createDark() = capture("goal-edit-create-dark", create)

    @Test
    @Config(qualifiers = "+notnight")
    fun editLight() = capture("goal-edit-edit-light", edit)

    @Test
    @Config(qualifiers = "+night")
    fun errorsDark() = capture("goal-edit-errors-dark", errors)

    @Test
    @Config(qualifiers = "w393dp-h1100dp-notnight-xxhdpi")
    fun editLargeTextLight() = capture("goal-edit-edit-large-text-light", edit, fontScale = 2f)
}
