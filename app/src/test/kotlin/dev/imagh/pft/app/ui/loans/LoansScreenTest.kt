package dev.imagh.pft.app.ui.loans

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.summary
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanLists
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
 * The Loans list drawn from [LoansUiState] alone (slice F6a, plan FD13): what each row says and that it says it once,
 * the collapsed Closed section, the empty state, what is not drawn before the first read, and the add button and a
 * row's tap, which exist only when the screen is given somewhere to go. The real database and the navigation are
 * `LoansFlowTest`'s.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class LoansScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val opened = mutableListOf<LoanId>()
    private var added = 0
    private var backs = 0
    private var density = 1f

    private val home = summary(loan(name = "Home loan"), paid = 38)
    private val car = summary(loan(name = "Car loan", rupees = 9_500, tenure = null), paid = 2)
    private val phone = summary(loan(name = "iPhone EMI", rupees = 4_500, tenure = 12), paid = 12)
    private val laptop =
        summary(loan(name = "Laptop", rupees = 3_000, tenure = 12, closedOn = LocalDate.of(2026, 11, 1)), paid = 5)

    private fun show(
        lists: LoanLists,
        loaded: Boolean = true,
        withNavigation: Boolean = true,
    ) {
        val actions =
            LoansActions(
                add = if (withNavigation) ({ added++ }) else null,
                open = if (withNavigation) ({ opened += it }) else null,
                back = { backs++ },
            )
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) { LoansScreen(LoansUiState(loaded, lists), actions) }
        }
        compose.waitForIdle()
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Whether the row that says [text] can be tapped: it, or an ancestor of it, has a click action. */
    private fun tappable(text: String) =
        compose
            .onAllNodes(hasText(text) and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .fetchSemanticsNodes()
            .isNotEmpty()

    /** Whether the caption is drawn anywhere: a cleared node is in the unmerged tree only. */
    private fun captionDrawn() =
        compose.onAllNodesWithText("left to pay", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** How many nodes of the merged tree say [words], in their text or their description. */
    private fun nodesSaying(words: String): Int =
        compose
            .onAllNodes(SemanticsMatcher("says $words") { it.says(words) })
            .fetchSemanticsNodes()
            .size

    private fun SemanticsNode.says(words: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(words) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(words) }

    @Test
    fun `before the first read nothing is listed and it does not say there are no loans`() {
        show(LoanLists(emptyList(), emptyList()), loaded = false)

        compose.onNodeWithText("Loans").assertIsDisplayed()
        has("No loans yet") shouldBe false
        has("None yet") shouldBe false
    }

    @Test
    fun `an open loan with a tenure reads its name, EMI, paid count, meter and what is left, each once`() {
        show(LoanLists(listOf(home), emptyList()))

        compose.onNodeWithText("Home loan").assertIsDisplayed()
        compose.onNodeWithText("₹25,000.00 a month · 38 of 240 paid").assertIsDisplayed()
        compose.onNodeWithText("left to pay", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("left to pay, ₹50,50,000.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Progress 15%").assertIsDisplayed()
        nodesSaying("Home loan") shouldBe 1
        nodesSaying("₹50,50,000.00") shouldBe 1
        nodesSaying("38 of 240 paid") shouldBe 1
        nodesSaying("Progress 15%") shouldBe 1
        compose.onAllNodesWithContentDescription("Balance", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a loan with no tenure reads only its paid count, with no meter and nothing left`() {
        show(LoanLists(listOf(car), emptyList()))

        compose.onNodeWithText("₹9,500.00 a month · 2 paid").assertIsDisplayed()
        captionDrawn() shouldBe false
        compose.onAllNodesWithContentDescription("Progress", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `an all paid loan says All paid and shows nothing left to pay`() {
        show(LoanLists(listOf(phone), emptyList()))

        compose.onNodeWithText("All paid").assertIsDisplayed()
        compose.onNodeWithText("₹4,500.00 a month · 12 of 12 paid").assertIsDisplayed()
        captionDrawn() shouldBe false
        compose.onNodeWithContentDescription("Progress 100%").assertIsDisplayed()
    }

    @Test
    fun `the closed section is collapsed with its count until its header is tapped, then shows Closed`() {
        show(LoanLists(listOf(home), listOf(laptop)))

        compose.onNodeWithText("Closed (1)").assertIsDisplayed()
        has("Laptop") shouldBe false
        compose.onNodeWithText("Closed (1)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Laptop").assertIsDisplayed()
        compose.onNodeWithText("Closed").assertIsDisplayed()
        // A closed loan has nothing left to pay: only the open loan carries that caption.
        compose.onAllNodesWithText("left to pay", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `the subtitle counts the open loans, closed ones left out`() {
        show(LoanLists(listOf(home, car), listOf(laptop)))

        compose.onNodeWithText("2 open").assertIsDisplayed()
    }

    @Test
    fun `with no loans it says so, explains what to add, and offers to add one`() {
        show(LoanLists(emptyList(), emptyList()))

        compose.onNodeWithText("No loans yet").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Add a home, car or phone EMI to see what is left to pay and to log each EMI as it falls due.",
            ).assertIsDisplayed()
        compose.onNodeWithText("None yet").assertIsDisplayed()
        compose.onNodeWithText("Add loan").assertIsDisplayed().performClick()
        added shouldBe 1
    }

    @Test
    fun `the add button is the labelled plus, at least 48dp, and runs the add action`() {
        show(LoanLists(listOf(home), emptyList()))

        val touch = compose.onNodeWithContentDescription("Add loan").fetchSemanticsNode().touchBoundsInRoot
        assertTrue("the add button is ${touch.height / density}dp tall", touch.height / density >= 48f)
        assertTrue("the add button is ${touch.width / density}dp wide", touch.width / density >= 48f)
        compose.onNodeWithContentDescription("Add loan").performClick()
        added shouldBe 1
    }

    @Test
    fun `without somewhere to go there is no add button and no row is tappable`() {
        show(LoanLists(listOf(home), emptyList()), withNavigation = false)

        compose.onAllNodesWithContentDescription("Add loan").fetchSemanticsNodes().size shouldBe 0
        has("Home loan") shouldBe true
        tappable("Home loan") shouldBe false
    }

    @Test
    fun `tapping a row opens that loan`() {
        show(LoanLists(listOf(home, car), emptyList()))

        tappable("Car loan") shouldBe true
        compose.onNodeWithText("Car loan").performClick()

        opened shouldBe listOf(car.loan.meta.id)
    }

    @Test
    fun `the closed section header is at least 48dp tall`() {
        show(LoanLists(listOf(home), listOf(laptop)))

        val touch = compose.onNodeWithText("Closed (1)").fetchSemanticsNode().touchBoundsInRoot
        assertTrue("the header is ${touch.height / density}dp tall", touch.height / density >= 48f)
    }

    @Test
    fun `Back runs the back action`() {
        show(LoanLists(listOf(home), emptyList()))

        compose.onNodeWithContentDescription("Back").performClick()

        backs shouldBe 1
    }
}
