package dev.imagh.pft.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The lock through the real [MainActivity] over a fresh install: the activity hands the application's authenticator
 * to the gate, and recreating the activity (a rotation) neither opens the app nor strands the lock.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = HeldPromptApplication::class)
class MainActivityLockTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<HeldPromptApplication>()

    @After
    fun closeDatabase() = app.database.closeWhenIdle()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun assertNoSetupScreen() {
        compose.onAllNodesWithText("Welcome").fetchSemanticsNodes().size shouldBe 0
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }

    @Test
    fun `recreating the activity while a prompt is held ends locked with Unlock, and asks nothing again`() {
        awaitText("App locked")
        awaitMain { app.authenticator.prompts == 1 }
        assertNoSetupScreen()

        recreate()

        awaitText("Unlock cancelled.")
        compose.onNodeWithText("Unlock").assertIsDisplayed()
        assertNoSetupScreen()
        app.authenticator.prompts shouldBe 1

        compose.onNodeWithText("Unlock").performClick()
        compose.waitForIdle()
        app.authenticator.prompts shouldBe 2
        compose.runOnUiThread { app.authenticator.finish(AuthResult.SUCCESS) }

        awaitText("Welcome")
    }

    @Test
    fun `recreating an unlocked activity stays unlocked and asks nothing`() {
        awaitMain {
            compose.waitForIdle()
            app.authenticator.prompts == 1
        }
        compose.runOnUiThread { app.authenticator.finish(AuthResult.SUCCESS) }
        awaitText("Welcome")

        recreate()

        awaitText("Welcome")
        app.authenticator.prompts shouldBe 1
        compose.onAllNodesWithText("App locked").fetchSemanticsNodes().size shouldBe 0
    }
}

/** An application over an in-memory database whose prompts are held until the test ends them. */
class HeldPromptApplication : PftApplication() {
    val database: PftDatabase by lazy { TestDatabase.create() }

    override val authenticator = FakeDeviceAuthenticator().also { it.result = null }

    override val container: AppContainer by lazy {
        AppContainer(
            { DatabaseStartup.Ready(database) },
            attachLock = {},
            availability = { authenticator.deviceAvailability },
        )
    }
}
