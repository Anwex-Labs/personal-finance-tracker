package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.LifecycleOwner
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.identity.Identity
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings end to end (slice H1c, plan HD6, HD7): More to Settings on the real navigation host, over real in-memory
 * Room and a real [AppLock] on a fake ticker. It asserts what is on screen, what was stored and audited, and what the
 * lock then does.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class SettingsFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private var now = 1_000L
    private val lock = AppLock({ Availability.AVAILABLE }, { now }, AutoLockTimeout.M1, onForegroundUnlocked = {})
    private val owner =
        object : LifecycleOwner {
            override val lifecycle get() = error("not used")
        }
    private lateinit var identity: Identity

    @Before
    fun setUp() {
        identity = blocking { kit.initialise() }
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun stored(): String? = blocking { kit.settings.get("auto_lock_seconds") }

    private fun trail(): List<AuditEntry> = blocking { kit.trailOf("app_setting", "auto_lock_seconds") }

    /** Whether the lock, unlocked and then away for [millis], comes back locked: its "Lock after" as behaviour. */
    private fun relocksAfter(millis: Long): Boolean {
        lock.onStart(owner)
        if (lock.beginAuth()) lock.authSucceeded()
        lock.state.value shouldBe LockState.Unlocked
        lock.onStop(owner)
        now += millis
        lock.onStart(owner)
        return lock.state.value != LockState.Unlocked
    }

    private fun show() {
        compose.setContent {
            val navController = rememberNavController()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                PftNavHost(
                    AppServices(database, EpochMillis.clock(), kit.auditLog),
                    hasIdentity = true,
                    lock = lock,
                    navController = navController,
                )
            }
        }
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
        }

    private val isChoice = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun rowTexts(name: String): List<String> =
        compose
            .onNodeWithText(name)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }
            .sorted()

    private fun openSettings(lockAfter: String = "1 minute") {
        compose.openMore()
        compose.onNodeWithText("Settings").performClick()
        awaitText(lockAfter)
    }

    private fun choose(label: String) {
        compose.onNodeWithText("Lock after").performClick()
        compose.onNode(hasText(label) and isChoice).performClick()
    }

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test
    fun `More lists Settings last with its words, and it opens the screen with the default choice and version`() {
        show()
        compose.openMore()

        compose.onNodeWithText("App lock and diagnostics").assertIsDisplayed()
        (top("Settings") > top("Goals")) shouldBe true
        compose.onNodeWithText("Settings").performClick()
        awaitText("1 minute")

        rowTexts("Lock after") shouldBe listOf("1 minute", "Lock after")
        rowTexts("Version") shouldBe listOf("0.1.0 (1)", "Version")
        rowTexts("Diagnostics") shouldBe listOf("Diagnostics")
        (top("Version") > top("Diagnostics")) shouldBe true
        // The pushed screen hides the tab bar.
        compose.tabCount() shouldBe 0
        stored() shouldBe null

        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        compose.tabCount() shouldBe TAB_ORDER.size
    }

    @Test
    fun `choosing 5 minutes saves it with one attributed audit row, shows it and hands it to the lock`() {
        show()
        openSettings()

        choose("5 minutes")
        awaitText("5 minutes")
        database.awaitSettled()

        stored() shouldBe "300"
        val entry = trail().single()
        entry.action shouldBe AuditAction.CREATE
        entry.userId shouldBe identity.user.id
        entry.deviceId shouldBe identity.device.id
        rowTexts("Lock after") shouldBe listOf("5 minutes", "Lock after")
        relocksAfter(AutoLockTimeout.M5.millis - 1) shouldBe false
        relocksAfter(AutoLockTimeout.M5.millis) shouldBe true
    }

    @Test
    fun `choosing the saved value again writes nothing`() {
        show()
        openSettings()
        choose("5 minutes")
        awaitText("5 minutes")
        database.awaitSettled()

        choose("5 minutes")
        compose.waitForIdle()
        database.awaitSettled()

        stored() shouldBe "300"
        trail().map { it.action } shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `Settings opened again reads the saved value`() {
        blocking { kit.settings.set("auto_lock_seconds", "900") }
        show()
        openSettings("15 minutes")

        compose.onNodeWithText("Lock after").performClick()
        compose.onNode(hasText("15 minutes") and isChoice).assertIsSelected()
    }
}
