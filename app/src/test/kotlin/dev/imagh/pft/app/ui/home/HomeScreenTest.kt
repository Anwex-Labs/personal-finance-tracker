package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.LocalTabBarClearance
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/**
 * The stateless Home screen, rendered from fake state: the greeting header (the word the state names and the
 * user's name, nothing before the first read, no bell or gear, a decorative avatar), the caller's header
 * actions, the balance card (this month's spend as the hero, In and Out as words; alone, with no pager, while no budget
 * is pinned), the quick actions (exactly Expense, Income, Transfer and Budgets), and the empty recent list. Rows under
 * day headers are covered end to end by `HomeFlowTest`, with real data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class HomeScreenTest {
    private companion object {
        val NOVEMBER: YearMonth = YearMonth.of(2026, 11)
        val SPENT_220_EARNED_4000 = Totals(expense = Paise(22_000), income = Paise(400_000))
        val LOADED =
            HomeUiState(
                loaded = true,
                userName = "Akash Gupta",
                greeting = Greeting.MORNING,
                month = NOVEMBER,
                today = LocalDate.of(2026, 11, 15),
                totals = SPENT_220_EARNED_4000,
            )
        val BAR_CLEARANCE = 120.dp
        const val SHORT_WINDOW = "w393dp-h500dp-xxhdpi"
    }

    @get:Rule
    val compose = HostedComposeRule()

    private val added = mutableListOf<TransactionType>()
    private var seeAll = 0
    private var budgets = 0

    private fun show(
        state: HomeUiState = LOADED,
        clearance: Dp = 0.dp,
        actions: @Composable RowScope.() -> Unit = {},
    ) = compose.setContent {
        PftTheme(ThemePrefs(dynamicColor = false)) {
            CompositionLocalProvider(LocalTabBarClearance provides clearance) {
                HomeScreen(
                    state,
                    HomeNavigation(
                        onAdd = { added += it },
                        onOpen = {},
                        onSeeAll = { seeAll++ },
                        onOpenBudget = {},
                        onOpenBudgets = { budgets++ },
                        upcoming = UpcomingNavigation({}, {}),
                    ),
                    onOpenDue = {},
                    actions = actions,
                )
            }
        }
    }

    /** Budget words other than the Budgets quick action's own label (D4h), which is always there. */
    private fun budgetWords() =
        compose
            .onAllNodes(hasText("budget", substring = true, ignoreCase = true) and !hasText("Budgets"))
            .fetchSemanticsNodes()
            .size shouldBe 0

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun described(text: String) = compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().size

    /** The labels of every button on screen, top to bottom, then left to right. */
    private fun buttonLabels(): List<String> =
        compose
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .fetchSemanticsNodes()
            .sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left }))
            .map { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .joinToString { it.text }
            }

    @Test
    fun `once loaded it shows the greeting and the name, each once`() {
        show()

        compose.onNodeWithText("Good morning").assertIsDisplayed()
        compose.onNodeWithText("Akash Gupta").assertIsDisplayed()
        count("Good morning") shouldBe 1
        count("Akash Gupta") shouldBe 1
    }

    @Test
    fun `the greeting is the word the state names`() {
        show(LOADED.copy(greeting = Greeting.EVENING))

        compose.onNodeWithText("Good evening").assertIsDisplayed()
        count("Good morning") shouldBe 0
    }

    @Test
    fun `before the first read nothing of the dashboard shows, not the header, the card or the empty message`() {
        show(HomeUiState())

        listOf(
            "Good morning",
            "AG",
            "Home",
            "Spent this month",
            "Recent transactions",
            "No transactions yet",
            "Expense",
            "Income",
            "Transfer",
            "Add transaction",
        ).forEach { count(it) shouldBe 0 }
    }

    @Test
    fun `the avatar initials are decorative, so the name is the only spoken label`() {
        show()

        compose.onNodeWithText("AG", useUnmergedTree = true).assertIsDisplayed()
        // The merged tree has no node with the initials: the avatar is cleared from semantics.
        count("AG") shouldBe 0
    }

    @Test
    fun `there is no bell, no gear, no More button and no attribution line`() {
        show()

        listOf("Notifications", "Settings", "More").forEach { described(it) shouldBe 0 }
        // "<name> · <phone>" is the More tab's subtitle; the card's own "Household · November" has a dot too.
        compose.onAllNodesWithText("Akash Gupta ·", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `header actions given by the caller are drawn in the header`() {
        show(actions = { Text("extra action") })

        compose.onNodeWithText("extra action").assertIsDisplayed()
    }

    @Test
    fun `the card titles the month and shows this month's spend as the hero, spoken as an expense`() {
        show()

        compose.onNodeWithText("Household · November").assertIsDisplayed()
        compose.onNodeWithText("Spent this month").assertIsDisplayed()
        described("Expense, ₹220.00") shouldBe 1
    }

    @Test
    fun `In and Out are words beside their figures, the unsigned income and expense`() {
        show()

        compose.onNode(hasText("In") and hasText("₹4,000.00")).assertIsDisplayed()
        compose.onNode(hasText("Out") and hasText("₹220.00")).assertIsDisplayed()
    }

    @Test
    fun `with no pinned budget the month card is alone, with no pager, no dots and no budget words`() {
        show()

        budgetWords()
        compose.onAllNodesWithText("days left", substring = true).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithTag(HomeCardTags.PAGER).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithTag(HomeCardTags.INDICATOR).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `with nothing recorded the card shows zero and the recent list says so, with an Add action`() {
        show(LOADED.copy(totals = Totals(Paise.ZERO, Paise.ZERO)))

        described("Expense, ₹0.00") shouldBe 1
        compose.onNodeWithText("Recent transactions").assertIsDisplayed()
        compose.onNodeWithText("No transactions yet").assertIsDisplayed()
        compose.onNodeWithText("Add transaction").assertIsDisplayed()
    }

    @Test
    fun `the empty state's Add opens a new expense`() {
        show()

        compose.onNodeWithText("Add transaction").performClick()

        added shouldBe listOf(TransactionType.EXPENSE)
    }

    @Test
    fun `the buttons are exactly Expense, Income, Transfer, Budgets and the empty Add, with no See all`() {
        show()

        buttonLabels() shouldBe listOf("Expense", "Income", "Transfer", "Budgets", "Add transaction")
        count("See all") shouldBe 0
    }

    @Test
    fun `the Budgets quick action asks to open the Budgets tab once`() {
        show()

        compose.onNode(hasText("Budgets") and hasClickAction()).performClick()

        budgets shouldBe 1
    }

    @Test
    fun `each quick action opens a new entry of its own type`() {
        show()

        compose.onNode(hasText("Income") and hasClickAction()).performClick()
        compose.onNode(hasText("Transfer") and hasClickAction()).performClick()
        compose.onNode(hasText("Expense") and hasClickAction()).performClick()

        added shouldBe listOf(TransactionType.INCOME, TransactionType.TRANSFER, TransactionType.EXPENSE)
        seeAll shouldBe 0
    }

    @Test
    @Config(qualifiers = SHORT_WINDOW)
    fun `the last item scrolls clear of the tab bar's clearance`() {
        var density = 1f
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalTabBarClearance provides BAR_CLEARANCE) {
                    HomeScreen(
                        LOADED,
                        HomeNavigation(onAdd = {
                        }, onOpen = {
                        }, onSeeAll = {
                        }, onOpenBudget = {}, onOpenBudgets = {}, upcoming = UpcomingNavigation({}, {})),
                        onOpenDue = {},
                    )
                }
            }
        }
        // Swipe up past the end: whatever is left below the Add button is the clearance.
        repeat(3) {
            compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
            compose.waitForIdle()
        }

        val bottom =
            compose
                .onNodeWithText("Add transaction")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val barTop = (500f - BAR_CLEARANCE.value) * density
        assertTrue("the Add button ends at $bottom, under the bar that starts at $barTop", bottom <= barTop)
    }
}
