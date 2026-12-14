package dev.imagh.pft.app.ui.home

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.rule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.DueItem
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/**
 * The Upcoming section of the stateless Home screen (slice E E4f, plan ED15), from fake state: drawn only when
 * [UpcomingState.shown], a heading, its "See all" link with the count when dates are hidden, and what a row's tap and
 * the link hand to the caller. The whole path, with real data, is `HomeUpcomingFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class HomeScreenUpcomingTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val rent = DueItem(rule("Rent"), LocalDate.of(2026, 12, 1), overdue = true, blocked = false)
    private val netflix = DueItem(rule("Netflix", rupees = 649), LocalDate.of(2026, 12, 11), false, blocked = false)

    private val opened = mutableListOf<DueItem>()
    private var recurring = 0

    private fun stateOf(upcoming: UpcomingState) =
        HomeUiState(
            loaded = true,
            userName = "Akash Gupta",
            month = YearMonth.of(2026, 12),
            today = LocalDate.of(2026, 12, 8),
            totals = Totals(Paise.ZERO, Paise.ZERO),
            upcoming = upcoming,
        )

    private fun show(upcoming: UpcomingState) =
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                HomeScreen(
                    stateOf(upcoming),
                    HomeNavigation(
                        onAdd = {},
                        onOpen = {},
                        onSeeAll = {},
                        onOpenBudget = {},
                        onOpenBudgets = {},
                        upcoming = UpcomingNavigation(onOpenRecurring = { recurring++ }, onEditRule = {}),
                    ),
                    onOpenDue = { opened += it },
                )
            }
        }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `an empty section draws no title, no rows and no link`() {
        show(UpcomingState())

        compose.onNodeWithText("Recent transactions").assertIsDisplayed()
        count("Upcoming") shouldBe 0
        count("See all") shouldBe 0
    }

    @Test
    fun `the title is a heading and sits above the rows and Recent transactions`() {
        show(UpcomingState(listOf(rent, netflix), total = 2))

        compose
            .onNodeWithText("Upcoming")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val title =
            compose
                .onNodeWithText("Upcoming")
                .fetchSemanticsNode()
                .positionInRoot.y
        val first =
            compose
                .onNodeWithText("Rent")
                .fetchSemanticsNode()
                .positionInRoot.y
        val recent =
            compose
                .onNodeWithText("Recent transactions")
                .fetchSemanticsNode()
                .positionInRoot.y
        (title < first && first < recent) shouldBe true
    }

    @Test
    fun `the link says plain See all when every date is shown`() {
        show(UpcomingState(listOf(rent, netflix), total = 2))
        count("See all") shouldBe 1
        count("See all (2)") shouldBe 0
    }

    @Test
    fun `the link carries the total when more dates wait than rows are shown`() {
        show(UpcomingState(listOf(rent, netflix, rent), total = 4))

        compose.onNodeWithText("See all (4)").assertIsDisplayed()
        count("See all") shouldBe 0
    }

    @Test
    fun `the link is a button of at least 48dp that opens Recurring`() {
        show(UpcomingState(listOf(rent), total = 1))

        val bounds = compose.onNodeWithText("See all").fetchSemanticsNode().touchBoundsInRoot
        val density =
            RuntimeEnvironment
                .getApplication()
                .resources.displayMetrics.density
        (bounds.height >= 48.dp.value * density) shouldBe true
        compose.onNodeWithText("See all").performClick()

        recurring shouldBe 1
    }

    @Test
    fun `tapping a row hands that date to the caller`() {
        show(UpcomingState(listOf(rent, netflix), total = 2))

        compose.onNodeWithText("Netflix").performClick()

        opened shouldBe listOf(netflix)
    }
}
