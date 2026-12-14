package dev.imagh.pft.app.ui.recurring

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * [RecurringEditScreen] drawn from fake state (slice E E4c, plan ED17): nothing before the form has loaded, the words
 * of the live preview for each mix of past, today and future first dates and of "Ask me first" and "Add
 * automatically", the read-only facts of an edit, the error under each field, Save and its disabled states, and what
 * a tap on a choice asks for. The state is held here and updated by the real reducer ([after]) from the screen's
 * actions, so the screen is exercised the way the ViewModel drives it. Dates read in the test locale (en-US).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class RecurringEditScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 12, 8)
    private val loaded = RecurringEditUiState(loaded = true, today = today, startsOn = today)

    private var state by mutableStateOf(loaded)
    private val changes = mutableListOf<RecurringEditChange>()
    private var saves by mutableIntStateOf(0)
    private var backs by mutableIntStateOf(0)

    private fun show(initial: RecurringEditUiState = loaded) {
        state = initial
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                RecurringEditScreen(
                    state = state,
                    actions =
                        RecurringEditActions(
                            onChange = {
                                changes += it
                                state = state.after(it)
                            },
                            save = { saves++ },
                        ),
                    onBack = { backs++ },
                )
            }
        }
        compose.waitForIdle()
    }

    /** Replaces the whole state while the screen is up (a second `show` is not possible in one test). */
    private fun update(next: RecurringEditUiState) {
        compose.runOnIdle { state = next }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun fieldExists(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    private fun errorOf(description: String): String? =
        compose
            .onNodeWithContentDescription(description)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Error)

    private fun startingOn(
        date: LocalDate,
        mode: RuleMode = RuleMode.CONFIRM,
    ) = loaded.copy(startsOn = date, mode = mode)

    // --- loading

    @Test
    fun `nothing is drawn before the form has loaded, and Save is disabled`() {
        show(RecurringEditUiState())

        exists("Name") shouldBe false
        exists("Kind") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `nothing is drawn for a rule that was not found`() {
        show(loaded.copy(notFound = true))

        exists("Name") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `a loaded new form has the words of a new rule and Save enabled`() {
        show()

        compose.onNodeWithText("New rule").assertIsDisplayed()
        compose.onNodeWithText("Name").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithContentDescription("Back").performClick()
        backs shouldBe 1
    }

    @Test
    fun `Save is disabled while saving, and a tap on it asks for a save once enabled`() {
        show(loaded.copy(saving = true))
        compose.onNodeWithText("Save").assertIsNotEnabled()

        update(loaded)
        compose.onNodeWithText("Save").performClick()
        saves shouldBe 1
    }

    // --- the live preview

    @Test
    fun `a first date two months ago that asks first says its past dates will wait, then the next date`() {
        show(startingOn(LocalDate.of(2026, 10, 20)))

        compose.onNodeWithText("2 past dates will wait for you").assertIsDisplayed()
        compose.onNodeWithText("Next: Sun, Dec 20").assertIsDisplayed()
    }

    @Test
    fun `a first date two months ago that adds automatically says its past dates will be added now`() {
        show(startingOn(LocalDate.of(2026, 10, 20), RuleMode.AUTO))

        compose.onNodeWithText("2 past dates will be added now").assertIsDisplayed()
        exists("2 past dates will wait for you") shouldBe false
    }

    @Test
    fun `one past date reads in the singular`() {
        show(startingOn(LocalDate.of(2026, 11, 20)))

        compose.onNodeWithText("1 past date will wait for you").assertIsDisplayed()
    }

    @Test
    fun `a first date of today says it falls due today, in the words of its mode`() {
        show(startingOn(today))
        compose.onNodeWithText("It falls due today and will wait for you").assertIsDisplayed()
        exists("1 past date will wait for you") shouldBe false

        update(startingOn(today, RuleMode.AUTO))
        compose.onNodeWithText("It falls due today and will be added now").assertIsDisplayed()
    }

    @Test
    fun `a first date still ahead has only the next date`() {
        show(startingOn(LocalDate.of(2027, 1, 5)))

        compose.onNodeWithText("Next: Tue, Jan 5").assertIsDisplayed()
        exists("past date") shouldBe false
    }

    @Test
    fun `an Every that is not valid has no preview`() {
        show(startingOn(LocalDate.of(2027, 1, 5)).copy(every = FieldState("0")))

        exists("Next: Tue, Jan 5") shouldBe false
    }

    @Test
    fun `an edit shows the next date and never a backlog`() {
        show(
            loaded.copy(
                editing = true,
                startsOn = LocalDate.of(2026, 10, 20),
                name = FieldState("Rent"),
            ),
        )

        compose.onNodeWithText("Next: Sun, Dec 20").assertIsDisplayed()
        exists("past dates will wait for you") shouldBe false
    }

    // --- create fields

    @Test
    fun `choosing Subscription asks for the kind, and the state then names the provider and has no type`() {
        show()
        compose.onNodeWithText("Type").assertIsDisplayed()

        compose.onNodeWithText("Subscription").performClick()

        changes shouldBe listOf(RecurringEditChange.Kind(RuleKind.SUBSCRIPTION))
        compose.onNodeWithText("Provider").assertIsDisplayed()
        exists("Type") shouldBe false
        exists("Name") shouldBe false
    }

    @Test
    fun `choosing a type and a mode asks for them`() {
        show()

        compose.onNodeWithText("Transfer").performClick()
        compose.onNodeWithText("Add automatically").performClick()

        changes shouldBe
            listOf(
                RecurringEditChange.Type(TransactionType.TRANSFER),
                RecurringEditChange.Mode(RuleMode.AUTO),
            )
        fieldExists("To account") shouldBe true
        compose
            .onNode(isSelectable() and hasText("Add automatically"))
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Selected) shouldBe true
        compose.onNodeWithText("Each date is added to your transactions as soon as it falls due.").assertIsDisplayed()
    }

    @Test
    fun `the unit field says the unit for the typed number`() {
        show(loaded.copy(every = FieldState("2")))
        fieldExists("Unit, months") shouldBe true

        update(loaded.copy(every = FieldState("1")))
        fieldExists("Unit, month") shouldBe true
    }

    // --- errors

    @Test
    fun `each refused field shows its own error`() {
        show(
            loaded.copy(
                name = FieldState("", FieldError.Required),
                every = FieldState("100", FieldError.OutOfRange(1, 99)),
                startsError = FieldError.StartTooOld(366),
                accountError = FieldError.Required,
            ),
        )

        compose.onNodeWithText("Enter a whole number from 1 to 99").assertIsDisplayed()
        // A picker or date field speaks as one button, and its refusal is the error of that button.
        errorOf("First due on, Dec 8, 2026") shouldBe "The first date can be at most 366 days ago"
        errorOf("Account") shouldBe "Required"
        compose.onNodeWithText("Required").assertIsDisplayed()
    }

    @Test
    fun `a failed save says so as a polite live region`() {
        show(loaded.copy(saveFailed = true))

        val node = compose.onNodeWithText("Couldn't save. Try again.")
        node.assertIsDisplayed()
        node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
    }

    // --- edit: the facts

    @Test
    fun `an edit shows kind, type, repeats and first due as facts and offers no way to change them`() {
        show(
            loaded.copy(
                editing = true,
                name = FieldState("Rent"),
                startsOn = LocalDate.of(2026, 12, 1),
            ),
        )

        compose.onNodeWithText("Edit rule").assertIsDisplayed()
        compose.onNodeWithText("Repeating").assertIsDisplayed()
        compose.onNodeWithText("Expense").assertIsDisplayed()
        compose.onNodeWithText("Every month").assertIsDisplayed()
        compose.onNodeWithText("Dec 1, 2026").assertIsDisplayed()
        compose
            .onNodeWithText(
                "These are fixed once a rule is added. To change them, cancel it and add another.",
            ).assertIsDisplayed()
        compose.onAllNodes(isSelectable() and hasText("Repeating")).fetchSemanticsNodes().size shouldBe 0
        exists("Every") shouldBe false
        fieldExists("First due on, Dec 1, 2026") shouldBe false
        fieldExists("Unit, month") shouldBe false
    }

    @Test
    fun `an edit of a subscription has no type fact`() {
        show(
            loaded.copy(
                editing = true,
                kind = RuleKind.SUBSCRIPTION,
                name = FieldState("Netflix"),
            ),
        )

        compose.onNodeWithText("Subscription").assertIsDisplayed()
        compose.onNodeWithText("Provider").assertIsDisplayed()
        exists("Type") shouldBe false
        exists("Expense") shouldBe false
    }
}
