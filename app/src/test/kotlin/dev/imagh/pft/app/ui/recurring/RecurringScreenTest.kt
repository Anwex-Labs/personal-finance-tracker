package dev.imagh.pft.app.ui.recurring

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RecurringLists
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.RuleSummary
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The Recurring list drawn from [RecurringUiState] alone (slice E E4b, plan ED16): the sections and their order, the
 * collapsed paused section, what each row says and that it says it once, the add button, and what is not drawn
 * before the first read. Today is 8 Dec 2026; dates read in the test locale (en-US). The confirm sheet is
 * [ConfirmOccurrenceSheetTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = RecurringFixtures.today
    private val opened = mutableListOf<RecurringRuleId>()
    private val sheets = mutableListOf<DueItem>()
    private var added = 0
    private var backs = 0

    private val rent = RecurringFixtures.rule("Rent", mode = RuleMode.CONFIRM)
    private val netflix =
        RecurringFixtures.rule("Netflix", kind = RuleKind.SUBSCRIPTION, rupees = 649, mode = RuleMode.AUTO)
    private val salary = RecurringFixtures.rule("Salary", type = TransactionType.INCOME, rupees = 180_000)
    private val broadband =
        RecurringFixtures.rule("Broadband", status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
    private val prime =
        RecurringFixtures.rule(
            "Prime Video",
            status = RuleStatus.CANCELLED,
            since = LocalDate.of(2026, 11, 9),
        )

    private fun lists(
        needsYou: List<DueItem> = emptyList(),
        active: List<RuleSummary> = emptyList(),
        inactive: List<RuleSummary> = emptyList(),
    ) = RecurringLists(needsYou, active, inactive)

    private fun overdue(
        rule: dev.imagh.pft.recurring.RecurringRule,
        due: LocalDate = LocalDate.of(2026, 12, 1),
    ) = DueItem(rule, due, overdue = due < today, blocked = false)

    private fun show(
        state: RecurringUiState,
        withNavigation: Boolean = true,
    ) {
        val actions =
            RecurringActions(
                openDue = { sheets += it },
                changeSheet = {},
                dismissSheet = {},
                confirm = {},
                skip = {},
                add = if (withNavigation) ({ added++ }) else null,
                open = if (withNavigation) ({ opened += it }) else null,
                editRule = null,
                back = { backs++ },
            )
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                RecurringScreen(state, actions, snackbars)
                SnackbarHost(snackbars)
            }
        }
        compose.waitForIdle()
    }

    private fun loaded(lists: RecurringLists) = RecurringUiState(loaded = true, today = today, lists = lists)

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** How many nodes of the merged tree carry [words] as text. */
    private fun nodesWithText(words: String): Int =
        compose
            .onAllNodes(
                SemanticsMatcher("has the text $words") { node ->
                    node.config
                        .getOrNull(SemanticsProperties.Text)
                        .orEmpty()
                        .any { it.text == words }
                },
            ).fetchSemanticsNodes()
            .size

    @Test
    fun `before the first read nothing is listed and it does not say there are no rules`() {
        show(RecurringUiState(loaded = false))

        compose.onNodeWithText("Recurring").assertIsDisplayed()
        has("No recurring rules yet") shouldBe false
        has("Needs you") shouldBe false
        has("0 active") shouldBe false
    }

    @Test
    fun `once read and empty it says there are no rules and offers to add one`() {
        show(loaded(lists()))

        compose.onNodeWithText("No recurring rules yet").assertIsDisplayed()
        compose.onNodeWithText("Add rule").assertIsDisplayed()
        compose.onNodeWithText("0 active").assertIsDisplayed()
    }

    @Test
    fun `needs you comes first, then active, then the collapsed paused and cancelled section`() {
        show(
            loaded(
                lists(
                    needsYou = listOf(overdue(rent)),
                    active = listOf(RuleSummary(netflix, LocalDate.of(2027, 1, 1)), RuleSummary(salary, null)),
                    inactive = listOf(RuleSummary(broadband, null), RuleSummary(prime, null)),
                ),
            ),
        )

        val order = listOf("Needs you", "Active", "Paused and cancelled (2)")
        order.map(::top) shouldContainExactly order.map(::top).sorted()
        (top("Needs you") < top("Rent") && top("Rent") < top("Active") && top("Active") < top("Netflix")) shouldBe true
        (top("Netflix") < top("Paused and cancelled (2)")) shouldBe true
        compose.onNodeWithText("2 active").assertIsDisplayed()
        // Collapsed: the paused rows are not listed until the header is tapped.
        has("Broadband") shouldBe false
        has("Prime Video") shouldBe false

        compose.onNodeWithText("Paused and cancelled (2)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Broadband").assertIsDisplayed()
        compose.onNodeWithText("Paused since Nov 3").assertIsDisplayed()
        compose.onNodeWithText("Cancelled").assertIsDisplayed()
    }

    @Test
    fun `with nothing waiting there is no needs you section, and with no active rules no active heading`() {
        show(loaded(lists(inactive = listOf(RuleSummary(broadband, null)))))

        has("Needs you") shouldBe false
        has("Active") shouldBe false
        compose.onNodeWithText("Paused and cancelled (1)").assertIsDisplayed()
    }

    @Test
    fun `a date waiting on a paused rule is under Needs you, with no Active heading over nothing`() {
        show(loaded(lists(needsYou = listOf(overdue(broadband)), inactive = listOf(RuleSummary(broadband, null)))))

        compose.onNodeWithText("Needs you").assertIsDisplayed()
        has("Active") shouldBe false
        compose.onNodeWithText("Paused and cancelled (1)").assertIsDisplayed()
        has("No recurring rules yet") shouldBe false
    }

    @Test
    fun `a waiting date shows its due day, an Overdue chip and the amount with the sign of its type`() {
        show(loaded(lists(needsYou = listOf(overdue(rent), overdue(salary, today)))))

        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        compose.onNodeWithText("Overdue").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 8").assertIsDisplayed()
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("−₹25,000.00", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("+₹1,80,000.00", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an active subscription shows its badge, its schedule line and its amount`() {
        show(loaded(lists(active = listOf(RuleSummary(netflix, LocalDate.of(2027, 1, 1))))))

        compose.onNodeWithText("Netflix", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Subscription", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Every month · next Jan 1, 2027 · adds automatically").assertIsDisplayed()
        compose.onNodeWithText("−₹649.00", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a waiting date row says its name, its due state and its amount once`() {
        show(loaded(lists(needsYou = listOf(overdue(rent)))))

        nodesWithText("Rent") shouldBe 1
        nodesWithText("Overdue") shouldBe 1
        nodesWithText("Due Dec 1") shouldBe 1
        // The amount is the one node whose description carries it (the row's own text does not repeat it).
        compose
            .onAllNodesWithContentDescription("₹25,000.00", substring = true, useUnmergedTree = true)
            .assertCountEquals(1)
        // The leading glyph is silent: it speaks no second "Rent" or category word.
        compose.onAllNodesWithContentDescription("Rent", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `tapping a waiting date asks to open its sheet and tapping an active row opens the rule`() {
        val item = overdue(rent)
        show(loaded(lists(needsYou = listOf(item), active = listOf(RuleSummary(netflix, LocalDate.of(2027, 1, 1))))))

        compose.onNodeWithText("Rent").performClick()
        compose.onNodeWithText("Netflix").performClick()

        sheets shouldContainExactly listOf(item)
        opened shouldContainExactly listOf(netflix.meta.id)
    }

    @Test
    fun `without navigation tapping an active row opens nothing and there is no add button`() {
        show(loaded(lists(active = listOf(RuleSummary(netflix, LocalDate.of(2027, 1, 1))))), withNavigation = false)

        compose.onNodeWithText("Netflix").performClick()

        compose.onAllNodesWithContentDescription("Add rule").assertCountEquals(0)
        opened shouldBe emptyList()
    }

    @Test
    fun `the add button and Back call their actions`() {
        show(loaded(lists(active = listOf(RuleSummary(netflix, LocalDate.of(2027, 1, 1))))))

        compose.onNodeWithContentDescription("Add rule").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        added shouldBe 1
        backs shouldBe 1
    }
}
