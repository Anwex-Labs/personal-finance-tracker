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
import dev.imagh.pft.ledger.audit.AuditAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the loan detail's History section (slice F6d) on a tall xxhdpi screen with the committed
 * default scheme (dynamic colour off): a home loan that was created, had its EMI raised, was closed and was reopened,
 * in light, dark and at 200% text. A new class of its own, so recording it touches no other golden (the earlier
 * `LoanDetailScreenshotTest` goldens are built without audit rows and so draw no History). Fake data only; today is
 * 8 Dec 2026 and the moments read in UTC. `LoanHistoryFlowTest` carries correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanHistoryScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-notnight-xxhdpi")
class LoanHistoryScreenshotTest {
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

    private val home = loan(fragment = "4321", before = 36, principalRupees = 5_000_000, rateBps = 855)

    /** An edit row of the loan, [at] a day in Nov or Dec 2026. */
    private fun update(
        id: String,
        at: String,
        field: String,
        change: Pair<String?, String?>,
    ) = LoanHistoryFixtures.loan(id, "${at}T06:00:00Z", AuditAction.UPDATE, field to change)

    /** Created, the EMI raised, closed and reopened: four rows, written in this order. */
    private val history =
        LoanHistoryRead(
            listOf(
                LoanHistoryFixtures.created(id = "e1", at = "2026-11-01T06:00:00Z"),
                update("e2", "2026-11-20", "emi_amount", "2450000" to "2500000"),
                update("e3", "2026-12-01", "closed_on", null to "2026-12-01"),
                update("e4", "2026-12-05", "closed_on", "2026-12-01" to null),
            ),
            LoanHistoryFixtures.names,
        )

    private val shown =
        read(
            home,
            paid = 48,
            emis = listOf(entry("t-dec", LocalDate.of(2026, 12, 5))),
            emiCount = 12,
        ).copy(history = history)

    /**
     * The same loan with its first two rows only (Created, the EMI raised): at 200% text the whole history is a
     * golden over the 500 KB limit of the large-file hook, and these two rows hold the long wrapping lines.
     */
    private val shortHistory = shown.copy(history = LoanHistoryRead(history.entries.take(2), history.names))

    private fun capture(
        name: String,
        fontScale: Float = 1f,
        read: LoanDetailRead = shown,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        val state = LoanDetailUiState(loaded = true, today = LocalDate.of(2026, 12, 8), read = read)
                        LoanDetailScreen(state, actions, snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun historyLight() = capture("loan-detail-history-light")

    @Test
    @Config(qualifiers = "w393dp-h2000dp-night-xxhdpi")
    fun historyDark() = capture("loan-detail-history-dark")

    @Test
    @Config(qualifiers = "w393dp-h2800dp-notnight-xxhdpi")
    fun historyLargeTextLight() = capture("loan-detail-history-large-text-light", fontScale = 2f, read = shortHistory)
}
