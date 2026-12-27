package dev.imagh.pft.app.ui.goals

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Instant

/** The wired Goals screen reads again when it resumes, so a change made elsewhere shows on return (slice G5a). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalsRouteResumeTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun `a goal made while the screen was paused is listed when it resumes`() {
        runBlocking { QueryWorld(kit).start() }
        val owner = Owner()
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                PftTheme(ThemePrefs(dynamicColor = false)) {
                    GoalsRoute(
                        AppServices(database, EpochMillis.clock(), kit.auditLog),
                        { now },
                        GoalsNavigation(back = {}, add = {}, open = {}),
                        Returned(notFound = false, onNotFoundShown = {}, deleted = null, onDeletedHandled = {}),
                    )
                }
            }
        }
        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        awaitText("None yet")

        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.STARTED }
        runBlocking { kit.goals.create(GoalDraft("Emergency fund", Paise(100_000_00))) }
        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }

        awaitText("Emergency fund")
    }
}
