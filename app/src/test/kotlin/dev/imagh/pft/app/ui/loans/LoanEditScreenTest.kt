package dev.imagh.pft.app.ui.loans

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.input.ImeAction
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.AccountId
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
 * [LoanEditScreen] drawn from fake state (slice F6b, plan FD13): nothing before the form has loaded, every field of
 * a new loan, the read-only facts of an edit, the EMI schedule section and the words of its preview, the error under
 * each field, TalkBack (the switch and each field say their label and value once) and touch size. The state is held
 * here and updated by the real reducer ([after]) from the screen's actions, so the screen is exercised the way the
 * ViewModel drives it. Dates read in the test locale (en-US: "Jan 5, 2026").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class LoanEditScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 12, 8)
    private val hdfc = AccountId("a-hdfc")
    private val loaded =
        LoanEditUiState(loaded = true, today = today, firstEmiOn = LocalDate.of(2023, 1, 5), accountId = hdfc)

    private var state by mutableStateOf(loaded)
    private val changes = mutableListOf<LoanEditChange>()
    private var saves by mutableIntStateOf(0)
    private var backs by mutableIntStateOf(0)
    private var view: View? = null
    private var density = 1f

    private fun show(initial: LoanEditUiState = loaded) {
        state = initial
        compose.setContent {
            view = LocalView.current
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                LoanEditScreen(
                    state = state,
                    actions =
                        LoanEditActions(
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
    private fun update(next: LoanEditUiState) {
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

    /** The input type the text field labelled [label] asks the keyboard for once it is tapped (focused). */
    private fun inputTypeOf(label: String): Int {
        compose.onNode(hasText(label) and hasSetTextAction()).performClick()
        compose.waitForIdle()
        val info = EditorInfo()
        compose.runOnUiThread { checkNotNull(view).onCreateInputConnection(info) }
        return info.inputType
    }

    private fun imeActionOf(label: String): ImeAction? =
        compose
            .onNode(hasText(label) and hasSetTextAction())
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.ImeAction)

    private fun paid(
        tenure: String,
        paid: String,
        on: LocalDate = LocalDate.of(2023, 1, 5),
        mode: RuleMode = RuleMode.CONFIRM,
    ) = loaded.copy(firstEmiOn = on, tenure = FieldState(tenure), emisPaid = FieldState(paid), mode = mode)

    // --- loading

    @Test
    fun `nothing is drawn before the form has loaded, and Save is disabled`() {
        show(LoanEditUiState())

        exists("Lender") shouldBe false
        exists("EMI schedule") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `nothing is drawn for a loan that was not found`() {
        show(loaded.copy(notFound = true, editing = true))

        exists("Lender") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `a loaded new form has every field of a new loan, Save enabled and Back working`() {
        show()

        compose.onNodeWithText("New loan").assertIsDisplayed()
        listOf(
            "Lender",
            "Name (optional)",
            "EMI amount",
            "Tenure in months (optional)",
            "EMIs already paid",
            "Amount borrowed (optional)",
            "Interest rate (optional)",
            "Loan account, last 4 digits (optional)",
        ).forEach { label -> compose.onNode(hasText(label) and hasSetTextAction()).assertExists() }
        fieldExists("First EMI on, Jan 5, 2023") shouldBe true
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

    @Test
    fun `a failed save shows the fixed message as a polite live region`() {
        show(loaded.copy(saveFailed = true))

        val message = compose.onNodeWithText("Couldn't save. Try again.")
        message.assertIsDisplayed()
        message.fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
    }

    @Test
    fun `a purchase refusal shows its fixed message as a polite live region, and none shows nothing`() {
        show(loaded)
        exists("Unlink it from its loan first") shouldBe false

        update(loaded.copy(purchaseRefusal = R.string.error_loan_linked))

        val message = compose.onNodeWithText("Unlink it from its loan first")
        message.assertIsDisplayed()
        message.fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
        exists("Couldn't save. Try again.") shouldBe false
    }

    // --- what is typed goes out as typed

    @Test
    fun `typing in a field reports the whole text as one change`() {
        show()

        compose.onNode(hasText("Lender") and hasSetTextAction()).performTextReplacement("HDFC Bank")

        changes shouldBe listOf(LoanEditChange.Lender("HDFC Bank"))
    }

    // --- keyboards and the Done key

    @Test
    fun `each number field asks for the right keyboard and the last text field says Done`() {
        show()

        val number = EditorInfo.TYPE_CLASS_NUMBER
        (inputTypeOf("Tenure in months (optional)") and EditorInfo.TYPE_MASK_CLASS) shouldBe number
        (inputTypeOf("EMIs already paid") and EditorInfo.TYPE_MASK_CLASS) shouldBe number
        (inputTypeOf("Loan account, last 4 digits (optional)") and EditorInfo.TYPE_MASK_CLASS) shouldBe number
        // A rate and an amount have a decimal point.
        val rate = inputTypeOf("Interest rate (optional)")
        (rate and EditorInfo.TYPE_NUMBER_FLAG_DECIMAL) shouldBe EditorInfo.TYPE_NUMBER_FLAG_DECIMAL
        val amount = inputTypeOf("EMI amount")
        (amount and EditorInfo.TYPE_NUMBER_FLAG_DECIMAL) shouldBe EditorInfo.TYPE_NUMBER_FLAG_DECIMAL
        // The tenure has no decimal point.
        (inputTypeOf("Tenure in months (optional)") and EditorInfo.TYPE_NUMBER_FLAG_DECIMAL) shouldBe 0

        imeActionOf("Lender") shouldBe ImeAction.Next
        imeActionOf("Interest rate (optional)") shouldBe ImeAction.Next
        imeActionOf("Loan account, last 4 digits (optional)") shouldBe ImeAction.Done
    }

    // --- errors, each under its own field

    @Test
    fun `each field shows its own error under it`() {
        show(
            loaded.copy(
                lender = FieldState("", FieldError.Required),
                emiAmount = FieldState("x", FieldError.InvalidAmount),
                tenure = FieldState("601", FieldError.OutOfRange(1, 600)),
                emisPaid = FieldState("240", FieldError.OutOfRange(0, 239)),
                rate = FieldState("8.555", FieldError.InvalidRate),
                fragment = FieldState("12a4", FieldError.InvalidLastFour),
                accountError = FieldError.Required,
                accountId = null,
            ),
        )

        compose.onNode(hasText("Lender") and hasText("Required")).assertExists()
        compose.onAllNodesWithText("Required").fetchSemanticsNodes().size shouldBe 1
        compose.onNodeWithText("Enter a valid amount").assertIsDisplayed()
        compose.onNodeWithText("Enter a whole number from 1 to 600").assertIsDisplayed()
        compose.onNodeWithText("Enter a whole number from 0 to 239").assertIsDisplayed()
        compose.onNodeWithText("Enter a rate from 0 to 100 with at most two decimals").assertIsDisplayed()
        compose.onNodeWithText("Enter exactly 4 digits").assertIsDisplayed()
        errorOf("Pays from") shouldBe "Required"
    }

    @Test
    fun `a first unpaid EMI that is too old asks for the EMIs already paid on that field`() {
        show(loaded.copy(emisPaid = FieldState("0", FieldError.SetEmisPaid)))

        compose.onNodeWithText("Set how many EMIs were already paid").assertIsDisplayed()
    }

    // --- the EMI schedule section

    @Test
    fun `a new loan offers the schedule with tracking on, Ask me first chosen and no account yet`() {
        show(loaded.copy(accountId = null))

        compose.onNodeWithText("EMI schedule").assertIsDisplayed()
        compose.onNodeWithText("Track upcoming EMIs").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsOn()
        fieldExists("Pays from") shouldBe true
        compose.onNode(isSelectable() and hasText("Ask me first")).assertIsSelected()
        compose.onNode(isSelectable() and hasText("Add automatically")).assertIsNotSelected()
    }

    @Test
    fun `the Pays from field says its account's name once, as one button`() {
        show(loaded.copy(accountNames = mapOf(hdfc to "HDFC Savings")))

        fieldExists("Pays from, HDFC Savings") shouldBe true
    }

    @Test
    fun `choosing Add automatically asks for that mode`() {
        show()

        compose.onNodeWithText("Add automatically").performClick()

        changes shouldBe listOf(LoanEditChange.Mode(RuleMode.AUTO))
        compose.onNode(isSelectable() and hasText("Add automatically")).assertIsSelected()
    }

    @Test
    fun `switching Track upcoming EMIs off removes the account, the mode and the preview`() {
        show(paid(tenure = "240", paid = "36"))
        exists("Ask me first") shouldBe true
        exists("First EMI to track: Jan 5, 2026") shouldBe true

        compose.onNode(isToggleable()).performClick()

        changes shouldBe listOf(LoanEditChange.Track(false))
        fieldExists("Pays from") shouldBe false
        exists("Ask me first") shouldBe false
        exists("First EMI to track: Jan 5, 2026") shouldBe false
        // The switch itself stays, now off.
        compose.onNodeWithText("Track upcoming EMIs").assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun `an edited loan's switch is on and cannot be turned off here`() {
        show(paid(tenure = "240", paid = "36").copy(editing = true, tracking = true))

        compose.onNode(isToggleable()).assertIsOn()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onNode(isToggleable()).performClick()
        changes shouldBe emptyList()
    }

    // --- the preview

    @Test
    fun `36 paid of 240 from 5 Jan 2023 says the first EMI to track and that twelve past EMIs will wait`() {
        show(paid(tenure = "240", paid = "36"))

        compose.onNodeWithText("First EMI to track: Jan 5, 2026").assertIsDisplayed()
        compose.onNodeWithText("12 past EMIs will wait for you").assertIsDisplayed()
    }

    @Test
    fun `Add automatically says the past EMIs will be added now`() {
        show(paid(tenure = "240", paid = "36", mode = RuleMode.AUTO))

        compose.onNodeWithText("12 past EMIs will be added now").assertIsDisplayed()
        exists("12 past EMIs will wait for you") shouldBe false
    }

    @Test
    fun `one past EMI is singular`() {
        // First unpaid EMI on 5 Dec 2026: one EMI is due, three days ago.
        show(paid(tenure = "12", paid = "0", on = LocalDate.of(2026, 12, 5)))

        compose.onNodeWithText("1 past EMI will wait for you").assertIsDisplayed()
    }

    @Test
    fun `an EMI that falls due today says so in the words of a rule`() {
        show(paid(tenure = "12", paid = "0", on = today))

        compose.onNodeWithText("It falls due today and will wait for you").assertIsDisplayed()
        compose.onNodeWithText("First EMI to track: Dec 8, 2026").assertIsDisplayed()
    }

    @Test
    fun `a first EMI still to come says when, and nothing about past EMIs`() {
        show(paid(tenure = "12", paid = "0", on = LocalDate.of(2027, 1, 5)))

        compose.onNodeWithText("First EMI to track: Jan 5, 2027").assertIsDisplayed()
        compose.onAllNodesWithText("past EMI", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `no preview while the tenure is refused`() {
        show(paid(tenure = "601", paid = "36"))

        compose.onAllNodesWithText("First EMI to track", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    // --- an edit: the read-only facts

    @Test
    fun `editing shows the first EMI and the EMIs already paid as facts, with no date field or text field for them`() {
        show(paid(tenure = "240", paid = "36").copy(editing = true))

        compose.onNodeWithText("Edit loan").assertIsDisplayed()
        // One merged fact each: its label and its value together.
        compose.onNode(hasText("First EMI on") and hasText("Jan 5, 2023")).assertExists()
        compose.onNode(hasText("EMIs already paid") and hasText("36")).assertExists()
        fieldExists("First EMI on, Jan 5, 2023") shouldBe false
        compose.onAllNodes(hasText("EMIs already paid") and hasSetTextAction()).assertCountEquals(0)
        compose
            .onNodeWithText("These are fixed once a loan is added. To change them, delete it and add it again.")
            .assertIsDisplayed()
        // Everything else stays a field.
        compose.onNode(hasText("EMI amount") and hasSetTextAction()).assertExists()
    }

    @Test
    fun `an edited loan with a schedule shows the section, and one without shows none`() {
        show(paid(tenure = "240", paid = "36").copy(editing = true, tracking = true))
        compose.onNodeWithText("EMI schedule").assertIsDisplayed()
        // The schedule exists already: no past-EMI preview.
        compose.onAllNodesWithText("First EMI to track", substring = true).fetchSemanticsNodes().size shouldBe 0

        update(paid(tenure = "240", paid = "36").copy(editing = true, tracking = false))

        exists("EMI schedule") shouldBe false
        exists("Track upcoming EMIs") shouldBe false
        fieldExists("Pays from") shouldBe false
    }

    // --- TalkBack and touch size

    @Test
    fun `the switch is one node that says its label once and its state`() {
        show()

        val switches = compose.onAllNodes(isToggleable())
        switches.assertCountEquals(1)
        val node = switches[0].fetchSemanticsNode()
        node.config.getOrNull(SemanticsProperties.Role) shouldBe Role.Switch
        // The label is the merged node's own text, and nothing else says it.
        compose.onAllNodesWithText("Track upcoming EMIs").fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `every action is at least 48dp high and wide enough to tap`() {
        show(loaded.copy(accountId = null))
        val targets =
            listOf(
                compose.onNode(isToggleable()),
                compose.onNodeWithContentDescription("Pays from"),
                compose.onNodeWithContentDescription("First EMI on, Jan 5, 2023"),
                compose.onNodeWithText("Ask me first"),
                compose.onNodeWithText("Add automatically"),
                compose.onNodeWithText("Save"),
                compose.onNodeWithContentDescription("Back"),
            )

        targets.forEach { node ->
            val bounds = node.fetchSemanticsNode().touchBoundsInRoot
            (bounds.height / density >= MIN_TARGET) shouldBe true
            (bounds.width / density >= MIN_TARGET) shouldBe true
        }
    }

    @Test
    fun `the switch row is drawn at least 48dp high`() {
        show()

        val drawn = compose.onNode(isToggleable()).fetchSemanticsNode().boundsInRoot
        (drawn.height / density >= MIN_TARGET) shouldBe true
    }

    @Test
    fun `a field's label and typed value are spoken once as one text field`() {
        show(loaded.copy(lender = FieldState("HDFC Bank")))

        compose
            .onAllNodes(hasText("Lender") and hasText("HDFC Bank") and hasSetTextAction())
            .assertCountEquals(1)
        compose.onAllNodesWithText("HDFC Bank").fetchSemanticsNodes().size shouldBe 1
    }

    private companion object {
        const val MIN_TARGET = 48f
    }
}
