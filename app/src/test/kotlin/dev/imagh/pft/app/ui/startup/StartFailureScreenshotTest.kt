package dev.imagh.pft.app.ui.startup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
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

private const val LIGHT = "w393dp-h851dp-notnight-xxhdpi"
private const val DARK = "w393dp-h851dp-night-xxhdpi"

/**
 * Golden screenshots of the fail-closed screen for a failed start (PFT-H2a), on a phone-sized xxhdpi screen with the
 * committed default scheme (dynamic colour off): each [StartFailure] code, in light and dark. The screen holds no
 * data, so there are no fixtures. `DataUnavailableScreenTest` and `PftRootTest` carry correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*StartFailureScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LIGHT)
class StartFailureScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun capture(
        name: String,
        failure: StartFailure,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    DataUnavailableScreen(DataUnavailableCause.StartFailed(failure))
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun backupLight() = capture("start-failed-backup-light", StartFailure.BACKUP_FAILED)

    @Test
    @Config(qualifiers = DARK)
    fun backupDark() = capture("start-failed-backup-dark", StartFailure.BACKUP_FAILED)

    @Test
    fun databaseLight() = capture("start-failed-database-light", StartFailure.DATABASE_UNOPENABLE)

    @Test
    @Config(qualifiers = DARK)
    fun databaseDark() = capture("start-failed-database-dark", StartFailure.DATABASE_UNOPENABLE)

    @Test
    fun otherLight() = capture("start-failed-other-light", StartFailure.START_FAILED)

    @Test
    @Config(qualifiers = DARK)
    fun otherDark() = capture("start-failed-other-dark", StartFailure.START_FAILED)
}
