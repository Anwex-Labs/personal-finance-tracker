package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.AccountId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the loan form in schedule mode (slice F6c): an existing loan opened only to give it an EMI
 * schedule, on a 393x1400dp xxhdpi screen with the committed default scheme (dynamic colour off). The loan is shown
 * as read-only facts with the schedule section and its preview under them (light and dark), and the sentence that
 * replaces the preview when the first EMI to track is too long ago. Fake data only; today is 8 Dec 2026.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanEditScheduleScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-notnight-xxhdpi")
class LoanEditScheduleScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val hdfc = AccountId("a-hdfc")

    private val home =
        LoanEditUiState(
            editing = true,
            loaded = true,
            lender = FieldState("HDFC Bank"),
            name = FieldState("Home loan"),
            emiAmount = FieldState("25,000.00"),
            firstEmiOn = LocalDate.of(2023, 1, 5),
            tenure = FieldState("240"),
            emisPaid = FieldState("36"),
            principal = FieldState("50,00,000.00"),
            rate = FieldState("8.55"),
            fragment = FieldState("1234"),
            tracking = true,
            accountId = hdfc,
            accountNames = mapOf(hdfc to "HDFC Savings"),
            today = LocalDate.of(2026, 12, 8),
            scheduleMode = true,
        )

    private fun capture(
        name: String,
        state: LoanEditUiState,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    // The real host supplies the content colour that FactLine's value text inherits; this Surface
                    // (a canvas colour that is not a scheme colour) does not, so text would be black in dark.
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        LoanEditScreen(state, LoanEditActions(onChange = {}, save = {}), onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun scheduleLight() = capture("loan-edit-schedule-light", home)

    @Test
    @Config(qualifiers = "w393dp-h1400dp-night-xxhdpi")
    fun scheduleDark() = capture("loan-edit-schedule-dark", home)

    @Test
    fun tooOldLight() {
        val tooOld = home.copy(firstEmiOn = LocalDate.of(2025, 1, 5), emisPaid = FieldState("0"))
        capture("loan-edit-schedule-too-old-light", tooOld)
    }
}
