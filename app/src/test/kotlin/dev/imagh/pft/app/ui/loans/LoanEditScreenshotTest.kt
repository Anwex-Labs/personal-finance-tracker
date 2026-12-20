package dev.imagh.pft.app.ui.loans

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
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the loan form (slice F6b) on a 393x2000dp xxhdpi screen (tall enough for the whole form,
 * schedule section and preview line included) with the committed default scheme (dynamic colour off): a new empty
 * loan, a new filled loan with the schedule on and "Ask me first" (the preview says how many past EMIs wait), the
 * same with "Add automatically", a new loan with the schedule switched off, a new loan with an error under several
 * fields, an existing loan with a schedule (its first EMI and EMIs paid as read-only facts, the switch on and
 * disabled), an existing loan without one (no schedule section), and the filled and error forms in dark and at 200%
 * text. Fake data only: "HDFC Bank", "Home loan" and the amounts are made up; today is 8 Dec 2026.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanEditScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden. `LoanEditScreenTest` carries
 * correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class LoanEditScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val hdfc = AccountId("a-hdfc")
    private val accountNames = mapOf(hdfc to "HDFC")

    private val loaded =
        LoanEditUiState(
            loaded = true,
            today = LocalDate.of(2026, 12, 8),
            firstEmiOn = LocalDate.of(2026, 12, 8),
            accountNames = accountNames,
        )

    private val filled =
        loaded.copy(
            lender = FieldState("HDFC Bank"),
            name = FieldState("Home loan"),
            emiAmount = FieldState("25,000"),
            firstEmiOn = LocalDate.of(2023, 1, 5),
            tenure = FieldState("240"),
            emisPaid = FieldState("36"),
            accountId = hdfc,
            mode = RuleMode.CONFIRM,
        )

    private val auto = filled.copy(mode = RuleMode.AUTO)

    private val scheduleOff = filled.copy(tracking = false, accountId = null)

    private val errors =
        loaded.copy(
            lender = FieldState("", FieldError.Required),
            emiAmount = FieldState("25,000"),
            firstEmiOn = LocalDate.of(2023, 1, 5),
            tenure = FieldState("601", FieldError.OutOfRange(1, MAX_TENURE)),
            emisPaid = FieldState("0", FieldError.SetEmisPaid),
            rate = FieldState("8.555", FieldError.InvalidRate),
            fragment = FieldState("12a4", FieldError.InvalidLastFour),
            accountError = FieldError.Required,
        )

    private val edit = filled.copy(editing = true, accountId = hdfc)

    private val editNoSchedule = filled.copy(editing = true, tracking = false, accountId = null)

    private fun capture(
        name: String,
        state: LoanEditUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        LoanEditScreen(state, LoanEditActions(onChange = {}, save = {}), onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun emptyLight() = capture("loan-edit-empty-light", loaded)

    @Test
    @Config(qualifiers = "+notnight")
    fun confirmLight() = capture("loan-edit-confirm-light", filled)

    @Test
    @Config(qualifiers = "+night")
    fun confirmDark() = capture("loan-edit-confirm-dark", filled)

    @Test
    @Config(qualifiers = "w393dp-h3600dp-notnight-xxhdpi")
    fun confirmLargeTextLight() = capture("loan-edit-confirm-large-text-light", filled, fontScale = 2f)

    @Test
    @Config(qualifiers = "+notnight")
    fun autoLight() = capture("loan-edit-auto-light", auto)

    @Test
    @Config(qualifiers = "+notnight")
    fun scheduleOffLight() = capture("loan-edit-schedule-off-light", scheduleOff)

    @Test
    @Config(qualifiers = "+notnight")
    fun errorsLight() = capture("loan-edit-errors-light", errors)

    @Test
    @Config(qualifiers = "+night")
    fun errorsDark() = capture("loan-edit-errors-dark", errors)

    @Test
    @Config(qualifiers = "w393dp-h3600dp-notnight-xxhdpi")
    fun errorsLargeTextLight() = capture("loan-edit-errors-large-text-light", errors, fontScale = 2f)

    @Test
    @Config(qualifiers = "+notnight")
    fun editLight() = capture("loan-edit-edit-light", edit)

    @Test
    @Config(qualifiers = "+notnight")
    fun editNoScheduleLight() = capture("loan-edit-edit-no-schedule-light", editNoSchedule)

    private companion object {
        const val MAX_TENURE = 600
    }
}
