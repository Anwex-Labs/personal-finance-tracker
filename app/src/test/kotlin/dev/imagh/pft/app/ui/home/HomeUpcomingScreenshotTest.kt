package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.rule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RuleKind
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
 * Golden screenshots of Home with the **Upcoming** section (slice E E4f, plan ED15) in light and dark, on a tall
 * 393x1100dp xxhdpi screen with the committed default scheme: the card and quick actions, then "Upcoming" with an
 * overdue rent (chip), a Netflix subscription due in three days and a groceries box due in four, "See all (4)" because
 * a fourth date waits, and one recent entry under it. Hand-built state, no database. Fake data only. Home with no
 * Upcoming section is unchanged and stays covered by `HomeDashboardScreenshotTest`.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*HomeUpcomingScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class HomeUpcomingScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val rent =
        DueItem(rule("Rent", categoryId = null), LocalDate.of(2026, 12, 1), overdue = true, blocked = false)
    private val netflix =
        DueItem(
            rule("Netflix", kind = RuleKind.SUBSCRIPTION, rupees = 649, categoryId = null),
            LocalDate.of(2026, 12, 11),
            overdue = false,
            blocked = false,
        )
    private val box =
        DueItem(
            rule("Groceries box", rupees = 2_400, categoryId = "c-groceries"),
            LocalDate.of(2026, 12, 12),
            overdue = false,
            blocked = false,
        )

    private val recent =
        single(
            txn("g-1", amount = 18_000, title = "Chai Point", occurredAt = Instant.parse("2026-12-08T04:00:00Z")),
            line("g-1", amount = 18_000, category = groceries),
        )

    private val state =
        HomeUiState(
            loaded = true,
            userName = "Akash Gupta",
            greeting = Greeting.MORNING,
            month = YearMonth.of(2026, 12),
            today = LocalDate.of(2026, 12, 8),
            totals = Totals(expense = Paise(42_180_00), income = Paise(1_80_000_00)),
            recent = listOf(DayEntries(LocalDate.of(2026, 12, 8), listOf(recent), Paise.ZERO)),
            names = names,
            upcoming = UpcomingState(listOf(rent, netflix, box), total = 4),
        )

    private fun capture(name: String) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    HomeScreen(
                        state,
                        HomeNavigation(
                            onAdd = {},
                            onOpen = {},
                            onSeeAll = {},
                            onOpenBudget = {},
                            onOpenBudgets = {},
                            upcoming = UpcomingNavigation({}, {}),
                        ),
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
    fun homeUpcomingLight() = capture("home-upcoming-light")

    @Test
    @Config(qualifiers = "+night")
    fun homeUpcomingDark() = capture("home-upcoming-dark")
}
