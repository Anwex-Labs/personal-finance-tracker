package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.summary
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.loan.LoanLists
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the Loans list (slice F6a) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off): three open loans (a home loan with its meter and "left to pay" under the figure, a car loan
 * with no tenure and so no meter, an EMI that is "All paid") over a collapsed Closed section, then the dark list
 * scrolled until the header collapses with Closed expanded, the empty state, and the 200% layout of the first. The
 * add button shows in each. Fake data only; no tab bar (the host draws that).
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoansScreenshotTest'`; verify runs as part of `check`.
 * A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class LoansScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val car = summary(loan(name = "Car loan", rupees = 9_500, tenure = null), paid = 2)
    private val home = summary(loan(name = "Home loan"), paid = 38)
    private val phone = summary(loan(name = "iPhone EMI", rupees = 4_500, tenure = 12), paid = 12)
    private val laptop =
        summary(loan(name = "Laptop", rupees = 3_000, tenure = 12, closedOn = LocalDate.of(2026, 11, 1)), paid = 5)

    private val lists = LoanLists(open = listOf(car, home, phone), closed = listOf(laptop))
    private val actions = LoansActions(add = {}, open = {}, back = {})

    private fun capture(
        name: String,
        shown: LoanLists = lists,
        fontScale: Float = 1f,
        expandClosed: Boolean = false,
        collapseHeader: Boolean = false,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        LoansScreen(LoansUiState(loaded = true, lists = shown), actions)
                    }
                }
            }
        }
        compose.waitForIdle()
        if (expandClosed) {
            compose.onNodeWithText("Closed (1)").performClick()
            compose.waitForIdle()
        }
        if (collapseHeader) {
            compose.onNodeWithTag(HeaderTags.LIST).performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun loansListLight() = capture("loans-list-light")

    @Test
    @Config(qualifiers = "w393dp-h600dp-night-xxhdpi")
    fun loansListScrolledClosedDark() = capture("loans-list-closed-dark", expandClosed = true, collapseHeader = true)

    @Test
    @Config(qualifiers = "+notnight")
    fun loansEmptyLight() = capture("loans-empty-light", shown = LoanLists(emptyList(), emptyList()))

    @Test
    @Config(qualifiers = "+notnight")
    fun loansListLargeTextLight() = capture("loans-list-large-text-light", fontScale = 2f)
}
