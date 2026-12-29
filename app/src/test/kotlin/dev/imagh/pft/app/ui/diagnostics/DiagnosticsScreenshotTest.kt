package dev.imagh.pft.app.ui.diagnostics

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Golden screenshots of the diagnostics screen (slice H2c) with the committed default scheme (dynamic colour off),
 * drawn tall enough to show the whole list, as in the approved mockup: nothing wrong, light and dark; the problems
 * (schema mismatch, not encrypted, 3 breakdown mismatches, no check yet), light and dark; the 200% layout of the
 * problems' first screenfuls; and the read that failed. Sample numbers only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*DiagnosticsScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2600dp-xxhdpi")
class DiagnosticsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

    private val healthy =
        HEALTHY_SNAPSHOT.copy(counts = HEALTHY_SNAPSHOT.counts.copy(devices = 1))

    private val problems =
        healthy.copy(openSchemaVersion = 10, encrypted = false, breakdownMismatches = 3, lastRun = null)

    private fun capture(
        name: String,
        state: DiagnosticsUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        DiagnosticsScreen(state, time, back = {}, onRefresh = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun shown(snapshot: DiagnosticsSnapshot) = DiagnosticsUiState.Shown(DiagnosticsMapper.groups(snapshot))

    @Test
    @Config(qualifiers = "+notnight")
    fun healthyLight() = capture("diagnostics-light", shown(healthy))

    @Test
    @Config(qualifiers = "+night")
    fun healthyDark() = capture("diagnostics-dark", shown(healthy))

    @Test
    @Config(qualifiers = "+notnight")
    fun problemsLight() = capture("diagnostics-problems-light", shown(problems))

    @Test
    @Config(qualifiers = "+night")
    fun problemsDark() = capture("diagnostics-problems-dark", shown(problems))

    @Test
    @Config(qualifiers = "w393dp-h1400dp-notnight-xxhdpi")
    fun problemsLargeText() = capture("diagnostics-large-text", shown(problems), fontScale = 2f)

    @Test
    @Config(qualifiers = "w393dp-h851dp-notnight-xxhdpi")
    fun readFailedLight() = capture("diagnostics-failed-light", DiagnosticsUiState.Failed)
}
