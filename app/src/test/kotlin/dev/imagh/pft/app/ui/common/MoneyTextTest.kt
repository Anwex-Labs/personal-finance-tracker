package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.DisplayFont
import dev.imagh.pft.app.ui.theme.HeroSizeSteps
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.theme.heroSizeSteps
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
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
 * `MoneyText` with the real `PaiseFormat` from `:core:money` (plan §3.3, §5.2, UI-5, UI-10): the
 * exact text, the sign glyph, the spoken direction, the tone colour and the amount styles. The
 * hero's shrink-to-fit and the rolling digits are in the sections below. Native graphics gives
 * text its real width, which the shrink tests need.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class MoneyTextTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val minus = "−"
    private val tag = "money"

    private class Spec(
        val amount: Paise,
        val semantic: MoneySemantic,
        val size: MoneySize,
        val animate: Boolean,
    )

    private var spec by mutableStateOf<Spec?>(null)
    private var started = false

    /** Shows one amount; calling it again updates the same composition (a rule allows one `setContent`). */
    private fun show(
        amount: Paise,
        semantic: MoneySemantic,
        size: MoneySize = MoneySize.Row,
        animate: Boolean = false,
    ) {
        if (started) {
            // On the UI thread, so the write reaches the composition even with the clock paused.
            compose.runOnUiThread { spec = Spec(amount, semantic, size, animate) }
            compose.waitForIdle()
            return
        }
        spec = Spec(amount, semantic, size, animate)
        started = true
        compose.setContent {
            PftTheme(showPrefs) {
                spec?.let { MoneyText(it.amount, it.semantic, Modifier.testTag(tag), it.size, it.animate) }
            }
        }
    }

    /** The prefs `show` renders under: Cobalt by default, a test that pins the old hero font sets [serif]. */
    private var showPrefs = ThemePrefs(dynamicColor = false)

    /** The pre-Cobalt hero: Newsreader at 48sp. */
    private val serif = ThemePrefs(dynamicColor = false, displayFont = DisplayFont.BUNDLED_SERIF)

    private fun node() = compose.onNodeWithTag(tag)

    private fun SemanticsNodeInteraction.color(): Color = layout().layoutInput.style.color

    // --- text and sign ---------------------------------------------------------------------

    @Test
    fun `an expense of 12345678 paise shows exactly minus rupee 1,23,456_78`() {
        show(Paise(12_345_678), MoneySemantic.Expense)
        node().assertTextEquals("$minus₹1,23,456.78")
    }

    @Test
    fun `the minus is the true minus sign U+2212, not a hyphen`() {
        show(Paise(100), MoneySemantic.Expense)
        val text =
            node()
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        assertEquals('−', text.first())
    }

    @Test
    fun `income shows a plus sign`() {
        show(Paise(12_345_678), MoneySemantic.Income)
        node().assertTextEquals("+₹1,23,456.78")
    }

    @Test
    fun `a transfer has no sign`() {
        show(Paise(12_345_678), MoneySemantic.Transfer)
        node().assertTextEquals("₹1,23,456.78")
    }

    @Test
    fun `a positive balance has no sign and a negative balance has a minus`() {
        show(Paise(50_000), MoneySemantic.Balance)
        node().assertTextEquals("₹500.00")
        show(Paise(-50_000), MoneySemantic.Balance)
        node().assertTextEquals("$minus₹500.00")
    }

    @Test
    fun `a zero balance has no sign`() {
        show(Paise.ZERO, MoneySemantic.Balance)
        node().assertTextEquals("₹0.00")
    }

    @Test
    fun `a budget figure has no sign in any state`() {
        BudgetState.entries.forEach { state ->
            show(Paise(650_000), MoneySemantic.Budget(state))
            node().assertTextEquals("₹6,500.00")
        }
    }

    @Test
    fun `only a balance or a net figure may be negative`() {
        listOf(
            MoneySemantic.Income,
            MoneySemantic.Expense,
            MoneySemantic.Transfer,
            MoneySemantic.Budget(BudgetState.OVER),
        ).forEach { semantic ->
            val failure = runCatching { moneySign(semantic, Paise(-1)) }.exceptionOrNull()
            assertTrue("$semantic: $failure", failure is IllegalArgumentException)
        }
        assertEquals(minus, moneySign(MoneySemantic.Balance, Paise(-1)))
        assertEquals(minus, moneySign(MoneySemantic.Net, Paise(-1)))
    }

    @Test
    fun `a net figure is signed plus, minus or not at all at zero`() {
        show(Paise(12_345_678), MoneySemantic.Net)
        node().assertTextEquals("+₹1,23,456.78")
        show(Paise(-12_345_678), MoneySemantic.Net)
        node().assertTextEquals("$minus₹1,23,456.78")
        show(Paise.ZERO, MoneySemantic.Net)
        node().assertTextEquals("₹0.00")
    }

    @Test
    fun `the minus of a negative net figure is the true minus sign U+2212`() {
        show(Paise(-100), MoneySemantic.Net)
        val text =
            node()
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
                .text
        assertEquals('−', text.first())
    }

    // --- semantics (colour is never the only cue) -------------------------------------------

    @Test
    fun `the spoken description starts with the direction`() {
        show(Paise(25_000), MoneySemantic.Expense)
        node().assertContentDescriptionEquals("Expense, ₹250.00")
        show(Paise(25_000), MoneySemantic.Income)
        node().assertContentDescriptionEquals("Income, ₹250.00")
        show(Paise(25_000), MoneySemantic.Transfer)
        node().assertContentDescriptionEquals("Transfer, ₹250.00")
    }

    @Test
    fun `the spoken description of a net figure says minus when it is negative and nothing extra otherwise`() {
        show(Paise(-25_000), MoneySemantic.Net)
        node().assertContentDescriptionEquals("Net, minus ₹250.00")
        show(Paise(25_000), MoneySemantic.Net)
        node().assertContentDescriptionEquals("Net, ₹250.00")
        show(Paise.ZERO, MoneySemantic.Net)
        node().assertContentDescriptionEquals("Net, ₹0.00")
    }

    @Test
    fun `the spoken description of a balance says whether it is negative`() {
        show(Paise(25_000), MoneySemantic.Balance)
        node().assertContentDescriptionEquals("Balance, ₹250.00")
        show(Paise(-25_000), MoneySemantic.Balance)
        node().assertContentDescriptionEquals("Negative balance, ₹250.00")
    }

    @Test
    fun `the spoken description of a budget figure says its state`() {
        show(Paise(25_000), MoneySemantic.Budget(BudgetState.UNDER))
        node().assertContentDescriptionEquals("Under budget, ₹250.00")
        show(Paise(25_000), MoneySemantic.Budget(BudgetState.AT_THRESHOLD))
        node().assertContentDescriptionEquals("Budget near its limit, ₹250.00")
        show(Paise(25_000), MoneySemantic.Budget(BudgetState.OVER))
        node().assertContentDescriptionEquals("Over budget, ₹250.00")
    }

    @Test
    fun `what is saved has no sign and is spoken as Saved, reached or not`() {
        show(Paise(25_000), MoneySemantic.Saved(reached = false))
        node().assertTextEquals("₹250.00")
        node().assertContentDescriptionEquals("Saved, ₹250.00")
        show(Paise(25_000), MoneySemantic.Saved(reached = true))
        node().assertTextEquals("₹250.00")
        node().assertContentDescriptionEquals("Saved, ₹250.00")
    }

    // --- tone colour ------------------------------------------------------------------------

    @Test
    fun `a saved figure is neutral until the goal is reached, then the money green`() {
        var positive = Color.Unspecified
        var neutral = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                positive = PftTheme.money.positive
                neutral = MaterialTheme.colorScheme.onSurface
                Column {
                    MoneyText(Paise(100), MoneySemantic.Saved(false), Modifier.testTag("saving"), size = MoneySize.Hero)
                    MoneyText(Paise(100), MoneySemantic.Saved(true), Modifier.testTag("reached"), size = MoneySize.Hero)
                }
            }
        }
        assertEquals(neutral, compose.onNodeWithTag("saving").color())
        assertEquals(positive, compose.onNodeWithTag("reached").color())
    }

    @Test
    fun `an expense is neutral at every size, in a hero, a total and a row`() {
        var money = Color.Unspecified
        var neutral = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                money = PftTheme.money.negative
                neutral = MaterialTheme.colorScheme.onSurface
                MoneyText(Paise(100), MoneySemantic.Expense, Modifier.testTag("hero"), size = MoneySize.Hero)
                MoneyText(Paise(100), MoneySemantic.Expense, Modifier.testTag("total"), size = MoneySize.Large)
                MoneyText(Paise(100), MoneySemantic.Expense, Modifier.testTag("row"), size = MoneySize.Row)
            }
        }
        listOf("hero", "total", "row").forEach { tag ->
            val drawn = compose.onNodeWithTag(tag).color()
            assertEquals(tag, neutral, drawn)
            assertNotEquals("$tag must not be the money red", money, drawn)
        }
    }

    @Test
    fun `a net figure is neutral whether it is negative or positive`() {
        var neutral = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                neutral = MaterialTheme.colorScheme.onSurface
                MoneyText(Paise(-100), MoneySemantic.Net, Modifier.testTag("loss"), size = MoneySize.Large)
                MoneyText(Paise(100), MoneySemantic.Net, Modifier.testTag("gain"), size = MoneySize.Large)
            }
        }
        assertEquals(neutral, compose.onNodeWithTag("loss").color())
        assertEquals(neutral, compose.onNodeWithTag("gain").color())
    }

    @Test
    fun `income is the money green and a budget at its threshold is the money amber`() {
        var positive = Color.Unspecified
        var warning = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                positive = PftTheme.money.positive
                warning = PftTheme.money.warning
                MoneyText(Paise(100), MoneySemantic.Income, Modifier.testTag("in"))
                MoneyText(Paise(100), MoneySemantic.Budget(BudgetState.AT_THRESHOLD), Modifier.testTag("budget"))
            }
        }
        assertEquals(positive, compose.onNodeWithTag("in").color())
        assertEquals(warning, compose.onNodeWithTag("budget").color())
    }

    @Test
    fun `a negative balance is red and a positive balance is neutral (Q3)`() {
        var negative = Color.Unspecified
        var neutral = Color.Unspecified
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                negative = PftTheme.money.negative
                neutral = MaterialTheme.colorScheme.onSurface
                MoneyText(Paise(-100), MoneySemantic.Balance, Modifier.testTag("debt"))
                MoneyText(Paise(100), MoneySemantic.Balance, Modifier.testTag("credit"))
            }
        }
        assertEquals(negative, compose.onNodeWithTag("debt").color())
        assertEquals(neutral, compose.onNodeWithTag("credit").color())
    }

    // --- sizes ------------------------------------------------------------------------------

    private fun FontFamily?.isNewsreader() =
        (this as? FontListFontFamily)?.fonts.orEmpty().let { fonts ->
            fonts.isNotEmpty() && fonts.all { it is ResourceFont && it.resId == R.font.newsreader }
        }

    @Test
    fun `row and large use the sans amount styles and the hero the display font`() {
        showPrefs = serif
        show(Paise(100), MoneySemantic.Transfer, MoneySize.Row)
        assertEquals(
            16f,
            node()
                .layout()
                .layoutInput.style.fontSize.value,
            0f,
        )
        assertEquals(
            "tnum",
            node()
                .layout()
                .layoutInput.style.fontFeatureSettings,
        )
        show(Paise(100), MoneySemantic.Transfer, MoneySize.Large)
        assertEquals(
            32f,
            node()
                .layout()
                .layoutInput.style.fontSize.value,
            0f,
        )
        show(Paise(100), MoneySemantic.Transfer, MoneySize.Hero)
        assertEquals(
            48f,
            node()
                .layout()
                .layoutInput.style.fontSize.value,
            0f,
        )
        assertTrue(
            node()
                .layout()
                .layoutInput.style.fontFamily
                .isNewsreader(),
        )
    }

    // --- hero shrink-to-fit (plan §3.3: 48 -> 40 -> 34 -> 28sp) --------------------------------

    /** The real ledger maximum, Rs 1e11 (`Paise.MAX_AMOUNT`): 21 characters with its sign and grouping. */
    private val maxAmount = Paise.MAX_AMOUNT

    private var boxWidthDp by mutableIntStateOf(0)

    private var probeSize by mutableStateOf<TextUnit?>(null)

    /**
     * Shows a hero expense in a box [widthDp] wide at [fontScale]. When a test sets [probeSize], a
     * plain single-line `Text` of the same amount at that size sits in an identical box, so the
     * test can tell whether a larger step really would not have fitted.
     */
    private fun showHero(
        amount: Paise,
        widthDp: Int,
        fontScale: Float = 1f,
        animate: Boolean = false,
        prefs: ThemePrefs = ThemePrefs(dynamicColor = false),
    ) {
        boxWidthDp = widthDp
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(prefs) {
                    Column {
                        Box(Modifier.width(boxWidthDp.dp)) {
                            MoneyText(amount, MoneySemantic.Expense, Modifier.testTag(tag), MoneySize.Hero, animate)
                        }
                        probeSize?.let { probe ->
                            Box(Modifier.width(boxWidthDp.dp)) {
                                Text(
                                    minus + PaiseFormat.format(amount),
                                    Modifier.testTag("probe"),
                                    style = PftTheme.type.amountHero.copy(fontSize = probe),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun heroSizeSp() =
        node()
            .layout()
            .layoutInput.style.fontSize.value

    @Test
    fun `the maximum amount at 320dp and font scale 2 fits without visual overflow, at a size from the step list`() {
        showHero(maxAmount, widthDp = 320, fontScale = 2f)
        node().assertTextEquals("$minus₹1,00,00,00,00,000.00")
        node().layout().assertShownInFull()
        assertTrue("size ${heroSizeSp()} is not a step", heroSizeSp() in HeroSizeSteps.map { it.value })
    }

    @Test
    fun `a short amount in a wide box keeps the full 48sp`() {
        showHero(Paise(8_245_000), widthDp = 393, prefs = serif)
        assertEquals(48f, heroSizeSp(), 0f)
        node().layout().assertShownInFull()
    }

    @Test
    fun `a Bricolage Grotesque hero starts at its own 34sp, never at 48sp`() {
        showHero(Paise(8_245_000), widthDp = 393, prefs = grotesque)
        assertEquals(34f, heroSizeSp(), 0f)
        node().layout().assertShownInFull()
    }

    @Test
    fun `a Bricolage Grotesque hero shrinks through the steps at or below 34sp, each the largest that fits`() {
        val steps = heroSizeSteps(34.sp)
        val stepSizes = steps.map { it.value }
        showHero(maxAmount, widthDp = 420, prefs = grotesque)
        val sizes =
            listOf(420, 353, 300, 280).map { width ->
                boxWidthDp = width
                compose.waitForIdle()
                node().layout().assertShownInFull("at $width")
                assertTrue("size ${heroSizeSp()} at $width is not a step at or below 34sp", heroSizeSp() in stepSizes)
                assertNextLargerStepWouldOverflow(width, steps)
                heroSizeSp()
            }
        assertEquals(sizes.sortedDescending(), sizes)
        assertTrue("the widest and narrowest should differ: $sizes", sizes.first() > sizes.last())
        assertTrue("it never exceeds its own 34sp: $sizes", sizes.all { it <= 34f })
    }

    @Test
    fun `a Bricolage Grotesque hero wraps only at its own smallest step, 12sp`() {
        showHero(maxAmount, widthDp = 150, fontScale = 2f, prefs = grotesque)
        assertEquals(12f, heroSizeSp(), 0f)
        assertTrue(node().layout().lineCount > 1)
    }

    private val grotesque = ThemePrefs(dynamicColor = false, displayFont = DisplayFont.BUNDLED_GROTESQUE)

    /** The step just above the one the hero chose, rendered as plain text in the same box, must overflow. */
    private fun assertNextLargerStepWouldOverflow(
        width: Int,
        steps: List<TextUnit> = HeroSizeSteps,
    ) {
        val chosen = steps.indexOfFirst { it.value == heroSizeSp() }
        assertTrue("size ${heroSizeSp()} at $width is not a step", chosen >= 0)
        if (chosen == 0) return
        probeSize = steps[chosen - 1]
        compose.waitForIdle()
        assertTrue(
            "${steps[chosen - 1]} would have fitted at $width, but the hero chose ${heroSizeSp()}",
            !compose.onNodeWithTag("probe").layout().isShownInFull(),
        )
        probeSize = null
    }

    @Test
    fun `the maximum amount shrinks where 48sp would not fit, to the largest step that does`() {
        showHero(maxAmount, widthDp = 353)
        assertTrue("size ${heroSizeSp()}", heroSizeSp() < 48f)
        node().layout().assertShownInFull()
        assertNextLargerStepWouldOverflow(353)
    }

    @Test
    fun `a narrower box never gives a larger size, every width fits, and each is the largest that fits`() {
        showHero(maxAmount, widthDp = 420)
        val sizes =
            listOf(420, 353, 300, 280).map { width ->
                boxWidthDp = width
                compose.waitForIdle()
                node().layout().assertShownInFull("at $width")
                assertNextLargerStepWouldOverflow(width)
                heroSizeSp()
            }
        assertEquals(sizes.sortedDescending(), sizes)
        assertTrue("the widest and narrowest should differ: $sizes", sizes.first() > sizes.last())
    }

    @Test
    fun `where even the smallest step does not fit, the hero wraps and every character is still shown`() {
        showHero(maxAmount, widthDp = 150, fontScale = 2f)
        val result = node().layout()
        assertEquals(HeroSizeSteps.last().value, heroSizeSp(), 0f)
        assertTrue("expected a wrapped amount, got ${result.lineCount} line", result.lineCount > 1)
        assertEquals(result.layoutInput.text.length, result.getLineEnd(result.lineCount - 1, visibleEnd = false))
    }

    // --- rolling digits (animate = true) -------------------------------------------------------

    @Test
    fun `with animate on, the text starts as the plain text and one string is exposed to semantics`() {
        show(Paise(12_345_678), MoneySemantic.Expense, MoneySize.Hero, animate = true)
        node().assertTextEquals("$minus₹1,23,456.78")
        node().assertContentDescriptionEquals("Expense, ₹1,23,456.78")
    }

    @Test
    fun `with animate on, changing the value ends on the new text once the clock has advanced`() {
        show(Paise(12_345_678), MoneySemantic.Expense, MoneySize.Hero, animate = true)
        compose.mainClock.autoAdvance = false
        show(Paise(98_765_432), MoneySemantic.Expense, MoneySize.Hero, animate = true)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        node().assertTextEquals("$minus₹9,87,654.32")
        node().assertContentDescriptionEquals("Expense, ₹9,87,654.32")
    }

    @Test
    fun `with animate on, a change in length and sign ends on the new text`() {
        show(Paise(99_999), MoneySemantic.Expense, MoneySize.Hero, animate = true)
        compose.mainClock.autoAdvance = false
        show(Paise(12_345_678_900), MoneySemantic.Income, MoneySize.Hero, animate = true)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        node().assertTextEquals("+₹12,34,56,789.00")
    }

    @Test
    fun `digits roll rather than jump, so the old digit is still on screen a frame into the change`() {
        show(Paise(100), MoneySemantic.Transfer, MoneySize.Hero, animate = true)
        compose.mainClock.autoAdvance = false
        show(Paise(200), MoneySemantic.Transfer, MoneySize.Hero, animate = true)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        // Mid-roll both the leaving "1" and the arriving "2" exist as separate nodes in the unmerged tree.
        val unmerged = compose.onAllNodesWithText("1", useUnmergedTree = true).fetchSemanticsNodes().size
        val arriving = compose.onAllNodesWithText("2", useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("old digit gone at once: $unmerged", unmerged >= 1)
        assertTrue("new digit missing: $arriving", arriving >= 1)
        // Once the roll has finished the leaving digit is gone and only the new one remains.
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("1", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("2", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    /** Every text layout under the money node, in the unmerged tree: one per rolling digit, or one for plain text. */
    private fun textNodes() =
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            .filter { it.config.getOrNull(SemanticsProperties.TestTag) != "probe" }

    @Test
    fun `the animated hero fits the maximum amount, with every digit its own node and all of them inside the box`() {
        var density = 1f
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Box(Modifier.width(353.dp)) {
                    MoneyText(Paise.MAX_AMOUNT, MoneySemantic.Expense, Modifier.testTag(tag), MoneySize.Hero, true)
                }
            }
        }
        val nodes = textNodes()
        val expected = "$minus₹1,00,00,00,00,000.00"
        assertEquals("one node per character", expected.length, nodes.size)
        assertEquals(expected, nodes.sortedBy { it.boundsInRoot.left }.joinToString("") { it.shownText() })
        val box = 353f * density
        nodes.forEach { node ->
            assertTrue(
                "'${node.shownText()}' spans ${node.boundsInRoot}, outside the ${box}px box",
                node.boundsInRoot.right <= box + 1f,
            )
            assertTrue(node.boundsInRoot.left >= 0f)
        }
        // A character that was squeezed out would have no width.
        assertTrue(nodes.all { it.boundsInRoot.width > 0f })
    }

    @Test
    fun `an animated hero that cannot fit at the smallest step falls back to wrapping text with every digit`() {
        showHero(maxAmount, widthDp = 150, fontScale = 2f, animate = true)
        val nodes = textNodes()
        assertEquals(
            "the figure must be one wrapping Text, not per-digit nodes that cannot wrap: ${nodes.size} nodes",
            1,
            nodes.size,
        )
        val result = nodes.single().layoutResult()
        assertTrue("expected a wrapped amount, got ${result.lineCount} line", result.lineCount > 1)
        assertEquals(result.layoutInput.text.length, result.getLineEnd(result.lineCount - 1, visibleEnd = false))
        assertEquals("$minus₹1,00,00,00,00,000.00", result.layoutInput.text.text)
    }

    @Test
    fun `an animated hero that does fit still rolls, so the fallback is only for what cannot fit`() {
        showHero(maxAmount, widthDp = 353, animate = true)
        assertEquals("$minus₹1,00,00,00,00,000.00".length, textNodes().size)
    }
}
