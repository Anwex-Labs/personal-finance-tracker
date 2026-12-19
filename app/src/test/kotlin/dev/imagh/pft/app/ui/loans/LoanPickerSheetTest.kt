package dev.imagh.pft.app.ui.loans

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.LoanChoice
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [LoanPickerSheet] drawn from plain state (slice F7a, plan FD13): the open loans by name in the order given, the
 * "New loan from this purchase" row only for Converted to EMI, the empty words, one pick per opening, and what Back
 * does. The flow test covers it over real loans and navigation.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class LoanPickerSheetTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val choices = listOf(LoanChoice("l-car", "Car loan"), LoanChoice("l-home", "Home loan"))
    private val picked = mutableListOf<String>()
    private var newLoans = 0
    private var dismissals = 0
    private var density = 1f
    private var open by mutableStateOf(true)

    private fun show(
        pick: LoanPick,
        offered: List<LoanChoice> = choices,
    ) {
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                if (open) {
                    LoanPickerSheet(pick, offered, { picked += it }, { newLoans++ }, {
                        dismissals++
                        open = false
                    })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `Link asks which loan it is an EMI of, lists the loans by name and offers no new loan`() {
        show(LoanPick.Link)

        compose.onNodeWithText("Link to a loan").assertIsDisplayed()
        compose.onNodeWithText("Which loan is this an EMI of?").assertIsDisplayed()
        // In the order given (core's: name ignoring case): the sheet adds no order of its own.
        val car =
            compose
                .onNodeWithText("Car loan")
                .fetchSemanticsNode()
                .positionInRoot.y
        val home =
            compose
                .onNodeWithText("Home loan")
                .fetchSemanticsNode()
                .positionInRoot.y
        (car < home) shouldBe true
        exists("New loan from this purchase") shouldBe false
    }

    @Test
    fun `Converted to EMI asks which loan the purchase became and ends with the new loan row`() {
        show(LoanPick.Convert)

        compose.onNodeWithText("Converted to EMI").assertIsDisplayed()
        compose.onNodeWithText("Which loan did this purchase become?").assertIsDisplayed()
        compose.onNodeWithText("Car loan").assertIsDisplayed()
        val home =
            compose
                .onNodeWithText("Home loan")
                .fetchSemanticsNode()
                .positionInRoot.y
        val new =
            compose
                .onNodeWithText("New loan from this purchase")
                .fetchSemanticsNode()
                .positionInRoot.y
        (home < new) shouldBe true
    }

    @Test
    fun `each row is a button with a touch target of at least 48dp`() {
        show(LoanPick.Convert)

        listOf("Car loan", "Home loan", "New loan from this purchase").forEach {
            val row = compose.onNodeWithText(it)
            row.assertHasClickAction()
            val touch = row.fetchSemanticsNode().touchBoundsInRoot
            (touch.height / density >= 48f) shouldBe true
            row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role) shouldBe Role.Button
        }
    }

    @Test
    fun `tapping a loan hands its id to onPick once and closes the sheet`() {
        show(LoanPick.Link)

        compose.onNodeWithText("Home loan").performClick()
        compose.waitForIdle()

        picked shouldBe listOf("l-home")
        dismissals shouldBe 1
        newLoans shouldBe 0
    }

    @Test
    fun `a second tap while the sheet slides out picks nothing more`() {
        show(LoanPick.Link)

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Car loan").performClick()
        compose.onNodeWithText("Home loan").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        picked shouldBe listOf("l-car")
        dismissals shouldBe 1
    }

    @Test
    fun `the new loan row reports once and picks no loan`() {
        show(LoanPick.Convert)

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("New loan from this purchase").performClick()
        compose.onNodeWithText("New loan from this purchase").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        newLoans shouldBe 1
        picked shouldBe emptyList()
    }

    @Test
    fun `Link with no open loans says so and has nothing to tap`() {
        show(LoanPick.Link, offered = emptyList())

        compose.onNodeWithText("No open loans").assertIsDisplayed()
        exists("New loan from this purchase") shouldBe false
        exists("Which loan is this an EMI of?") shouldBe false
    }

    @Test
    fun `Converted to EMI with no open loans says so and still offers the new loan row`() {
        show(LoanPick.Convert, offered = emptyList())

        compose.onNodeWithText("No open loans").assertIsDisplayed()
        compose.onNodeWithText("New loan from this purchase").assertIsDisplayed()
    }

    @Test
    fun `Back closes the sheet without picking anything`() {
        show(LoanPick.Convert)

        Espresso.pressBack()
        compose.waitForIdle()

        exists("Car loan") shouldBe false
        picked shouldBe emptyList()
        newLoans shouldBe 0
        dismissals shouldBe 1
    }
}
