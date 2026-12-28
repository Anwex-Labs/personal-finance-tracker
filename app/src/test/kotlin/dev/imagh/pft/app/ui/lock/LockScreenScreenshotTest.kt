package dev.imagh.pft.app.ui.lock

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.LockState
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
 * Golden screenshots of the lock screen (PFT-H1b) on a phone-sized xxhdpi screen with the committed default scheme
 * (dynamic colour off): every state that can be drawn, in light and dark, and the longest message at 200% text. The
 * screen holds no data, so there are no fixtures. `LockGateTest` carries correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*LockScreenScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LIGHT)
class LockScreenScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun capture(
        name: String,
        state: LockState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        LockScreen(state, onUnlock = {}, onOpenSecuritySettings = {}, onAddTransaction = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun promptingLight() = capture("lock-prompting-light", LockState.Locked())

    @Test
    @Config(qualifiers = DARK)
    fun promptingDark() = capture("lock-prompting-dark", LockState.Locked())

    @Test
    fun cancelledLight() = capture("lock-cancelled-light", LockState.Locked(AuthResult.CANCELLED))

    @Test
    @Config(qualifiers = DARK)
    fun cancelledDark() = capture("lock-cancelled-dark", LockState.Locked(AuthResult.CANCELLED))

    @Test
    fun lockedOutLight() = capture("lock-locked-out-light", LockState.Locked(AuthResult.LOCKED_OUT))

    @Test
    @Config(qualifiers = DARK)
    fun lockedOutDark() = capture("lock-locked-out-dark", LockState.Locked(AuthResult.LOCKED_OUT))

    @Test
    fun failedLight() = capture("lock-failed-light", LockState.Locked(AuthResult.FAILED))

    @Test
    @Config(qualifiers = DARK)
    fun failedDark() = capture("lock-failed-dark", LockState.Locked(AuthResult.FAILED))

    @Test
    fun promptUnavailableLight() = capture("lock-prompt-unavailable-light", LockState.Locked(AuthResult.UNAVAILABLE))

    @Test
    @Config(qualifiers = DARK)
    fun promptUnavailableDark() = capture("lock-prompt-unavailable-dark", LockState.Locked(AuthResult.UNAVAILABLE))

    @Test
    fun noScreenLockLight() = capture("lock-no-screen-lock-light", LockState.Unavailable)

    @Test
    @Config(qualifiers = DARK)
    fun noScreenLockDark() = capture("lock-no-screen-lock-dark", LockState.Unavailable)

    @Test
    fun lockedOutLargeTextLight() =
        capture("lock-locked-out-large-text-light", LockState.Locked(AuthResult.LOCKED_OUT), fontScale = 2f)
}
