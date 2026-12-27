package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.goals.GoalFixtures.summary
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.goal.GoalLists
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the Goals list (slice G5a) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off): four active goals (a plain one, one with a target date and unverified money hatched in its
 * meter, one with a date, and a reached one) over a collapsed Archived section, then the dark list with Archived
 * expanded, the empty state, and the 200% layout of the first. Each has the add button (the empty state its "Add goal"
 * button too), and no tab bar (the host draws that). Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*GoalsScreenshotTest'`; verify runs as part of `check`.
 * A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val downPayment =
        summary(name = "Down payment", target = 500_000, saved = 10_000, verifiedBps = 200)
    private val emergency =
        summary(
            saved = 55_000,
            unverified = 4_000,
            by = LocalDate.of(2027, 3, 31),
            verifiedBps = 5_100,
            unverifiedBps = 400,
        )
    private val goa =
        summary(name = "Goa trip", target = 60_000, saved = 18_000, by = LocalDate.of(2027, 5, 31), verifiedBps = 3_000)
    private val laptop =
        summary(
            name = "New laptop",
            target = 80_000,
            saved = 85_000,
            by = LocalDate.of(2027, 1, 31),
            verifiedBps = 10_000,
            reached = true,
        )
    private val gift =
        summary(name = "Wedding gift", target = 25_000, saved = 25_000, verifiedBps = 10_000, reached = true)

    private val lists = GoalLists(active = listOf(downPayment, emergency, goa, laptop), archived = listOf(gift))

    private fun capture(
        name: String,
        shown: GoalLists = lists,
        fontScale: Float = 1f,
        expandArchived: Boolean = false,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        GoalsScreen(GoalsUiState(loaded = true, lists = shown), back = {}, add = {}, open = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        if (expandArchived) {
            compose.onNodeWithText("Archived (1)").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun goalsListLight() = capture("goals-list-light")

    @Test
    @Config(qualifiers = "+night")
    fun goalsListArchivedDark() = capture("goals-list-archived-dark", expandArchived = true)

    @Test
    @Config(qualifiers = "+notnight")
    fun goalsEmptyLight() = capture("goals-empty-light", shown = GoalLists(emptyList(), emptyList()))

    @Test
    @Config(qualifiers = "+notnight")
    fun goalsListLargeTextLight() = capture("goals-list-large-text-light", fontScale = 2f)
}
