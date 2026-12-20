package dev.imagh.pft.app.ui.recurring

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.occurrence
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.read
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.state
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.TemplateProblem
import dev.imagh.pft.recurring.TemplateRecord
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The rule detail drawn from [RecurringDetailUiState] alone (slice E E4d, plan ED18): what the header and the body say
 * and that they say it once, what each date row does when tapped (and which are not tappable), the next date's two
 * buttons, the bar by status, the overflow by status, and that every button is off while an action is in flight. Today
 * is 8 Dec 2026; dates read in the test locale (en-US). The flow is [dev.imagh.pft.app.ui.nav.RecurringDetailFlowTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringDetailScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val rent = RecurringFixtures.rule("Rent")
    private val opened = mutableListOf<TransactionId>()
    private val sheets = mutableListOf<LocalDate>()
    private val taken = mutableListOf<DetailAction>()
    private var edits = 0

    private fun show(
        state: RecurringDetailUiState,
        failure: String? = null,
    ) {
        val actions =
            RecurringDetailActions(
                onBack = {},
                onEdit = { edits++ },
                onOpenTransaction = { opened += it },
                onOpenSheet = { sheets += it },
                onAction = { taken += it },
                sheet =
                    RecurringActions(
                        openDue = {},
                        changeSheet = {},
                        dismissSheet = {},
                        confirm = {},
                        skip = {},
                        editRule = {},
                    ),
            )
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                RecurringDetailScreen(state, actions, snackbars, sheetFailure = failure)
            }
        }
        compose.waitForIdle()
    }

    private val dates =
        listOf(
            occurrence(rent, "2026-12-01", OccurrenceState.PENDING),
            occurrence(rent, "2026-11-01", OccurrenceState.SKIPPED),
            occurrence(rent, "2026-10-01", OccurrenceState.CREATED, "t-added"),
            occurrence(rent, "2026-09-01", OccurrenceState.CREATED, "t-gone"),
        )
    private val datedRead = read(rent, recent = dates, live = setOf(TransactionId("t-added")))

    /** True when the row that says [text] can be tapped (its merged node has a click action). */
    private fun clickable(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .contains(SemanticsActions.OnClick)

    // --- what is drawn

    @Test
    fun `nothing but the header is drawn before the first read, and no bar`() {
        show(RecurringDetailUiState())

        compose.onNodeWithText("Recurring rule").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        listOf("Repeats", "Dates", "Edit", "Pause", "Resume").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(0)
        }
        compose.onAllNodesWithText("Cancel rule").assertCountEquals(0)
    }

    @Test
    fun `the title, schedule, status and each fact are said once`() {
        show(state(read(rent)))

        compose.onAllNodesWithText("Rent").assertCountEquals(1)
        compose.onAllNodesWithText("Every month · next Jan 1, 2027").assertCountEquals(1)
        compose.onAllNodesWithText("Active").assertCountEquals(1)
        compose.onAllNodesWithText("Next due Jan 1, 2027").assertCountEquals(1)
        compose.onAllNodesWithText("Repeats", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("Home", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `a subscription has its own chip beside the status`() {
        show(state(read(RecurringFixtures.rule("Netflix", kind = RuleKind.SUBSCRIPTION))))

        compose.onNodeWithText("Subscription").assertIsDisplayed()
        compose.onNodeWithText("Active").assertIsDisplayed()
    }

    @Test
    fun `an unusable reference shows Needs attention`() {
        show(state(read(rent, problems = setOf(TemplateProblem(TemplateRecord.ACCOUNT, "a1", ProblemState.ARCHIVED)))))

        compose.onNodeWithText("Needs attention: account archived").assertIsDisplayed()
    }

    @Test
    fun `a rule with every reference usable has no Needs attention line`() {
        show(state(read(rent)))

        compose.onAllNodesWithText("Needs attention", substring = true).assertCountEquals(0)
    }

    @Test
    fun `a rule with no next date and no dates has no Dates section`() {
        show(state(read(rent, nextDue = null)))

        compose.onAllNodesWithText("Dates").assertCountEquals(0)
        compose.onAllNodesWithText("Confirm early").assertCountEquals(0)
    }

    @Test
    fun `a failure is shown inside the open sheet`() {
        val sheet =
            ConfirmSheetState(
                ruleId = rent.meta.id,
                dueDate = LocalDate.of(2026, 12, 1),
                name = "Rent",
                type = TransactionType.EXPENSE,
                amount = FieldState("25,000.00"),
                occurredOn = LocalDate.of(2026, 12, 1),
            )

        show(state(datedRead, sheet = sheet), failure = "Couldn't add it. Try again.")

        compose.onNodeWithText("Couldn't add it. Try again.").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
    }

    // --- the dates

    @Test
    fun `each date reads as one row with its state`() {
        show(state(datedRead))

        listOf("Dec 1 · Waiting", "Nov 1 · Skipped", "Oct 1 · Added", "Sep 1 · Added, then deleted").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(1)
        }
    }

    @Test
    fun `a waiting date opens the sheet and an added one its transaction`() {
        show(state(datedRead))

        compose.onNodeWithText("Dec 1 · Waiting").performClick()
        compose.onNodeWithText("Oct 1 · Added").performClick()

        sheets shouldContainExactly listOf(LocalDate.of(2026, 12, 1))
        opened shouldContainExactly listOf(TransactionId("t-added"))
    }

    @Test
    fun `a skipped date and an added-then-deleted one are not tappable, the others are`() {
        show(state(datedRead))

        clickable("Dec 1 · Waiting") shouldBe true
        clickable("Oct 1 · Added") shouldBe true
        clickable("Nov 1 · Skipped") shouldBe false
        clickable("Sep 1 · Added, then deleted") shouldBe false
    }

    @Test
    fun `Confirm early and Skip both open the sheet for the next date`() {
        show(state(datedRead))

        compose.onNodeWithText("Confirm early").performClick()
        compose.onNodeWithText("Skip").performClick()

        sheets shouldContainExactly listOf(RecurringDetailFixtures.january, RecurringDetailFixtures.january)
    }

    // --- the actions

    @Test
    fun `an active rule offers Pause and Edit, and Cancel and Delete in the overflow`() {
        show(state(read(rent)))

        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Cancel rule").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete rule").performClick()

        taken shouldContainExactly listOf(DetailAction.Pause, DetailAction.Cancel, DetailAction.Delete)
        edits shouldBe 1
        compose.onAllNodesWithText("Resume").assertCountEquals(0)
    }

    @Test
    fun `a paused rule offers Resume in place of Pause`() {
        val paused = RecurringFixtures.rule("Rent", status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
        show(state(read(paused, nextDue = null)))

        compose.onNodeWithText("Resume").performClick()

        taken shouldContainExactly listOf(DetailAction.Resume)
        compose.onAllNodesWithText("Pause").assertCountEquals(0)
        compose.onNodeWithText("Paused since Nov 3").assertIsDisplayed()
    }

    @Test
    fun `a cancelled rule offers Resume, and Delete but not Cancel in the overflow`() {
        val cancelled = RecurringFixtures.rule("Rent", status = RuleStatus.CANCELLED, since = LocalDate.of(2026, 11, 3))
        show(state(read(cancelled, nextDue = null)))

        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onNodeWithText("Stopped since Nov 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete rule").assertIsDisplayed()
        compose.onAllNodesWithText("Cancel rule").assertCountEquals(0)
    }

    @Test
    fun `an EMI rule offers Cancel but no Delete, and pauses and edits as any rule`() {
        val emi = RecurringFixtures.rule("Home loan", kind = RuleKind.EMI)
        show(state(read(emi)))

        compose.onNodeWithText("EMI").assertIsDisplayed()
        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Cancel rule").assertIsDisplayed()
        compose.onAllNodesWithText("Delete rule").assertCountEquals(0)

        taken shouldContainExactly listOf(DetailAction.Pause)
        edits shouldBe 1
    }

    @Test
    fun `a cancelled EMI rule has nothing left for the overflow, so no overflow button`() {
        val emi =
            RecurringFixtures.rule(
                "Home loan",
                kind = RuleKind.EMI,
                status = RuleStatus.CANCELLED,
                since = LocalDate.of(2026, 11, 3),
            )
        show(state(read(emi, nextDue = null)))

        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("More options").assertCountEquals(0)
    }

    @Test
    fun `every button is off while an action is in flight`() {
        show(state(datedRead, working = true))

        listOf("Pause", "Edit", "Confirm early", "Skip").forEach { compose.onNodeWithText(it).assertIsNotEnabled() }
        compose.onNodeWithContentDescription("More options").assertIsNotEnabled()
    }

    @Test
    fun `every button is on when no action is in flight`() {
        show(state(datedRead))

        listOf("Pause", "Edit", "Confirm early", "Skip").forEach { compose.onNodeWithText(it).assertIsEnabled() }
        compose.onNodeWithContentDescription("More options").assertIsEnabled()
    }

    // --- the history

    private val history =
        RecurringHistoryRead(
            listOf(
                RecurringHistoryFixtures.created(),
                RecurringHistoryFixtures.status("e2", "2026-11-03T06:00:00Z", "ACTIVE", "PAUSED"),
            ),
            RecurringHistoryFixtures.names,
        )

    private fun headingTop(text: String) =
        compose
            .onNodeWithText(text)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .fetchSemanticsNode()
            .positionInRoot.y

    @Test
    fun `the History sits below the Dates under its own heading, newest first, each entry spoken once`() {
        show(state(datedRead.copy(history = history)))

        // A heading, below the Dates.
        headingTop("History") shouldBeGreaterThan headingTop("Dates")
        val paused = compose.onNode(hasContentDescription("Paused, ", substring = true))
        val created = compose.onNode(hasContentDescription("Created, ", substring = true))
        paused.fetchSemanticsNode().positionInRoot.y shouldBeLessThan created.fetchSemanticsNode().positionInRoot.y
        created.assert(hasContentDescription("Name Netflix", substring = true))
        // One description per entry: the visible title is not a second node ("Created" is only in the description).
        compose.onAllNodesWithText("Created").assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("by Akash on Pixel", substring = true)).assertCountEquals(2)
    }

    @Test
    fun `a rule whose history has no rows draws no History heading`() {
        show(state(datedRead.copy(history = RecurringHistoryRead(emptyList(), RecurringHistoryFixtures.names))))

        compose.onAllNodesWithText("History").assertCountEquals(0)
    }

    @Test
    fun `a read without a history draws no History heading`() {
        show(state(datedRead))

        compose.onAllNodesWithText("History").assertCountEquals(0)
    }
}
