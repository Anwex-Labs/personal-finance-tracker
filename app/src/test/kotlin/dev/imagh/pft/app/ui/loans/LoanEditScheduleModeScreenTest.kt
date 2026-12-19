package dev.imagh.pft.app.ui.loans

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.AccountId
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The loan form in schedule mode (slice F6c, plan FD13): an existing loan opened only to give it an EMI schedule. It
 * is titled "Schedule EMIs" (opened from the detail's "Set up EMI schedule"), shows the loan as read-only facts
 * (nothing to type) and the schedule section, and says in one fixed sentence, where the preview would be, when the
 * first EMI to track is too long ago to schedule.
 * The ordinary form's own tests are `LoanEditScreenTest`; the flow is `LoanDetailFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class LoanEditScheduleModeScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 12, 8)
    private val hdfc = AccountId("a-hdfc")

    /** The plan's home loan, opened to give it a schedule. */
    private val home =
        LoanEditUiState(
            editing = true,
            loaded = true,
            lender = FieldState("HDFC Bank"),
            name = FieldState("Home loan"),
            emiAmount = FieldState("25,000.00"),
            firstEmiOn = LocalDate.of(2023, 1, 5),
            tenure = FieldState("240"),
            emisPaid = FieldState("36"),
            principal = FieldState("50,00,000.00"),
            rate = FieldState("8.55"),
            fragment = FieldState("1234"),
            tracking = true,
            accountId = hdfc,
            accountNames = mapOf(hdfc to "HDFC Savings"),
            today = today,
            scheduleMode = true,
        )

    private fun show(state: LoanEditUiState) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                LoanEditScreen(state, LoanEditActions(onChange = {}, save = {}), onBack = {})
            }
        }
        compose.waitForIdle()
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the form is titled Schedule EMIs, in full and once, and has no field to type in`() {
        show(home)

        // Not the detail row's "Set up EMI schedule" (cut to "Set up EMI sch..." as a title) and not "EMI schedule"
        // (the section heading's words: a screen reader would say them twice).
        compose.onAllNodesWithText("Schedule EMIs").assertCountEquals(1)
        compose.onNodeWithText("Schedule EMIs").assertIsDisplayed()
        compose.onAllNodesWithText("EMI schedule").assertCountEquals(1)
        has("Set up EMI schedule") shouldBe false
        has("Edit loan") shouldBe false
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun `the loan is shown as facts, each once, with its schedule section under them`() {
        show(home)

        listOf(
            "Lender" to "HDFC Bank",
            "Name" to "Home loan",
            "EMI amount" to "₹25,000.00",
            "First EMI" to "Jan 5, 2023",
            "Tenure" to "240 months",
            "EMIs already paid" to "36",
            "Principal" to "₹50,00,000.00",
            "Interest rate" to "8.55%",
            "Loan account" to "··1234",
        ).forEach { (label, value) ->
            compose.onAllNodesWithText(label).assertCountEquals(1)
            compose.onAllNodesWithText(value).assertCountEquals(1)
        }
        compose.onNodeWithText("EMI schedule").assertIsDisplayed()
        compose.onNodeWithText("Track upcoming EMIs").assertIsDisplayed()
        // The preview of the schedule it is about to write: 12 EMIs have fallen due since the first one to track.
        compose.onNodeWithText("First EMI to track: Jan 5, 2026").assertIsDisplayed()
    }

    @Test
    fun `a fact the loan does not have is left out`() {
        show(
            home.copy(
                name = FieldState(),
                tenure = FieldState(),
                principal = FieldState(),
                rate = FieldState(),
                fragment = FieldState(),
            ),
        )

        listOf("Name", "Tenure", "Principal", "Interest rate", "Loan account").forEach { has(it) shouldBe false }
        compose.onNodeWithText("Lender").assertIsDisplayed()
    }

    @Test
    fun `a first EMI too long ago says so in place of the preview, as a polite message`() {
        show(home.copy(firstEmiOn = LocalDate.of(2025, 1, 5), emisPaid = FieldState("0")))

        val sentence = "The first EMI to track is too long ago to schedule."
        compose.onNodeWithText(sentence).assertIsDisplayed()
        val live =
            compose
                .onNodeWithText(sentence)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.LiveRegion)
        live shouldBe LiveRegionMode.Polite
        has("First EMI to track: Jan 5, 2025") shouldBe false
    }

    @Test
    fun `a first EMI that is recent enough shows its preview and not the too long ago sentence`() {
        show(home)

        has("The first EMI to track is too long ago to schedule.") shouldBe false
        compose.onNodeWithText("First EMI to track: Jan 5, 2026").assertIsDisplayed()
    }

    @Test
    fun `an ordinary edit of a loan with a schedule still shows its fields, not facts`() {
        show(home.copy(scheduleMode = false))

        compose.onNodeWithText("Edit loan").assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() shouldBe true
    }
}
