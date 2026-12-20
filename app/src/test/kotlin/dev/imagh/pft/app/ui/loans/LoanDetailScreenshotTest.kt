package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.loans.LoanFixtures.entry
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.read
import dev.imagh.pft.app.ui.recurring.RecurringActions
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
 * Golden screenshots of the loan detail (slice F6c) on a 393x1500dp xxhdpi screen with the committed default scheme
 * (dynamic colour off), tall enough for the whole page: an open home loan with a schedule (light, dark and at 200%
 * text), one with no schedule, a closed one, an all-paid one with its Close loan row, one with no tenure, and one with
 * a converted purchase. Fake data only ("HDFC Bank", "Home loan" and the amounts are made up); today is 8 Dec 2026.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanDetailScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden. `LoanDetailScreenTest` carries
 * correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1500dp-notnight-xxhdpi")
class LoanDetailScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val actions =
        LoanDetailActions(
            onBack = {},
            onEdit = {},
            onOpenTransaction = {},
            onOpenSheet = {},
            onAction = {},
            sheet = RecurringActions(openDue = {}, changeSheet = {}, dismissSheet = {}, confirm = {}, skip = {}),
        )

    /** The newest three of 12 EMIs paid in the app (Jan to Dec 2026), the rest counted as "and 9 earlier". */
    private val recent =
        listOf(
            entry("t-dec", LocalDate.of(2026, 12, 5)),
            entry("t-nov", LocalDate.of(2026, 11, 5)),
            entry("t-oct", LocalDate.of(2026, 10, 5)),
        )

    private val home = loan(fragment = "1234", before = 36, principalRupees = 5_000_000, rateBps = 855)

    /** A purchase converted into [home], so its row carries the "Converted to EMI" chip as in the app. */
    private val phone =
        entry("t-phone", LocalDate.of(2026, 3, 14), rupees = 72_000, title = "Phone", convertedBy = home.meta.id)

    private val homeRead = read(home, paid = 48, emis = recent, emiCount = 12)

    private fun capture(
        name: String,
        shown: LoanDetailRead,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        val state = LoanDetailUiState(loaded = true, today = LocalDate.of(2026, 12, 8), read = shown)
                        LoanDetailScreen(state, actions, snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun scheduleLight() = capture("loan-detail-schedule-light", homeRead)

    @Test
    @Config(qualifiers = "w393dp-h1500dp-night-xxhdpi")
    fun scheduleDark() = capture("loan-detail-schedule-dark", homeRead)

    @Test
    @Config(qualifiers = "w393dp-h2800dp-notnight-xxhdpi")
    fun scheduleLargeTextLight() = capture("loan-detail-schedule-large-text-light", homeRead, fontScale = 2f)

    @Test
    fun noScheduleLight() =
        capture("loan-detail-no-schedule-light", read(home, paid = 48, emis = recent, emiCount = 12, rule = null))

    @Test
    fun closedLight() {
        val closed = loan(fragment = "1234", before = 36, closedOn = LocalDate.of(2026, 12, 1))
        capture("loan-detail-closed-light", read(closed, paid = 48, emis = recent, emiCount = 12, rule = null))
    }

    @Test
    fun allPaidLight() {
        val done = loan(fragment = "1234", tenure = 48, before = 36)
        capture("loan-detail-all-paid-light", read(done, paid = 48, emis = recent, emiCount = 12, rule = null))
    }

    @Test
    fun noTenureLight() {
        val open = loan(fragment = "1234", tenure = null, before = 36)
        capture("loan-detail-no-tenure-light", read(open, paid = 48, emis = recent, emiCount = 12))
    }

    @Test
    fun convertedLight() {
        val converted = read(home, paid = 48, emis = recent, emiCount = 12, converted = listOf(phone))
        capture("loan-detail-converted-light", converted)
    }
}
