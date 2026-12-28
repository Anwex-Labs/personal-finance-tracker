package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.PftRoot
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Locking takes the app out of the composition; unlocking gives back the same place (plan HD4, §12 Q4): the back stack
 * of the real navigation host, and what was typed, over a real Room database.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1500dp-xxhdpi")
class LockRestoreFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val authenticator = FakeDeviceAuthenticator()
    private val attached = CopyOnWriteArrayList<AppLock>()
    private var ticker = 0L
    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
    private var container = newContainer()

    /** The store the ViewModels live in: replaced, with [container], to stand for a new process. */
    private var store = newStore()

    private fun newContainer() =
        AppContainer(
            { DatabaseStartup.Ready(database) },
            attachLock = { attached += it },
            availability = { authenticator.deviceAvailability },
            elapsedRealtime = { ticker },
        )

    private fun newStore() =
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    /** The activity's lifecycle, which outlives every lock and unlock. */
    private lateinit var activityLifecycle: LifecycleRegistry

    private val app: @Composable () -> Unit = {
        activityLifecycle = LocalLifecycleOwner.current.lifecycle as LifecycleRegistry
        CompositionLocalProvider(LocalViewModelStoreOwner provides store) {
            PftTheme(ThemePrefs(dynamicColor = false)) { PftRoot(container, authenticator) }
        }
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun count(text: String) =
        compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    /**
     * The app goes to the background for longer than "Lock after" and comes back; the prompt that follows is held, so
     * the lock screen stays.
     */
    private fun relock() {
        authenticator.result = null
        compose.runOnUiThread {
            val lock = attached.single()
            lock.onStart(owner)
            lock.onStop(owner)
            ticker += AutoLockTimeout.M1.millis
            lock.onStart(owner)
        }
        awaitText("App locked")
    }

    private fun unlock() {
        compose.runOnUiThread { authenticator.finish(AuthResult.SUCCESS) }
        compose.waitForIdle()
    }

    private fun typeInNewCategoryForm() {
        compose.openMore()
        compose.onNodeWithText("Categories").performClick()
        awaitText("Food & dining")
        compose.onNodeWithContentDescription("Add category").performClick()
        awaitText("New category")
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Pets and vet")
    }

    private fun assertTheFormIsBackAndBackGoesToCategoriesThenMore() {
        awaitText("Pets and vet")
        compose.onNodeWithText("New category").assertIsDisplayed()

        Espresso.pressBack()
        awaitText("Food & dining")
        count("New category") shouldBe 0

        Espresso.pressBack()
        compose.awaitMoreLoaded()
        count("Food & dining") shouldBe 0
    }

    private fun initialise() =
        runBlocking {
            kit.initialise()
            kit.categories.seedDefaults()
        }

    @Test
    fun `after a relock and unlock the category form is back with the typed name, and Back walks the same way`() {
        initialise()
        compose.setContent(app)
        compose.awaitHomeLoaded()
        typeInNewCategoryForm()

        relock()

        count("New category") shouldBe 0
        count("Pets and vet") shouldBe 0

        unlock()

        assertTheFormIsBackAndBackGoesToCategoriesThenMore()
    }

    @Test
    fun `the place is kept when the screen is recreated while locked`() {
        initialise()
        val restoration = StateRestorationTester(compose)
        restoration.setContent(app)
        compose.awaitHomeLoaded()
        typeInNewCategoryForm()
        relock()

        restoration.emulateSavedInstanceStateRestore()

        awaitText("App locked")
        count("New category") shouldBe 0
        count("Pets and vet") shouldBe 0

        unlock()

        assertTheFormIsBackAndBackGoesToCategoriesThenMore()
    }

    @Test
    fun `after the process is killed the app starts locked, and unlocking returns to the same screen`() {
        initialise()
        val restoration = StateRestorationTester(compose)
        restoration.setContent(app)
        compose.awaitHomeLoaded()
        typeInNewCategoryForm()
        // What survives a killed process is the saved state only: the lock, the services and the ViewModels are new.
        authenticator.result = null
        compose.runOnUiThread {
            attached.clear()
            container = newContainer()
            store = newStore()
        }

        restoration.emulateSavedInstanceStateRestore()

        awaitText("App locked")
        authenticator.prompts shouldBe 2
        count("New category") shouldBe 0

        unlock()

        awaitText("New category")
        Espresso.pressBack()
        awaitText("Food & dining")
    }

    @Test
    fun `after the process is killed, a recreation on the lock screen still returns to the same screen`() {
        initialise()
        val restoration = StateRestorationTester(compose)
        restoration.setContent(app)
        compose.awaitHomeLoaded()
        typeInNewCategoryForm()
        authenticator.result = null
        compose.runOnUiThread {
            attached.clear()
            container = newContainer()
            store = newStore()
        }
        restoration.emulateSavedInstanceStateRestore()
        awaitText("App locked")

        // The new process has not been unlocked yet, and the activity is recreated again (a rotation).
        restoration.emulateSavedInstanceStateRestore()
        awaitText("App locked")
        count("New category") shouldBe 0
        unlock()

        awaitText("New category")
        Espresso.pressBack()
        awaitText("Food & dining")
    }

    @Test
    fun `locking and unlocking again and again leaves nothing more observing the activity`() {
        initialise()
        compose.setContent(app)
        compose.awaitHomeLoaded()
        compose.waitForIdle()
        val afterFirstUnlock = compose.runOnUiThread { activityLifecycle.observerCount }

        repeat(3) {
            relock()
            unlock()
            compose.awaitHomeLoaded()
        }
        compose.waitForIdle()

        compose.runOnUiThread { activityLifecycle.observerCount } shouldBe afterFirstUnlock
    }

    @Test
    fun `a phone that has just been set up does not show Setup again after a relock`() {
        compose.setContent(app)
        awaitText("Welcome")
        compose.onNode(hasSetTextAction() and hasText("Your name")).performTextReplacement("Akash")
        compose.onNode(hasSetTextAction() and hasText("This phone's name")).performTextReplacement("Pixel")
        compose.onNodeWithText("Continue").performClick()
        compose.awaitHomeLoaded()

        relock()
        count(HOME_MARKER) shouldBe 0
        unlock()

        compose.awaitHomeLoaded()
        count("Welcome") shouldBe 0
    }
}
