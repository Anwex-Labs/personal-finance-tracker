package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RecurringLists
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.RuleSummary
import dev.imagh.pft.recurring.TemplateRecord
import dev.imagh.pft.recurring.schedule.Frequency
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the Recurring list and its confirm sheet (slice E E4b) on a 393x851dp xxhdpi screen with the
 * committed default scheme (dynamic colour off): two waiting dates (an overdue rent and one due today) over the
 * active rules (a subscription, an income, a transfer with the repeat/transfer glyphs, a biweekly rule) with the
 * paused section collapsed, then expanded on a taller screen; the 200% layout; the confirm sheet over a prefilled
 * amount and day; and a blocked date's sheet with its reason and Edit rule. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*RecurringScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class RecurringScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = RecurringFixtures.today
    private val home = RecurringFixtures.category("c-home", "Home", CategoryColour.AMBER, "sym:home")
    private val groceries = RecurringFixtures.category("c-groc", "Groceries", CategoryColour.OLIVE, "sym:shopping_cart")
    private val shows = RecurringFixtures.category("c-tv", "Entertainment", CategoryColour.VIOLET, "sym:tv")
    private val wages = RecurringFixtures.category("c-wage", "Salary", CategoryColour.TEAL, "sym:work")

    private val rent = RecurringFixtures.rule("Rent", categoryId = "c-home")
    private val box = RecurringFixtures.rule("Groceries box", rupees = 2_400, categoryId = "c-groc")
    private val netflix =
        RecurringFixtures.rule(
            "Netflix",
            kind = RuleKind.SUBSCRIPTION,
            rupees = 649,
            mode = RuleMode.AUTO,
            categoryId = "c-tv",
        )
    private val salary =
        RecurringFixtures.rule(
            "Salary",
            type = TransactionType.INCOME,
            rupees = 180_000,
            mode = RuleMode.AUTO,
            categoryId = "c-wage",
        )
    private val savings =
        RecurringFixtures.rule(
            "Move to savings",
            type = TransactionType.TRANSFER,
            rupees = 10_000,
            mode = RuleMode.AUTO,
        )
    private val gym =
        RecurringFixtures.rule(
            "Gym",
            rupees = 500,
            frequency = Frequency.WEEKLY,
            every = 2,
            categoryId = null,
        )
    private val broadband =
        RecurringFixtures.rule(
            "Broadband",
            rupees = 1_199,
            status = RuleStatus.PAUSED,
            since = LocalDate.of(2026, 11, 3),
            categoryId = "c-home",
        )
    private val prime =
        RecurringFixtures.rule(
            "Prime Video",
            kind = RuleKind.SUBSCRIPTION,
            rupees = 1_499,
            status = RuleStatus.CANCELLED,
            since = LocalDate.of(2026, 11, 9),
            categoryId = "c-tv",
        )

    private val categories = listOf(home, groceries, shows, wages).associateBy { it.meta.id }
    private val january = LocalDate.of(2027, 1, 1)

    private val lists =
        RecurringLists(
            needsYou =
                listOf(
                    DueItem(rent, LocalDate.of(2026, 12, 1), overdue = true, blocked = false),
                    DueItem(box, today, overdue = false, blocked = false),
                ),
            active =
                listOf(
                    RuleSummary(netflix, january),
                    RuleSummary(salary, january),
                    RuleSummary(savings, january),
                    RuleSummary(rent, january),
                    RuleSummary(gym, LocalDate.of(2026, 12, 19)),
                ),
            inactive = listOf(RuleSummary(broadband, null), RuleSummary(prime, null)),
        )

    private val sheet =
        ConfirmSheetState(
            ruleId = rent.meta.id,
            dueDate = LocalDate.of(2026, 12, 1),
            name = "Rent",
            type = TransactionType.EXPENSE,
            amount = FieldState("25,000.00"),
            occurredOn = LocalDate.of(2026, 12, 1),
        )

    private val actions =
        RecurringActions(
            openDue = {},
            changeSheet = {},
            dismissSheet = {},
            confirm = {},
            skip = {},
            add = {},
            open = {},
            editRule = {},
            back = {},
        )

    private fun state(sheet: ConfirmSheetState? = null) =
        RecurringUiState(loaded = true, today = today, lists = lists, categories = categories, sheet = sheet)

    private fun capture(
        name: String,
        fontScale: Float = 1f,
        expandPaused: Boolean = false,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        RecurringScreen(state(), actions, snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        if (expandPaused) {
            compose.onNodeWithText("Paused and cancelled (2)").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun captureSheet(
        name: String,
        shown: ConfirmSheetState,
    ) {
        var canvas = 0
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                RecurringScreen(state(shown), actions, snackbars)
            }
        }
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Skip", background = canvas)
            .captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun listLight() = capture("recurring-list-light")

    @Test
    @Config(qualifiers = "+night")
    fun listDark() = capture("recurring-list-dark")

    @Test
    @Config(qualifiers = "w393dp-h1400dp-notnight-xxhdpi")
    fun listPausedExpandedLight() = capture("recurring-list-paused-light", expandPaused = true)

    @Test
    @Config(qualifiers = "w393dp-h1400dp-night-xxhdpi")
    fun listPausedExpandedDark() = capture("recurring-list-paused-dark", expandPaused = true)

    @Test
    @Config(qualifiers = "w393dp-h1400dp-notnight-xxhdpi")
    fun listLargeTextLight() = capture("recurring-list-large-text-light", fontScale = 2f)

    @Test
    @Config(qualifiers = "+notnight")
    fun confirmSheetLight() = captureSheet("recurring-confirm-sheet-light", sheet)

    @Test
    @Config(qualifiers = "+night")
    fun confirmSheetDark() = captureSheet("recurring-confirm-sheet-dark", sheet)

    @Test
    @Config(qualifiers = "+notnight")
    fun blockedSheetLight() = captureSheet("recurring-confirm-blocked-light", blocked())

    @Test
    @Config(qualifiers = "+night")
    fun blockedSheetDark() = captureSheet("recurring-confirm-blocked-dark", blocked())

    private fun blocked() = sheet.copy(reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED)))
}
