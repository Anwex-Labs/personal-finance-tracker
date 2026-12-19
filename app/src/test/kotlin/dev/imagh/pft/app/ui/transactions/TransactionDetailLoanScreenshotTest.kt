package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.LoanId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of the loan part of the transaction detail (slice F7a), in new goldens only so the existing
 * detail goldens are untouched: an EMI of a loan (light), a purchase converted to an EMI (dark), an EMI whose loan was
 * deleted (plain text, light), the EMI fact at 200% text, and the overflow menu open. Hand-built state, no database.
 * Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*TransactionDetailLoanScreenshotTest'`; verify runs as
 * part of `check`. `TransactionDetailLoanScreenTest` carries correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-notnight-xxhdpi")
class TransactionDetailLoanScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val none = DetailActions({}, {}, {}, {}, {})

    private fun stateOf(
        loan: String? = null,
        converted: String? = null,
        fact: LoanFact? = null,
        title: String = "Home loan EMI",
    ) = TransactionDetailUiState(
        loaded = true,
        detail =
            TransactionDetail(
                EntryFixtures.txn(
                    title = title,
                    loanId = loan?.let(::LoanId),
                    neutralisedByLoanId = converted?.let(::LoanId),
                ),
                listOf(EntryFixtures.line()),
                null,
            ),
        names = EntryFixtures.names,
        loanFact = fact,
        loanChoices = listOf(LoanChoice("l-car", "Car loan"), LoanChoice("l-home", "Home loan")),
    )

    private val emi = stateOf(loan = "l-home", fact = LoanFact("l-home", "Home loan", converted = false))

    // A long loan name, so the Loan fact has to wrap at 200% text.
    private val longName =
        stateOf(
            loan = "l-home",
            fact = LoanFact("l-home", "HDFC Bank home loan for the Pune flat", converted = false),
            title = "EMI",
        )

    private val convertedPurchase =
        stateOf(
            converted = "l-phone",
            fact = LoanFact("l-phone", "iPhone EMI", converted = true),
            title = "iPhone",
        )

    private val deleted = stateOf(loan = "l-gone", fact = LoanFact("l-gone", null, converted = false))

    private fun capture(
        name: String,
        state: TransactionDetailUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        TransactionDetailScreen(state, none)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun emiLight() = capture("transaction-detail-loan-emi-light", emi)

    @Test
    @Config(qualifiers = "+night")
    fun convertedDark() = capture("transaction-detail-loan-converted-dark", convertedPurchase)

    @Test
    fun deletedLight() = capture("transaction-detail-loan-deleted-light", deleted)

    @Test
    @Config(qualifiers = "w393dp-h1700dp-notnight-xxhdpi")
    fun emiLargeTextLight() = capture("transaction-detail-loan-emi-large-text-light", longName, fontScale = 2f)

    @Test
    fun menuLight() {
        var canvas = 0
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionDetailScreen(stateOf(title = "Big Basket"), none)
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Link to a loan", background = canvas)
            .captureRoboImage("src/test/screenshots/transaction-detail-loan-menu-light.png")
    }
}
