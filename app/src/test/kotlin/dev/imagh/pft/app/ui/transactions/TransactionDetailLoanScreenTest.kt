package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The loan part of [TransactionDetailScreen] drawn from a state alone (slice F7a, plan FD13): the "Loan" fact and
 * whether it can be tapped, the overflow with the loan actions the transaction offers, the picker each opens, and
 * what each tap hands to the actions. The flow test covers it over real loans and navigation.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class TransactionDetailLoanScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val opened = mutableListOf<String>()
    private val linked = mutableListOf<String>()
    private val converted = mutableListOf<String>()
    private var unlinks = 0
    private var newLoans = 0

    private val actions =
        DetailActions(
            onBack = {},
            onEdit = {},
            onSplit = {},
            onVerify = {},
            onDelete = {},
            loans =
                DetailLoanActions(
                    onOpenLoan = { opened += it },
                    onLink = { link ->
                        when (link) {
                            is DetailLink.Loan ->
                                when (link.pick) {
                                    LoanPick.Link -> linked += link.id
                                    LoanPick.Convert -> converted += link.id
                                }
                            is DetailLink.Goal -> Unit
                        }
                    },
                    onUnlink = { unlinks++ },
                    onNewLoan = { newLoans++ },
                ),
        )

    private val choices = listOf(LoanChoice("l-car", "Car loan"), LoanChoice("l-home", "Home loan"))

    private fun detailOf(
        type: TransactionType = TransactionType.EXPENSE,
        loan: String? = null,
        converted: String? = null,
    ) = TransactionDetail(
        EntryFixtures.txn(
            type = type,
            loanId = loan?.let(::LoanId),
            neutralisedByLoanId = converted?.let(::LoanId),
        ),
        listOf(EntryFixtures.line()),
        null,
    )

    private fun stateOf(
        detail: TransactionDetail,
        fact: LoanFact? = null,
        offered: List<LoanChoice> = choices,
    ) = TransactionDetailUiState(
        loaded = true,
        detail = detail,
        names = EntryFixtures.names,
        loanFact = fact,
        loanChoices = offered,
    )

    private val unlinked = stateOf(detailOf())
    private val emi = stateOf(detailOf(loan = "l-home"), LoanFact("l-home", "Home loan", converted = false))

    private var state by mutableStateOf(unlinked)

    private fun show(initial: TransactionDetailUiState) {
        state = initial
        compose.setContent { PftTheme(ThemePrefs(dynamicColor = false)) { TransactionDetailScreen(state, actions) } }
        compose.waitForIdle()
    }

    private fun update(next: TransactionDetailUiState) {
        compose.runOnIdle { state = next }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun openMenu() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
    }

    private fun y(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .positionInRoot.y

    // --- the Loan fact

    @Test
    fun `an EMI reads Loan, EMI and the loan's name as one node, and a tap opens that loan`() {
        show(emi)

        compose.onNode(hasText("Loan") and hasText("EMI · Home loan")).assertIsDisplayed()
        compose.onNodeWithText("EMI · Home loan").performClick()

        opened shouldBe listOf("l-home")
    }

    @Test
    fun `a converted purchase reads Converted to EMI and the loan's name, and a tap opens that loan`() {
        show(stateOf(detailOf(converted = "l-phone"), LoanFact("l-phone", "iPhone EMI", converted = true)))

        compose.onNode(hasText("Loan") and hasText("Converted to EMI · iPhone EMI")).assertIsDisplayed()
        compose.onNodeWithText("Converted to EMI · iPhone EMI").performClick()

        opened shouldBe listOf("l-phone")
    }

    @Test
    fun `a deleted loan reads deleted loan and cannot be tapped`() {
        show(stateOf(detailOf(loan = "l-gone"), LoanFact("l-gone", null, converted = false)))

        compose.onNodeWithText("EMI · deleted loan").assertIsDisplayed()
        compose
            .onNode(hasText("EMI · deleted loan") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .assertDoesNotExist()
        compose.onNodeWithText("EMI · deleted loan").performClick()

        opened shouldBe emptyList()
    }

    @Test
    fun `a transaction with no link shows no Loan fact`() {
        show(unlinked)

        exists("Loan") shouldBe false
        exists("Account") shouldBe true
    }

    // --- the overflow

    @Test
    fun `an unlinked expense offers Link to a loan then Converted to EMI, and not Unlink`() {
        show(unlinked)

        openMenu()

        compose.onNodeWithText("Link to a loan").assertIsDisplayed()
        compose.onNodeWithText("Converted to EMI").assertIsDisplayed()
        exists("Unlink from loan") shouldBe false
        (y("Link to a loan") < y("Converted to EMI")) shouldBe true
    }

    @Test
    fun `a linked expense offers only Unlink from loan, which unlinks and closes the menu`() {
        show(emi)

        openMenu()
        exists("Link to a loan") shouldBe false
        exists("Converted to EMI") shouldBe false
        compose.onNodeWithText("Unlink from loan").performClick()
        compose.waitForIdle()

        unlinks shouldBe 1
        exists("Unlink from loan") shouldBe false
    }

    @Test
    fun `a deleted loan's link still offers Unlink`() {
        show(stateOf(detailOf(loan = "l-gone"), LoanFact("l-gone", null, converted = false)))

        openMenu()

        compose.onNodeWithText("Unlink from loan").assertIsDisplayed()
    }

    @Test
    fun `an income and a transfer offer no loan action in the overflow`() {
        show(stateOf(detailOf(TransactionType.INCOME)))
        openMenu()
        // The menu is open (it offers the goal, slice G6b) and holds nothing about loans.
        compose.onNodeWithText("Add to goal").assertIsDisplayed()
        exists("Link to a loan") shouldBe false
        exists("Converted to EMI") shouldBe false
        Espresso.pressBack()
        compose.waitForIdle()

        val transfer = EntryFixtures.transfer(title = null)
        update(stateOf(TransactionDetail(transfer.outgoing, listOf(EntryFixtures.line("t-out")), transfer.incoming)))
        openMenu()
        compose.onNodeWithText("Add to goal").assertIsDisplayed()
        exists("Link to a loan") shouldBe false
        exists("Converted to EMI") shouldBe false
    }

    @Test
    fun `the overflow is off while an action is under way`() {
        show(unlinked.copy(busy = true))
        compose.onNodeWithContentDescription("More options").assertIsNotEnabled()

        update(unlinked)
        compose.onNodeWithContentDescription("More options").assertIsEnabled()
    }

    // --- the picker

    @Test
    fun `Link to a loan opens the picker without a new loan row, and a pick hands the id to onLink`() {
        show(unlinked)
        openMenu()

        compose.onNodeWithText("Link to a loan").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Which loan is this an EMI of?").assertIsDisplayed()
        exists("New loan from this purchase") shouldBe false
        compose.onNodeWithText("Home loan").performClick()
        compose.waitForIdle()

        linked shouldBe listOf("l-home")
        converted shouldBe emptyList()
        exists("Which loan is this an EMI of?") shouldBe false
    }

    @Test
    fun `Converted to EMI opens the picker with a new loan row, and a pick is handed on as a convert link`() {
        show(unlinked)
        openMenu()

        compose.onNodeWithText("Converted to EMI").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Which loan did this purchase become?").assertIsDisplayed()
        compose.onNodeWithText("Car loan").performClick()
        compose.waitForIdle()

        converted shouldBe listOf("l-car")
        linked shouldBe emptyList()
    }

    @Test
    fun `the new loan row asks for the form and takes the picker away at once`() {
        show(unlinked)
        openMenu()
        compose.onNodeWithText("Converted to EMI").performClick()
        compose.waitForIdle()

        // One frame after the tap, long before the sheet could have slid out: the screen dropped it itself, so a
        // picker is never restored when the user comes back from the form.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("New loan from this purchase").performClick()
        compose.mainClock.advanceTimeByFrame()
        exists("Which loan did this purchase become?") shouldBe false
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        newLoans shouldBe 1
        linked + converted shouldBe emptyList()
    }

    @Test
    fun `a picker for an action the transaction no longer offers goes away`() {
        show(unlinked)
        openMenu()
        compose.onNodeWithText("Link to a loan").performClick()
        compose.waitForIdle()
        exists("Which loan is this an EMI of?") shouldBe true

        update(emi)

        exists("Which loan is this an EMI of?") shouldBe false
    }

    @Test
    fun `a pick whose write lands before the sheet slid out does not bring the loan picker back later`() {
        show(unlinked)
        openMenu()
        compose.onNodeWithText("Link to a loan").performClick()
        compose.waitForIdle()

        // The state changes on the frame after the tap, long before the sheet could have slid out.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Car loan").performClick()
        compose.runOnUiThread { state = stateOf(detailOf(loan = "l-car")) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        exists("Which loan is this an EMI of?") shouldBe false
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        update(unlinked)

        exists("Which loan is this an EMI of?") shouldBe false
    }

    @Test
    fun `with no open loans the Link picker says so and offers nothing else`() {
        show(stateOf(detailOf(), offered = emptyList()))
        openMenu()
        compose.onNodeWithText("Link to a loan").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("No open loans").assertIsDisplayed()
        exists("New loan from this purchase") shouldBe false
    }
}
