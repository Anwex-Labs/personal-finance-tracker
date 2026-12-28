package dev.imagh.pft.app.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of the Settings screen (slice H1c) on a 393x851dp xxhdpi screen with the committed default
 * scheme (dynamic colour off): both sections with "Lock after" at "1 minute" and version 0.1.0 (1), light and dark;
 * the "Lock after" sheet open with "1 minute" selected, light and dark; the 200% layout; and the message for a choice
 * that could not be saved. The Diagnostics row is drawn, as in the slice's mockup. Fake data only.
 *
 * The sheet lives in its own dialog window, which `captureToImage` cannot read under Robolectric, so that window is
 * drawn by `drawSheetWindow` over the screen's canvas colour: the two sheet goldens show the sheet and its scrim, but
 * not the Settings screen behind them.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*SettingsScreenshotTest'`; verify runs as part of `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class SettingsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var canvas = 0

    private fun show(
        saveFailed: Boolean = false,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        SettingsScreen(
                            SettingsUiState(lockAfter = AutoLockTimeout.M1, saveFailed = saveFailed),
                            versionName = "0.1.0",
                            versionCode = 1,
                            back = {},
                            onLockAfterChosen = {},
                            onOpenDiagnostics = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun capture(
        name: String,
        saveFailed: Boolean = false,
        fontScale: Float = 1f,
    ) {
        show(saveFailed, fontScale)
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun captureSheet(name: String) {
        show()
        compose.onNodeWithText("Lock after").performClick()
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Immediately", background = canvas)
            .captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun settingsLight() = capture("settings-light")

    @Test
    @Config(qualifiers = "+night")
    fun settingsDark() = capture("settings-dark")

    @Test
    @Config(qualifiers = "+notnight")
    fun lockSheetLight() = captureSheet("settings-lock-sheet-light")

    @Test
    @Config(qualifiers = "+night")
    fun lockSheetDark() = captureSheet("settings-lock-sheet-dark")

    @Test
    @Config(qualifiers = "+notnight")
    fun settingsLargeText() = capture("settings-large-text", fontScale = 2f)

    @Test
    @Config(qualifiers = "+notnight")
    fun settingsSaveFailedLight() = capture("settings-save-failed-light", saveFailed = true)
}
