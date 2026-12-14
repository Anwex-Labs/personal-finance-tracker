package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.app.ui.transactions.EntryFixtures.salary
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.transfer
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Golden screenshots of the whole Home dashboard (slice C C4d) in light and dark, on a tall 393x1100dp xxhdpi screen
 * (so every section shows) with the committed default scheme (dynamic colour off, so the goldens are deterministic):
 * the greeting header, the balance card (no budget meter), the three quick actions, and "Recent transactions" with
 * "See all" over four entries under three day headers that carry no totals. Hand-built entries, no database. Fake
 * data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*HomeDashboardScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class HomeDashboardScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun instant(
        day: Int,
        hour: Int,
    ): Instant = Instant.parse("2026-11-%02dT%02d:00:00Z".format(day, hour))

    private fun recent(): List<DayEntries> {
        val salaryEntry =
            single(
                txn("s-1", TransactionType.INCOME, 1_20_000_00, title = "Acme Payroll", occurredAt = instant(15, 3)),
                line("s-1", amount = 1_20_000_00, category = salary),
            )
        val basket =
            single(
                txn("g-1", amount = 48_600, title = "Big Basket", occurredAt = instant(15, 6)),
                line("g-1", amount = 48_600, category = groceries, tags = setOf("t-b")),
            )
        val bill = transfer("Card bill", 5_000_00, instant(14, 4))
        val swiggy =
            single(
                txn("d-1", amount = 32_000, title = "Swiggy", state = TxnState.UNVERIFIED, occurredAt = instant(12, 9)),
                line("d-1", amount = 32_000, category = dining, tags = setOf("t-c")),
            )
        return listOf(
            DayEntries(LocalDate.of(2026, 11, 15), listOf(basket, salaryEntry), Paise.ZERO),
            DayEntries(LocalDate.of(2026, 11, 14), listOf(bill), Paise.ZERO),
            DayEntries(LocalDate.of(2026, 11, 12), listOf(swiggy), Paise.ZERO),
        )
    }

    private val state =
        HomeUiState(
            loaded = true,
            userName = "Akash Gupta",
            greeting = Greeting.MORNING,
            month = YearMonth.of(2026, 11),
            today = LocalDate.of(2026, 11, 15),
            totals = Totals(expense = Paise(1_248_650), income = Paise(1_20_000_00)),
            recent = recent(),
            names = names,
        )

    private fun capture(name: String) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    HomeScreen(
                        state,
                        HomeNavigation(onAdd = {
                        }, onOpen = {
                        }, onSeeAll = {
                        }, onOpenBudget = {}, onOpenBudgets = {}, upcoming = UpcomingNavigation({}, {})),
                        onOpenDue = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun homeDashboardLight() = capture("home-dashboard-light")

    @Test
    @Config(qualifiers = "+night")
    fun homeDashboardDark() = capture("home-dashboard-dark")
}
