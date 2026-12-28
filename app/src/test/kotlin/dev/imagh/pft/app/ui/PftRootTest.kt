package dev.imagh.pft.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackupFailed
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.DbKeyUnavailable.Reason
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.nav.HOME_MARKER
import dev.imagh.pft.app.ui.nav.awaitHomeLoaded
import dev.imagh.pft.app.ui.nav.openMore
import dev.imagh.pft.app.ui.nav.tabCount
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.settings.SettingKeys
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/**
 * [PftRoot] maps the launch state to what is drawn, through the real [AppContainer] over a real
 * Room database: nothing while opening, the fail-closed screen for each fail-closed cause, and for a
 * ready database the navigation host's first screen (Setup on a fresh install, Home otherwise). The
 * whole first-run flow is `SetupFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class PftRootTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()

    /** A phone whose prompt grants at once, unless a test says otherwise. */
    private val authenticator = FakeDeviceAuthenticator()

    /** A container over [open] whose lock asks [authenticator], with no lifecycle observer of its own. */
    private fun container(
        attachLock: (AppLock) -> Unit = {},
        open: () -> DatabaseStartup = { DatabaseStartup.Ready(database) },
    ) = AppContainer(open, attachLock = attachLock, availability = { authenticator.deviceAvailability })

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun show(container: AppContainer) =
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) { PftRoot(container, authenticator) }
        }

    // awaitMain, not compose.waitUntil: Home's ViewModel runs on the main dispatcher (A5e learning).
    private fun waitForText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun `an inconsistent identity shows the fail-closed screen with its code`() {
        val kit = RoomTestKit(database)
        runBlocking {
            kit.settingsRepository.put(AppSetting(SettingKeys.CURRENT_DEVICE_ID, "no-such-device", kit.clock.instant()))
        }

        show(container())
        waitForText("Code: IDENTITY_CORRUPT")

        compose.onNodeWithText("Your data can't be opened").assertIsDisplayed()
        compose.onNode(hasText("who uses this phone", substring = true)).assertIsDisplayed()
        // The fail-closed screen is outside the navigation host, so no tab bar is drawn over it.
        compose.tabCount() shouldBe 0
    }

    @Test
    fun `a ready, initialised database shows Home and no fail-closed screen`() {
        runBlocking { RoomTestKit(database).initialise() }

        show(container())
        compose.awaitHomeLoaded()

        compose.onNodeWithText(HOME_MARKER).assertIsDisplayed()
        compose.tabCount() shouldBe 5
        compose.onAllNodesWithText("Welcome").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithText("Your data can't be opened").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a ready, fresh database shows Setup and no fail-closed screen`() {
        show(container())
        waitForText("Welcome")

        compose.onNodeWithText("Set up this phone").assertIsDisplayed()
        compose.onAllNodesWithText("Your data can't be opened").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `an unavailable key shows the fail-closed screen with the reason code`() {
        show(container { DatabaseStartup.KeyUnavailable(Reason.KEK_MISSING) })
        waitForText("Code: KEK_MISSING")

        compose.onNodeWithText("Your data can't be opened").assertIsDisplayed()
        compose.onNode(hasText("could not get the key", substring = true)).assertIsDisplayed()
    }

    private fun assertStartFailureShown(
        failure: Exception,
        code: String,
        explanation: String,
    ) {
        show(container { throw failure })
        waitForText("Code: $code")

        compose.onNodeWithText("Your data can't be opened").assertIsDisplayed()
        compose.onNodeWithText(explanation).assertIsDisplayed()
        compose.onNode(hasText("Restart the phone and try again", substring = true)).assertIsDisplayed()
        compose.tabCount() shouldBe 0
    }

    @Test
    fun `a failed backup shows the fail-closed screen with its explanation and code`() =
        assertStartFailureShown(
            PreMigrationBackupFailed("IOException"),
            "BACKUP_FAILED",
            "Personal Finance Tracker could not make its safety copy before updating your data, so it did not " +
                "update anything. Your data has not been changed or deleted. Check that the phone has free space.",
        )

    @Test
    fun `a database that cannot be read shows the fail-closed screen with its explanation and code`() =
        assertStartFailureShown(
            SQLiteNotADatabaseException("file is not a database"),
            "DATABASE_UNOPENABLE",
            "Personal Finance Tracker could not open its database: the file looks damaged or the key does not " +
                "match it. Nothing has been deleted or replaced.",
        )

    @Test
    fun `any other failed start shows the fail-closed screen with its explanation and code`() =
        assertStartFailureShown(
            IllegalStateException("cannot open"),
            "START_FAILED",
            "Personal Finance Tracker could not start safely. Your data has not been deleted or replaced.",
        )

    @Test
    fun `a lock that is not passed draws the lock screen, and nothing of the app`() {
        runBlocking { RoomTestKit(database).initialise() }
        authenticator.result = AuthResult.CANCELLED

        show(container())
        waitForText("Unlock cancelled.")

        compose.onNodeWithText("App locked").assertIsDisplayed()
        compose.onAllNodesWithText(HOME_MARKER).fetchSemanticsNodes().size shouldBe 0
        compose.tabCount() shouldBe 0
    }

    @Test
    fun `while the database is opening nothing is drawn but the canvas`() {
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            show(
                container {
                    release.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    DatabaseStartup.KeyUnavailable(Reason.KEK_MISSING)
                },
            )
            compose.waitForIdle()

            compose.onAllNodesWithText("Your data can't be opened").fetchSemanticsNodes().size shouldBe 0
            compose.onRoot().printToString() shouldNotContain "Text"
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `the container's foreground run counter reaches the Recurring screen, which reloads when it ticks`() {
        val world = QueryWorld(RoomTestKit(database))
        runBlocking { world.start() }
        val attached = CopyOnWriteArrayList<AppLock>()
        show(container(attachLock = { attached += it }))
        compose.awaitHomeLoaded()
        compose.openMore()
        compose.onNodeWithText("Recurring").performClick()
        waitForText("0 active")
        // A rule that fell due yesterday, written behind the screen's back: it has not been told, so it shows nothing.
        val yesterday = LocalDate.now().minusDays(1)
        runBlocking {
            RoomTestKit(database).recurring.create(
                RecurringRuleDraft(
                    name = "Rent",
                    kind = RuleKind.RECURRING,
                    type = TransactionType.EXPENSE,
                    amount = Paise(1_500_000),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(Frequency.DAILY, 1, yesterday, null, null),
                    mode = RuleMode.CONFIRM,
                ),
                yesterday,
            )
        }
        compose.onAllNodesWithText("1 active").fetchSemanticsNodes().size shouldBe 0

        // The gate unlocked with the granting prompt; the app is now told it is in the foreground, so the container's
        // trigger catches up and ticks the counter PftRoot passed on.
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry.createUnsafe(this)
            }
        authenticator.prompts shouldBe 1
        compose.runOnUiThread { attached.single().onStart(owner) }

        waitForText("1 active")
        // The rule is listed under Needs you and under Active, so more than one node says its name.
        compose.onAllNodesWithText("Rent").fetchSemanticsNodes().isNotEmpty() shouldBe true
    }
}
