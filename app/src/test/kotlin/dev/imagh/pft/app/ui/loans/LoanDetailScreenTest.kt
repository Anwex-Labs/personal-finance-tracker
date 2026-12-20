package dev.imagh.pft.app.ui.loans

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.loans.LoanFixtures.entry
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.read
import dev.imagh.pft.app.ui.recurring.RecurringActions
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.TransactionId
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The loan detail drawn from [LoanDetailUiState] alone (slice F6c, plan FD13): what the header and the body say and
 * that they say it once, which row or button does what, the bar and the overflow by state, that every control is at
 * least 48dp and that every one is off while an action is in flight. Hand-built reads ([LoanFixtures.read]): no
 * repositories. Today is 8 Dec 2026; amounts and dates read in the test locale (en-US). The flow, with real Room and
 * navigation, is `LoanDetailFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class LoanDetailScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val sheets = mutableListOf<LocalDate>()
    private val taken = mutableListOf<LoanAction>()
    private val opened = mutableListOf<TransactionId>()
    private var edits = 0
    private var setUps = 0
    private var density = 1f

    private fun show(state: LoanDetailUiState) {
        val actions =
            LoanDetailActions(
                onBack = {},
                onEdit = { scheduleOnly -> if (scheduleOnly) setUps++ else edits++ },
                onOpenTransaction = { opened += it },
                onOpenSheet = { sheets += it },
                onAction = { taken += it },
                sheet = RecurringActions(openDue = {}, changeSheet = {}, dismissSheet = {}, confirm = {}, skip = {}),
            )
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) { LoanDetailScreen(state, actions, snackbars) }
        }
        compose.waitForIdle()
    }

    private fun state(
        read: LoanDetailRead,
        working: Boolean = false,
    ) = LoanDetailUiState(loaded = true, today = LocalDate.of(2026, 12, 8), read = read, working = working)

    /** The plan's home loan: HDFC Bank ending 1234, 36 paid before tracking and 2 linked, with its schedule. */
    private val home = loan(fragment = "1234", before = 36, principalRupees = 5_000_000, rateBps = 855)
    private val homeRead = read(home, paid = 38)

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** True when the node that says [text] has a click action. */
    private fun clickable(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .contains(SemanticsActions.OnClick)

    private fun assertTarget(
        what: String,
        height: Float,
        width: Float,
    ) {
        assertTrue("$what is ${height / density}dp tall", height / density >= MIN_TARGET)
        assertTrue("$what is ${width / density}dp wide", width / density >= MIN_TARGET)
    }

    private fun assertTarget(text: String) {
        val bounds = compose.onNodeWithText(text).fetchSemanticsNode().touchBoundsInRoot
        assertTarget(text, bounds.height, bounds.width)
    }

    // --- what is drawn

    @Test
    fun `nothing but the header is drawn before the first read, and no bar`() {
        show(LoanDetailUiState())

        compose.onNodeWithText("Loan").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        listOf("Edit", "EMIs", "Lender", "Set up EMI schedule", "Close loan").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(0)
        }
        compose.onAllNodesWithContentDescription("More options").assertCountEquals(0)
    }

    @Test
    fun `the title, subtitle, hero, caption, meter and progress line are each said once`() {
        show(state(homeRead))

        compose.onAllNodesWithText("Home loan").assertCountEquals(1)
        compose.onAllNodesWithText("HDFC Bank ··1234").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Expense, ₹25,000.00").assertCountEquals(1)
        compose.onAllNodesWithText("a month").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Progress 15%").assertCountEquals(1)
        compose.onAllNodesWithText("38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042").assertCountEquals(1)
        compose.onAllNodesWithText("Includes 36 EMIs paid before tracking").assertCountEquals(1)
    }

    @Test
    fun `a converted purchase row carries the Converted to EMI chip once and an EMI row has none`() {
        val emi = entry("t-emi", LocalDate.of(2026, 12, 5), title = "Home loan EMI")
        val purchase =
            entry("t-phone", LocalDate.of(2026, 3, 14), rupees = 72_000, title = "Phone", convertedBy = home.meta.id)
        show(state(read(home, paid = 38, emis = listOf(emi), converted = listOf(purchase))))

        compose.onAllNodesWithText("Converted to EMI", useUnmergedTree = true).assertCountEquals(1)
        val phoneWords = "Phone, Uncategorised, HDFC Savings, Expense, ₹72,000.00, Converted to EMI"
        compose.onAllNodesWithContentDescription(phoneWords).assertCountEquals(1)
        compose
            .onAllNodesWithContentDescription("Home loan EMI, Uncategorised, HDFC Savings, Expense, ₹25,000.00")
            .assertCountEquals(1)
    }

    @Test
    fun `the meter and the progress line are one node, so a screen reader says them together once`() {
        show(state(homeRead))

        val node = compose.onNodeWithContentDescription("Progress 15%").fetchSemanticsNode()
        node.config.contains(SemanticsActions.OnClick) shouldBe false
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        texts shouldContainExactly
            listOf(
                "38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042",
                "Includes 36 EMIs paid before tracking",
            )
    }

    @Test
    fun `each fact the loan has is listed once, and the facts it lacks are left out`() {
        show(state(homeRead))

        listOf(
            "Lender" to "HDFC Bank",
            "Principal" to "₹50,00,000.00",
            "Interest rate" to "8.55%",
            "First EMI" to "Jan 5, 2023",
            "Tenure" to "240 months",
            "Schedule" to "Pays from HDFC Savings · asks you",
        ).forEach { (label, value) ->
            compose.onAllNodesWithText(label).assertCountEquals(1)
            compose.onAllNodesWithText(value).assertCountEquals(1)
        }
    }

    @Test
    fun `a loan with no principal, rate or tenure lists none of them and says the tenure is not set`() {
        show(state(read(loan(tenure = null), paid = 2, rule = null)))

        listOf("Principal", "Interest rate", "Tenure", "Schedule").forEach { has(it) shouldBe false }
        compose.onNodeWithText("2 EMIs paid · Tenure not set").assertIsDisplayed()
        // No tenure, no bar.
        compose.onAllNodesWithContentDescription("Progress", substring = true).assertCountEquals(0)
    }

    // --- the next EMI

    @Test
    fun `the next EMI says its date and both of its buttons open the sheet for that date`() {
        show(state(homeRead))

        compose.onNodeWithText("Next EMI Jan 5, 2027").assertIsDisplayed()
        compose.onNodeWithText("Confirm early").performClick()
        compose.onNodeWithText("Skip").performClick()

        sheets shouldContainExactly listOf(LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 5))
    }

    @Test
    fun `a loan with no schedule offers Set up EMI schedule instead, and it opens the form for the schedule only`() {
        show(state(read(home, paid = 38, rule = null)))

        has("Next EMI Jan 5, 2027") shouldBe false
        has("Confirm early") shouldBe false
        clickable("Set up EMI schedule") shouldBe true
        compose.onNodeWithText("Set up EMI schedule").performClick()

        setUps shouldBe 1
        edits shouldBe 0
    }

    @Test
    fun `a loan with a schedule but no date left offers neither the next EMI nor the set up`() {
        show(state(read(home, paid = 38, nextDue = null)))

        has("Next EMI Jan 5, 2027") shouldBe false
        has("Set up EMI schedule") shouldBe false
    }

    // --- closed and all paid

    @Test
    fun `a closed loan says Closed, has no next EMI or set up, and offers Reopen not Close`() {
        val closed = loan(closedOn = LocalDate.of(2026, 12, 1))
        show(state(read(closed, paid = 38, rule = null)))

        compose.onAllNodesWithText("Closed").assertCountEquals(1)
        has("Set up EMI schedule") shouldBe false
        has("Next EMI Jan 5, 2027") shouldBe false
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Reopen loan").assertIsDisplayed()
        compose.onNodeWithText("Delete loan").assertIsDisplayed()
        has("Close loan") shouldBe false
        compose.onNodeWithText("Reopen loan").performClick()

        taken shouldContainExactly listOf(LoanAction.Reopen)
    }

    @Test
    fun `an open loan's overflow offers Close and Delete, each running its action`() {
        show(state(homeRead))

        compose.onNodeWithContentDescription("More options").performClick()
        has("Reopen loan") shouldBe false
        compose.onNodeWithText("Close loan").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete loan").performClick()

        taken shouldContainExactly listOf(LoanAction.Close, LoanAction.Delete)
    }

    @Test
    fun `an all paid loan says All paid and shows a Close loan row that is not the overflow's`() {
        val done = loan(tenure = 12, before = 11)
        show(state(read(done, paid = 12, rule = null)))

        compose.onAllNodesWithText("All paid").assertCountEquals(1)
        compose.onAllNodesWithText("Close loan").assertCountEquals(1)
        clickable("Close loan") shouldBe true
        has("Closed") shouldBe false
        has("Set up EMI schedule") shouldBe false
        compose.onNodeWithText("Close loan").performClick()

        taken shouldContainExactly listOf(LoanAction.Close)
    }

    @Test
    fun `a loan that is not all paid shows no Close loan row outside the overflow`() {
        show(state(homeRead))

        has("Close loan") shouldBe false
        has("All paid") shouldBe false
    }

    // --- the bar and the controls

    @Test
    fun `Edit is the bar's action and opens the ordinary edit form`() {
        show(state(homeRead))

        compose.onNodeWithText("Edit").assertIsEnabled().performClick()

        edits shouldBe 1
        setUps shouldBe 0
    }

    @Test
    fun `every control is at least 48dp`() {
        show(state(homeRead))

        assertTarget("Edit")
        assertTarget("Confirm early")
        assertTarget("Skip")
        val more = compose.onNodeWithContentDescription("More options").fetchSemanticsNode().touchBoundsInRoot
        assertTarget("More options", more.height, more.width)
        val back = compose.onNodeWithContentDescription("Back").fetchSemanticsNode().touchBoundsInRoot
        assertTarget("Back", back.height, back.width)
    }

    @Test
    fun `the Set up EMI schedule and Close loan rows are at least 48dp high`() {
        show(state(read(home, paid = 38, rule = null)))
        assertTarget("Set up EMI schedule")
    }

    @Test
    fun `the Close loan row of an all paid loan is at least 48dp high`() {
        show(state(read(loan(tenure = 12, before = 11), paid = 12, rule = null)))
        assertTarget("Close loan")
    }

    @Test
    fun `while an action is in flight every button is off and the rows do nothing`() {
        show(state(read(home, paid = 38, rule = null), working = true))

        compose.onNodeWithText("Edit").assertIsNotEnabled()
        compose.onNodeWithContentDescription("More options").assertIsNotEnabled()
        clickable("Set up EMI schedule") shouldBe false
    }

    @Test
    fun `while an action is in flight the next EMI's buttons are off too`() {
        show(state(homeRead, working = true))

        compose.onNodeWithText("Confirm early").assertIsNotEnabled()
        compose.onNodeWithText("Skip").assertIsNotEnabled()
    }

    private companion object {
        const val MIN_TARGET = 48f
    }
}
