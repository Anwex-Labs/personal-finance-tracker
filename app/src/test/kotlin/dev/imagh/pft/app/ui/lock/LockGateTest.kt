package dev.imagh.pft.app.ui.lock

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.QuickAddActivity
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val SECRET = "Balance of the secret account"
private const val SECRET_TAG = "secret-content"

/** The lock screen's own buttons, by their words. */
private const val UNLOCK = "Unlock"
private const val QUICK_ADD = "Add transaction"

/**
 * [LockGate] shows its content only while the real [AppLock] says [LockState.Unlocked], asks the (fake) authenticator
 * on resume, and says how a prompt ended with fixed words. The content stands for the whole app: a text that must
 * never reach the semantics tree, and a count of how often it is composed at all.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class LockGateTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val device = FakeDeviceAuthenticator()
    private var ticker = 0L
    private val lock =
        AppLock({ device.deviceAvailability }, { ticker }, AutoLockTimeout.M1, onForegroundUnlocked = {})

    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    /** How many copies of the content are in the composition now. */
    private var contentAlive = 0

    @Composable
    private fun Secret() {
        DisposableEffect(Unit) {
            contentAlive++
            onDispose { contentAlive-- }
        }
        Text(SECRET, Modifier.testTag(SECRET_TAG))
    }

    private fun show(
        state: Lifecycle.State = Lifecycle.State.RESUMED,
        content: @Composable () -> Unit = { Secret() },
    ) {
        owner.lifecycle.currentState = state
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                PftTheme(ThemePrefs(dynamicColor = false)) { LockGate(lock, device) { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun onUi(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    /** A trip to the background long enough to lock again. */
    private fun relock() =
        onUi {
            lock.onStart(owner)
            lock.onStop(owner)
            ticker += AutoLockTimeout.M1.millis
            lock.onStart(owner)
        }

    private fun assertNoContent() {
        compose.onAllNodesWithText(SECRET, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithTag(SECRET_TAG, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 0
        contentAlive shouldBe 0
    }

    /** Every piece of text in the lock screen's tree, in the order it is drawn. */
    private fun textsOnScreen(): List<String> {
        fun SemanticsNode.texts(): List<String> =
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                children.flatMap { it.texts() }
        return compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().texts()
    }

    @Test
    fun `while a prompt is showing the content is not composed`() {
        device.result = null

        show()

        lock.state.value shouldBe LockState.Authenticating
        compose.onNodeWithText("App locked").assertIsDisplayed()
        assertNoContent()
        textsOnScreen() shouldBe listOf("App locked")
    }

    @Test
    fun `while locked after a cancel the content is not composed`() {
        device.result = AuthResult.CANCELLED

        show()

        compose.onNodeWithText("Unlock cancelled.").assertIsDisplayed()
        assertNoContent()
    }

    @Test
    fun `while locked before the first resume the content is not composed and nothing is asked`() {
        show(state = Lifecycle.State.STARTED)

        lock.state.value shouldBe LockState.Locked()
        device.prompts shouldBe 0
        assertNoContent()
        textsOnScreen() shouldBe listOf("App locked")
    }

    @Test
    fun `with no screen lock the content is not composed, and only the security settings are offered`() {
        device.deviceAvailability = Availability.UNAVAILABLE

        show()

        lock.state.value shouldBe LockState.Unavailable
        assertNoContent()
        textsOnScreen() shouldBe
            listOf("Set a screen lock", "Set a screen lock on this phone to open the app.", "Open security settings")
        device.prompts shouldBe 0
    }

    @Test
    fun `unlocked composes the content and no lock screen`() {
        show()

        lock.state.value shouldBe LockState.Unlocked
        compose.onNodeWithText(SECRET).assertIsDisplayed()
        contentAlive shouldBe 1
        compose.onAllNodesWithText("App locked").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `what the content keeps in rememberSaveable is back after a relock`() {
        lateinit var kept: MutableState<String>
        show {
            kept = rememberSaveable { mutableStateOf("closed") }
            Text(kept.value)
        }
        onUi { kept.value = "opened" }
        device.result = null

        relock()
        compose.onAllNodesWithText("opened").fetchSemanticsNodes().size shouldBe 0
        onUi { device.finish(AuthResult.SUCCESS) }

        compose.onNodeWithText("opened").assertIsDisplayed()
    }

    @Test
    fun `the content leaves the tree when the app locks again, and when the screen lock is removed`() {
        show()
        compose.onNodeWithText(SECRET).assertIsDisplayed()
        device.result = null

        relock()

        lock.state.value shouldBe LockState.Authenticating
        assertNoContent()

        onUi { device.finish(AuthResult.SUCCESS) }
        compose.onNodeWithText(SECRET).assertIsDisplayed()
        onUi {
            device.deviceAvailability = Availability.UNAVAILABLE
            lock.onStop(owner)
            lock.onStart(owner)
        }

        compose.onNodeWithText("Set a screen lock").assertIsDisplayed()
        assertNoContent()
    }

    @Test
    fun `the prompt is asked for when the screen resumes, not before`() {
        device.result = null
        show(state = Lifecycle.State.STARTED)
        device.prompts shouldBe 0

        onUi { owner.lifecycle.currentState = Lifecycle.State.RESUMED }

        device.prompts shouldBe 1
    }

    @Test
    fun `each locked episode is prompted for once, however often the screen resumes`() {
        device.result = AuthResult.CANCELLED
        show()
        device.prompts shouldBe 1

        repeat(2) {
            onUi { owner.lifecycle.currentState = Lifecycle.State.STARTED }
            onUi { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        }
        // A short trip away and back does not ask again either: it is the same locked episode.
        onUi {
            lock.onStop(owner)
            lock.onStart(owner)
        }
        device.prompts shouldBe 1

        device.result = AuthResult.SUCCESS
        compose.onNodeWithText(UNLOCK).performClick()
        compose.onNodeWithText(SECRET).assertIsDisplayed()
        device.prompts shouldBe 2

        // The next time it locks is a new episode.
        device.result = AuthResult.CANCELLED
        relock()

        device.prompts shouldBe 3
        compose.onNodeWithText("Unlock cancelled.").assertIsDisplayed()
    }

    @Test
    fun `after a cancel, Unlock asks again and a success shows the content`() {
        device.result = AuthResult.CANCELLED
        show()
        device.result = AuthResult.SUCCESS

        compose.onNodeWithText(UNLOCK).performClick()

        compose.onNodeWithText(SECRET).assertIsDisplayed()
        device.prompts shouldBe 2
    }

    @Test
    fun `two taps on Unlock before the screen redraws ask only once`() {
        device.result = AuthResult.CANCELLED
        show()
        device.result = null
        // performClick redraws in between, and the button would be gone for the second tap.
        val tap =
            checkNotNull(
                compose
                    .onNodeWithText(UNLOCK)
                    .fetchSemanticsNode()
                    .config[SemanticsActions.OnClick]
                    .action,
            )

        onUi {
            tap()
            tap()
        }

        device.prompts shouldBe 2
    }

    @Test
    fun `each way a prompt fails has its own fixed words, and the screen shows nothing else`() {
        device.result = AuthResult.CANCELLED
        show()
        textsOnScreen() shouldBe listOf("App locked", "Unlock cancelled.", UNLOCK, QUICK_ADD)
        val messages =
            mapOf(
                AuthResult.LOCKED_OUT to "Too many attempts. Wait a moment, then try again.",
                AuthResult.FAILED to "That didn't work. Try again.",
                AuthResult.UNAVAILABLE to "Unlock isn't available right now. Try again.",
                AuthResult.CANCELLED to "Unlock cancelled.",
            )
        // Every way but a success is covered.
        messages.keys shouldBe AuthResult.entries.toSet() - AuthResult.SUCCESS

        messages.forEach { (result, message) ->
            device.result = result
            compose.onNodeWithText(UNLOCK).performClick()
            compose.waitForIdle()

            textsOnScreen() shouldBe listOf("App locked", message, UNLOCK, QUICK_ADD)
            assertNoContent()
        }
    }

    @Test
    fun `a prompt that throws leaves the app locked with Unlock, which still works`() {
        device.failure = IllegalStateException("the platform refused")

        show()

        lock.state.value shouldBe LockState.Locked(AuthResult.FAILED)
        textsOnScreen() shouldBe listOf("App locked", "That didn't work. Try again.", UNLOCK, QUICK_ADD)
        assertNoContent()
        device.prompts shouldBe 1

        device.failure = null
        compose.onNodeWithText(UNLOCK).performClick()

        compose.onNodeWithText(SECRET).assertIsDisplayed()
    }

    @Test
    fun `the title is a heading, the outcome is announced and Unlock is a full-size target`() {
        device.result = AuthResult.CANCELLED
        show()

        compose.onNodeWithText("App locked").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose
            .onNodeWithText("Unlock cancelled.")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        compose.onNodeWithText(UNLOCK).assertHeightIsAtLeast(56.dp)
    }

    @Test
    fun `Open security settings opens the phone's security settings and hands them nothing`() {
        device.deviceAvailability = Availability.UNAVAILABLE
        show()

        compose.onNodeWithText("Open security settings").performClick()

        val app = ApplicationProvider.getApplicationContext<Application>()
        val started = checkNotNull(shadowOf(app).nextStartedActivity) { "nothing was started" }
        started.action shouldBe Settings.ACTION_SECURITY_SETTINGS
        started.extras shouldBe null
        started.data shouldBe null
        started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION shouldBe 0
    }

    @Test
    fun `a phone with nothing to open the security settings stays on the lock screen`() {
        device.deviceAvailability = Availability.UNAVAILABLE
        show()
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)

        compose.onNodeWithText("Open security settings").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Open security settings").assertIsDisplayed()
        assertNoContent()
    }

    private fun application() = ApplicationProvider.getApplicationContext<Application>()

    private fun clickOf(label: String): () -> Boolean =
        checkNotNull(
            compose
                .onNodeWithText(label)
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action,
        )

    @Test
    fun `Add transaction starts quick add by name, hands it nothing and leaves the app locked`() {
        device.result = AuthResult.CANCELLED
        show()

        compose.onNodeWithText(QUICK_ADD).performClick()
        compose.waitForIdle()

        val started = checkNotNull(shadowOf(application()).nextStartedActivity) { "nothing was started" }
        started.component shouldBe ComponentName(application(), QuickAddActivity::class.java)
        started.action shouldBe null
        started.data shouldBe null
        started.extras shouldBe null
        started.flags shouldBe 0
        lock.state.value shouldBe LockState.Locked(AuthResult.CANCELLED)
        device.prompts shouldBe 1
        assertNoContent()
    }

    @Test
    fun `Add transaction is a full-size target below Unlock`() {
        device.result = AuthResult.CANCELLED
        show()

        compose.onNodeWithText(QUICK_ADD).assertHeightIsAtLeast(56.dp)
        val unlock = compose.onNodeWithText(UNLOCK).getUnclippedBoundsInRoot()
        val quickAdd = compose.onNodeWithText(QUICK_ADD).getUnclippedBoundsInRoot()
        (quickAdd.top > unlock.bottom) shouldBe true
    }

    @Test
    fun `back from quick add nothing prompts by itself, and Unlock still works`() {
        device.result = AuthResult.CANCELLED
        show()
        compose.onNodeWithText(QUICK_ADD).performClick()

        // What happens next on a phone: this screen pauses, quick add locks the app, and this screen resumes.
        onUi { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        onUi { lock.lock() }
        device.result = AuthResult.SUCCESS
        onUi { owner.lifecycle.currentState = Lifecycle.State.RESUMED }

        device.prompts shouldBe 1
        assertNoContent()
        compose.onNodeWithText(UNLOCK).performClick()
        compose.onNodeWithText(SECRET).assertIsDisplayed()
    }

    @Test
    fun `Add transaction tapped before the screen redraws after Unlock opens nothing over the prompt`() {
        device.result = AuthResult.CANCELLED
        show()
        device.result = null
        val unlock = clickOf(UNLOCK)
        val quickAdd = clickOf(QUICK_ADD)

        onUi {
            unlock()
            quickAdd()
        }

        lock.state.value shouldBe LockState.Authenticating
        shadowOf(application()).nextStartedActivity shouldBe null
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun `a dialog, sheet, menu and snackbar open at relock are not left over the lock screen`() {
        val overlays = listOf("secret dialog", "secret sheet", "secret menu", "secret snackbar")
        show {
            Secret()
            val snackbars = remember { SnackbarHostState() }
            LaunchedEffect(Unit) {
                snackbars.showSnackbar("secret snackbar", duration = SnackbarDuration.Indefinite)
            }
            SnackbarHost(snackbars)
            AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text("secret dialog") })
            ModalBottomSheet(onDismissRequest = {}) { Text("secret sheet") }
            DropdownMenu(expanded = true, onDismissRequest = {}) {
                DropdownMenuItem(text = { Text("secret menu") }, onClick = {})
            }
        }
        overlays.forEach { compose.onAllNodesWithText(it).fetchSemanticsNodes().size shouldBe 1 }
        // The dialog and the sheet are windows of their own.
        ShadowDialog.getShownDialogs().count { it.isShowing } shouldBe 2
        device.result = null

        relock()

        overlays.forEach {
            compose.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 0
        }
        ShadowDialog.getShownDialogs().count { it.isShowing } shouldBe 0
        assertNoContent()
    }
}
