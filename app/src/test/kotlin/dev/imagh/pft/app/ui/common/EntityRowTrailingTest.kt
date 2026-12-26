package dev.imagh.pft.app.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The trailing figure of an `EntityRow` (slice C C4d): a [RowAmount] drawn by `MoneyText` at the end of the row.
 * It is spoken once, a negative balance is red with a minus and its own spoken word, it sits beside the overflow
 * menu without breaking it, a row without one is unchanged, and at 200% text the title is not squeezed away.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class EntityRowTrailingTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var negativeColour = Color.Unspecified
    private var positiveColour = Color.Unspecified
    private val invoked = mutableListOf<String>()

    private fun row(
        title: String,
        trailing: RowAmount? = null,
        actions: List<String> = emptyList(),
    ) = EntityRow(
        key = title,
        title = title,
        supporting = "Bank · ••1234",
        onClick = { invoked += "open $title" },
        actions = actions.map { label -> RowAction(label) { invoked += "$label $title" } },
        trailing = trailing,
    )

    private fun show(
        vararg rows: EntityRow,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                negativeColour = PftTheme.money.negative
                positiveColour = MaterialTheme.colorScheme.onSurface
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    EntityListScreen(
                        title = "Accounts",
                        active = rows.toList(),
                        archived = emptyList(),
                        emptyMessage = "No accounts yet",
                        snackbarHost = { SnackbarHost(snackbars) },
                        onBack = null,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    private fun balance(rupees: Long) = RowAmount(Paise(rupees * 100), MoneySemantic.Balance)

    /** How many nodes of the merged tree say [figure], in their text or their description. */
    private fun nodesSaying(figure: String): Int =
        compose
            .onAllNodes(SemanticsMatcher("says $figure") { it.says(figure) })
            .fetchSemanticsNodes()
            .size

    private fun SemanticsNode.says(figure: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(figure) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(figure) }

    @Test
    fun `a trailing balance is drawn at the end of the row and spoken as a balance`() {
        show(row("HDFC Savings", balance(10_500)))

        compose.onNodeWithContentDescription("Balance, ₹10,500.00").assertIsDisplayed()
        compose.onNodeWithText("HDFC Savings").assertIsDisplayed()
    }

    @Test
    fun `the figure is spoken by one node only, not again by the row`() {
        show(row("HDFC Savings", balance(10_500)))

        nodesSaying("₹10,500.00") shouldBe 1
    }

    @Test
    fun `a negative balance has its minus, its own spoken word and the negative colour`() {
        show(row("Axis Card", balance(-2_500)), row("HDFC Savings", balance(10_500)))

        compose.onNodeWithContentDescription("Negative balance, ₹2,500.00").assertIsDisplayed()
        val negative =
            compose
                .onNodeWithText("−₹2,500.00", useUnmergedTree = true)
                .layout()
                .layoutInput.style.color
        val positive =
            compose
                .onNodeWithText("₹10,500.00", useUnmergedTree = true)
                .layout()
                .layoutInput.style.color
        assertEquals(negativeColour, negative)
        assertEquals(positiveColour, positive)
        assertNotEquals(negative, positive)
    }

    @Test
    fun `a row without a trailing figure draws no money at all`() {
        show(row("HDFC Savings"))

        compose.onAllNodesWithContentDescription("Balance", substring = true).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithText("₹", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `tapping the row still opens it, and the overflow menu beside the figure still lists its actions`() {
        show(row("HDFC Savings", balance(10_500), actions = listOf("Archive", "Delete")))

        compose.onNodeWithText("HDFC Savings").performClick()
        compose.onNodeWithContentDescription("Actions for HDFC Savings").performClick()
        val menu =
            compose
                .onAllNodes(hasAnyAncestor(isPopup()) and hasClickAction())
                .fetchSemanticsNodes()
                .map { node ->
                    node.config
                        .getOrNull(SemanticsProperties.Text)
                        .orEmpty()
                        .joinToString("") { it.text }
                }
        compose.onNodeWithText("Delete").performClick()

        invoked shouldBe listOf("open HDFC Savings", "Delete HDFC Savings")
        menu shouldBe listOf("Archive", "Delete")
    }

    @Test
    fun `at normal size the figure sits beside the title, at its end`() {
        show(row("HDFC Savings", balance(10_500)))

        val title = compose.onNodeWithText("HDFC Savings", useUnmergedTree = true).bounds()
        val figure = compose.onNodeWithContentDescription("Balance, ₹10,500.00").bounds()
        assertTrue("the figure starts at ${figure.left}, before the title's ${title.right}", figure.left >= title.right)
    }

    // ---- the caption under the figure (slice F6a) ----

    private fun leftToPay(rupees: Long) = RowAmount(Paise(rupees * 100), MoneySemantic.Balance, caption = "left to pay")

    @Test
    fun `a caption is drawn under the figure, at the end of the title line`() {
        show(row("Home loan", leftToPay(51_00_000)))

        val figure = compose.onNodeWithText("₹51,00,000.00", useUnmergedTree = true).bounds()
        val caption = compose.onNodeWithText("left to pay", useUnmergedTree = true).bounds()
        val title = compose.onNodeWithText("Home loan", useUnmergedTree = true).bounds()
        assertTrue("caption top ${caption.top} is above figure bottom ${figure.bottom}", caption.top >= figure.bottom)
        assertTrue("the figure starts at ${figure.left}, before the title's ${title.right}", figure.left >= title.right)
    }

    @Test
    fun `a captioned figure is spoken once with the caption in place of the word Balance`() {
        show(row("Home loan", leftToPay(51_00_000)))

        compose.onNodeWithContentDescription("left to pay, ₹51,00,000.00").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Balance", substring = true).fetchSemanticsNodes().size shouldBe 0
        nodesSaying("₹51,00,000.00") shouldBe 1
        nodesSaying("left to pay") shouldBe 1
    }

    @Test
    fun `a negative captioned figure keeps its minus in the spoken line`() {
        show(row("Home loan", RowAmount(Paise(-2_500_00), MoneySemantic.Balance, caption = "left to pay")))

        compose.onNodeWithContentDescription("left to pay, −₹2,500.00").assertIsDisplayed()
    }

    @Test
    fun `at 200 percent the caption goes with the figure under the supporting line, each said once`() {
        show(row("Home loan", leftToPay(51_00_000)), fontScale = 2f)

        val supporting = compose.onNodeWithText("Bank · ••1234", useUnmergedTree = true).bounds()
        val figure = compose.onNodeWithText("₹51,00,000.00", useUnmergedTree = true).bounds()
        val caption = compose.onNodeWithText("left to pay", useUnmergedTree = true).bounds()
        assertTrue("figure ${figure.top} is above supporting ${supporting.bottom}", figure.top >= supporting.bottom)
        assertTrue("caption top ${caption.top} is above figure bottom ${figure.bottom}", caption.top >= figure.bottom)
        compose.onNodeWithText("₹51,00,000.00", useUnmergedTree = true).layout().assertShownInFull()
        nodesSaying("₹51,00,000.00") shouldBe 1
        nodesSaying("left to pay") shouldBe 1
    }

    @Test
    fun `at 200 percent text the title keeps whole words and the figure moves under it in full`() {
        show(row("HDFC Savings", balance(12_500_000)), fontScale = 2f)

        val titleNode = compose.onNodeWithText("HDFC Savings", useUnmergedTree = true)
        val title = titleNode.layout()
        val titleBottom = titleNode.bounds().bottom
        val figureTop = compose.onNodeWithContentDescription("Balance, ₹1,25,00,000.00").bounds().top
        val figure = compose.onNodeWithText("₹1,25,00,000.00", useUnmergedTree = true).layout()
        // Two words may take two lines; a title squeezed to a letter or two per line takes many.
        assertTrue("the title is squeezed to ${title.lineCount} lines", title.lineCount <= 2)
        assertTrue("the figure (top $figureTop) is not under the title (bottom $titleBottom)", figureTop >= titleBottom)
        figure.assertShownInFull()
        nodesSaying("₹1,25,00,000.00") shouldBe 1
    }

    // ---- a figure that is not money (slice G5a) ----

    private fun percent(
        title: String,
        badge: RowBadge? = null,
    ) = row(title).copy(trailingText = "55%", badge = badge)

    private fun drawn(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).bounds()

    @Test
    fun `a trailing text ends the title's line, with no badge or money on the row, and is said once`() {
        show(percent("Emergency fund"))

        val title = drawn("Emergency fund")
        val figure = drawn("55%")
        val supporting = drawn("Bank · ••1234")
        assertTrue("the text starts at ${figure.left}, before the title's ${title.right}", figure.left >= title.right)
        assertTrue("the text (top ${figure.top}) is not on the title's line", figure.top < title.bottom)
        assertTrue("the text ends at ${figure.bottom}, under the supporting line", figure.bottom <= supporting.top)
        nodesSaying("55%") shouldBe 1
    }

    @Test
    fun `a trailing text follows the badge at the end of the title line`() {
        show(percent("Goa trip", RowBadge("Reached", MoneyTone.Positive)))

        val badge = drawn("Reached")
        val figure = drawn("55%")
        assertTrue("the text starts at ${figure.left}, before the badge's ${badge.right}", figure.left >= badge.right)
        assertTrue("the text (top ${figure.top}) is not on the badge's line", figure.top < badge.bottom)
        nodesSaying("55%") shouldBe 1
        nodesSaying("Reached") shouldBe 1
    }

    @Test
    fun `at 200 percent the trailing text goes under the supporting line, in full and said once`() {
        show(percent("Emergency fund"), fontScale = 2f)

        val supporting = drawn("Bank · ••1234")
        val figure = drawn("55%")
        assertTrue("text ${figure.top} is above supporting ${supporting.bottom}", figure.top >= supporting.bottom)
        compose.onNodeWithText("55%", useUnmergedTree = true).layout().assertShownInFull()
        nodesSaying("55%") shouldBe 1
    }

    @Test
    fun `at 200 percent the trailing text keeps the figure's colour, not the supporting line's`() {
        show(percent("Emergency fund"), fontScale = 2f)

        val colour =
            compose
                .onNodeWithText("55%", useUnmergedTree = true)
                .layout()
                .layoutInput.style.color
        assertEquals(positiveColour, colour)
    }
}
