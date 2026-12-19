package dev.imagh.pft.app.ui.loans

import androidx.compose.ui.graphics.toArgb
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.LoanChoice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of the loan picker sheet (slice F7a): the Link picker with two open loans, the Convert picker
 * with the same two and "New loan from this purchase" (light and dark), and the Link picker with no open loans. The
 * sheet is drawn with `drawSheetWindow` (a dialog window is not captured by `captureToImage` under Robolectric).
 * Fake data only. `LoanPickerSheetTest` carries correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LoanPickerScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-notnight-xxhdpi")
class LoanPickerScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val choices = listOf(LoanChoice("l-car", "Car loan"), LoanChoice("l-home", "Home loan"))

    private fun capture(
        name: String,
        pick: LoanPick,
        offered: List<LoanChoice> = choices,
    ) {
        var canvas = 0
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                LoanPickerSheet(pick, offered, onPick = {}, onNewLoan = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        val title = if (pick == LoanPick.Convert) "Converted to EMI" else "Link to a loan"
        compose
            .drawSheetWindow(containing = title, background = canvas)
            .captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun linkLight() = capture("loan-picker-link-light", LoanPick.Link)

    @Test
    fun convertLight() = capture("loan-picker-convert-light", LoanPick.Convert)

    @Test
    fun emptyLight() = capture("loan-picker-empty-light", LoanPick.Link, offered = emptyList())

    @Test
    @Config(qualifiers = "+night")
    fun convertDark() = capture("loan-picker-convert-dark", LoanPick.Convert)
}
