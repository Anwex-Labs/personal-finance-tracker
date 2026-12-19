package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshot of the loan form opened from a purchase (slice F7a) after core refused the conversion because the
 * purchase was linked to a loan since: the form keeps what was typed and shows the fixed refusal line. A class of its
 * own so recording it touches no other golden. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanEditRefusalScreenshotTest'`; verify runs as part of
 * `check`. `LoanEditScreenTest` carries correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-notnight-xxhdpi")
class LoanEditRefusalScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val hdfc = AccountId("a-hdfc")

    private val refused =
        LoanEditUiState(
            loaded = true,
            today = LocalDate.of(2026, 12, 8),
            accountNames = mapOf(hdfc to "HDFC"),
            lender = FieldState("Apple"),
            name = FieldState("iPhone EMI"),
            emiAmount = FieldState("6,000"),
            firstEmiOn = LocalDate.of(2026, 12, 8),
            tenure = FieldState("12"),
            emisPaid = FieldState("0"),
            accountId = hdfc,
            mode = RuleMode.CONFIRM,
            purchaseRefusal = R.string.error_loan_linked,
        )

    @Test
    fun refusalLight() {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    LoanEditScreen(refused, LoanEditActions(onChange = {}, save = {}), onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose
            .onNodeWithTag("screen")
            .captureRoboImage("src/test/screenshots/loan-edit-purchase-refusal-light.png")
    }
}
