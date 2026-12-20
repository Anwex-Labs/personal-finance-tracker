package dev.imagh.pft.app.ui.recurring

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.TemplateRecord
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The confirm sheet (slice E E4b, plan ED15) in a real compose host, drawn from a [ConfirmSheetState]: the name as
 * its heading, the due date, the prefilled amount and date, **Confirm** and **Skip**; for a date that cannot be added,
 * the fixed reason and **Edit rule** in place of Confirm. The ViewModel's rules for what each action does are
 * [RecurringViewModelTest]'s; here each control is shown, sized, enabled and wired as it should be.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class ConfirmOccurrenceSheetTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = RecurringFixtures.today
    private val changes = mutableListOf<SheetChange>()
    private var confirms = 0
    private var skips = 0
    private var dismissals = 0
    private val editedRules = mutableListOf<RuleEditTarget>()

    private fun sheet(
        amount: FieldState = FieldState("25,000.00"),
        reasons: Set<BlockedReason> = emptySet(),
        working: Boolean = false,
        loanId: LoanId? = null,
    ) = ConfirmSheetState(
        ruleId = RecurringRuleId("r-Rent"),
        dueDate = LocalDate.of(2026, 12, 1),
        name = "Rent",
        type = TransactionType.EXPENSE,
        amount = amount,
        occurredOn = LocalDate.of(2026, 12, 1),
        reasons = reasons,
        working = working,
        loanId = loanId,
    )

    private var current by mutableStateOf(sheet())

    private fun show(
        state: ConfirmSheetState = sheet(),
        withEditRule: Boolean = true,
        failure: String? = null,
    ) {
        current = state
        val actions =
            RecurringActions(
                openDue = {},
                changeSheet = { changes += it },
                dismissSheet = { dismissals++ },
                confirm = { confirms++ },
                skip = { skips++ },
                editRule = if (withEditRule) ({ editedRules += it }) else null,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                ConfirmOccurrenceSheet(current, today, actions, failure = failure)
            }
        }
        compose.waitForIdle()
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the sheet names the rule as its heading and says when the date fell due`() {
        show()

        compose.onNodeWithText("Rent").assertIsDisplayed()
        compose.onNodeWithText("Rent").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
    }

    @Test
    fun `the amount and the day are prefilled and the two buttons are Confirm and Skip`() {
        show()

        compose.onNodeWithText("25,000.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Date, Dec 1, 2026").assertIsDisplayed()
        compose.onNodeWithText("Confirm").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertIsDisplayed()
        has("Edit rule") shouldBe false
    }

    @Test
    fun `Confirm and Skip each act once`() {
        show()

        compose.onNodeWithText("Confirm").performClick()
        confirms shouldBe 1
        skips shouldBe 0

        compose.onNodeWithText("Skip").performClick()
        skips shouldBe 1
        confirms shouldBe 1
    }

    @Test
    fun `typing an amount sends the whole text as typed`() {
        show()

        compose.onNodeWithText("25,000.00").performTextReplacement("26000.5")

        changes shouldContainExactly listOf(SheetChange.Amount("26000.5"))
    }

    @Test
    fun `an amount the rule refused is shown under the field with its fixed message`() {
        show(sheet(amount = FieldState("abc", FieldError.InvalidAmount)))

        compose.onNodeWithText("Enter a valid amount").assertIsDisplayed()
    }

    @Test
    fun `Confirm, Skip and Edit rule are drawn at least 48dp tall`() {
        // Compose pads a small button's touch bounds to 48dp, so read the drawn height of the button itself.
        val density =
            RuntimeEnvironment
                .getApplication()
                .resources.displayMetrics.density
        show()
        listOf("Confirm", "Skip").forEach { label ->
            val drawn = compose.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertTrue("$label is ${drawn.height / density}dp tall", drawn.height / density >= 48f)
        }

        val blocked = sheet(reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED)))
        compose.runOnUiThread { current = blocked }
        compose.waitForIdle()
        val edit = compose.onNode(hasText("Edit rule") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("Edit rule is ${edit.height / density}dp tall", edit.height / density >= 48f)
    }

    @Test
    fun `while a confirm or skip is in flight both buttons are disabled`() {
        show(sheet(working = true))

        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Skip").assertIsNotEnabled()
    }

    @Test
    fun `while in flight a blocked date's Skip and Edit rule are disabled too`() {
        show(sheet(reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED)), working = true))

        compose.onNodeWithText("Edit rule").assertIsNotEnabled()
        compose.onNodeWithText("Skip").assertIsNotEnabled()
    }

    @Test
    fun `when idle both buttons are enabled`() {
        show()

        compose.onNodeWithText("Confirm").assertIsEnabled()
        compose.onNodeWithText("Skip").assertIsEnabled()
    }

    @Test
    fun `Back asks to dismiss the sheet once`() {
        show()

        Espresso.pressBack()
        awaitMain {
            compose.waitForIdle()
            dismissals > 0
        }

        dismissals shouldBe 1
    }

    @Test
    fun `a date that cannot be added shows the reason and Edit rule in place of Confirm, and Skip stays`() {
        show(sheet(reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED))))

        compose.onNodeWithText("Couldn't add automatically: the account is archived").assertIsDisplayed()
        compose.onNodeWithText("Edit rule").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertIsDisplayed()
        has("Confirm") shouldBe false
    }

    @Test
    fun `Edit rule of an EMI rule's date also hands over its loan`() {
        show(
            sheet(
                reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED)),
                loanId = LoanId("loan-1"),
            ),
        )

        compose.onNodeWithText("Edit rule").performClick()

        editedRules shouldContainExactly listOf(RuleEditTarget(RecurringRuleId("r-Rent"), LoanId("loan-1")))
    }

    @Test
    fun `Edit rule asks to edit that rule`() {
        show(sheet(reasons = setOf(BlockedReason(TemplateRecord.CATEGORY, ProblemState.DELETED))))

        compose.onNodeWithText("Edit rule").performClick()

        editedRules shouldContainExactly listOf(RuleEditTarget(RecurringRuleId("r-Rent"), null))
    }

    @Test
    fun `where the rule cannot be edited a blocked date still shows its reason but offers no Edit rule`() {
        show(
            sheet(reasons = setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED))),
            withEditRule = false,
        )

        compose.onNodeWithText("Couldn't add automatically: the account is archived").assertIsDisplayed()
        compose.onAllNodesWithText("Edit rule").assertCountEquals(0)
    }

    @Test
    fun `a failure message is shown inside the sheet, above the buttons, with what was typed kept`() {
        show(sheet(amount = FieldState("24,310.50")), failure = "Couldn't add it. Try again.")

        compose.onNodeWithText("Couldn't add it. Try again.").assertIsDisplayed()
        compose.onNodeWithText("24,310.50").assertIsDisplayed()
        val message =
            compose
                .onNodeWithText("Couldn't add it. Try again.")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val confirm =
            compose
                .onNodeWithText("Confirm")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertTrue("the message ends at $message, the button starts at $confirm", message <= confirm)
    }

    @Test
    fun `with no failure there is no failure message`() {
        show()

        has("Couldn't add it. Try again.") shouldBe false
    }

    @Test
    fun `the blocked message names no account, amount or date, only the fixed reason`() {
        show(sheet(reasons = setOf(BlockedReason(TemplateRecord.TAG, ProblemState.MISSING))))

        compose.onNodeWithText("Couldn't add automatically: a tag no longer exists").assertIsDisplayed()
    }
}
