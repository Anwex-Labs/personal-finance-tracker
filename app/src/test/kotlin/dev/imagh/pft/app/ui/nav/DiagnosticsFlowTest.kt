package dev.imagh.pft.app.ui.nav

import android.content.Context
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackup
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Diagnostics end to end (slice H H2c, plan HD9, SEC-5): Settings to Diagnostics on the real navigation host, over
 * real in-memory Room, a real lock and a fixed clock. The window is tall enough to compose every row. The database
 * file and the safety copy are the test's own bytes, because the database under test is in memory.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h3200dp-xxhdpi")
class DiagnosticsFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val databaseFile = context.getDatabasePath(PftDatabase.NAME)
    private val backups = File(context.noBackupFilesDir, PreMigrationBackup.DIR_NAME)
    private val lock =
        AppLock({ Availability.AVAILABLE }, { 0L }, AutoLockTimeout.M1, onForegroundUnlocked = {})
    private val lastRun = MutableStateFlow<CatchUpRun?>(null)
    private var warningColour = Color.Unspecified

    @Before
    fun writeFiles() {
        removeFiles()
        databaseFile.parentFile!!.mkdirs()
        // Not SQLite's plain header, so the file reads as encrypted.
        databaseFile.writeBytes(ByteArray(FILE_BYTES) { 7 })
        backups.mkdirs()
        File(backups, PreMigrationBackup.backupName(OLD_SCHEMA)).writeText("x")
    }

    @After
    fun removeFiles() {
        databaseFile.delete()
        backups.deleteRecursively()
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, null)
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun show() {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                warningColour = PftTheme.money.warning
                PftNavHost(
                    AppServices(database, EpochMillis.clock(), kit.auditLog),
                    hasIdentity = true,
                    lock = lock,
                    clock = { Clock.fixed(NOW, ZONE) },
                    lastRun = lastRun,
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

    private fun openSettings() {
        compose.openMore()
        compose.onNodeWithText("Settings").performClick()
        awaitText("1 minute")
    }

    private fun openFromSettings() {
        compose.onNodeWithText("Diagnostics").performClick()
        awaitText("Refresh")
    }

    private fun open() {
        openSettings()
        openFromSettings()
    }

    private fun row(label: String): SemanticsNode = compose.onNodeWithText(label).fetchSemanticsNode()

    /** What one row's single node says, in its order: the label, then the value. */
    private fun texts(label: String): List<String> =
        row(label)
            .config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }

    private fun descriptions(label: String): List<String> =
        row(label).config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun styleOfValue(
        label: String,
        value: String,
    ): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        compose
            .onNode(hasText(value) and hasAnySibling(hasText(label)), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().layoutInput.style
    }

    private fun account(name: String = "Cash"): Account =
        blocking { kit.accounts.create(AccountDraft(name, AccountType.BANK, Paise(0))) }

    private fun spend(
        account: Account,
        paise: Long,
        title: String? = null,
        line: LineDraft = LineDraft(amount = Paise(paise), categoryId = null),
    ): TransactionWithLines =
        blocking {
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(paise),
                    NOW,
                    account.meta.id,
                    title = title,
                    lines = listOf(line),
                ),
            )
        }

    /** Three accounts, two tags, one live transaction of one item and one deleted transaction. */
    private fun seedRecords() {
        blocking { kit.initialise() }
        val cash = account()
        account("Wallet")
        account("Card")
        blocking { kit.tags.create("Home") }
        blocking { kit.tags.create("Work") }
        spend(cash, 100)
        blocking { kit.transactions.delete(spend(cash, 200).transaction.meta.id) }
    }

    /** Every row but the check's time, for [seedRecords], the test's files and the run of the test below. */
    private fun expectedRows(): List<Pair<String, String>> {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val sqlite =
            database.openHelper.readableDatabase.query("SELECT sqlite_version()").use {
                it.moveToFirst()
                it.getString(0)
            }
        val audit = blocking { database.diagnosticsDao().counts().auditEntries }
        return listOf(
            "Version" to "0.1.0 (1)",
            "Build" to if (debuggable) "debug" else "release",
            "Schema" to "${PftDatabase.VERSION} (app) · ${PftDatabase.VERSION} (file)",
            "Encryption" to "Encrypted",
            "SQLite" to sqlite,
            "File size (without log)" to "2.4 MB",
            "Safety copies" to "1 · newest schema $OLD_SCHEMA",
            "Accounts" to "3",
            "Categories" to "0",
            "Tags" to "2",
            "Transactions" to "1",
            "Deleted transactions" to "1",
            "Transaction lines" to "1",
            "Budgets" to "0",
            "Recurring rules" to "0",
            "Recurring dates" to "0",
            "Loans" to "0",
            "Goals" to "0",
            "Audit entries" to "$audit",
            "Users" to "1",
            "Devices" to "1",
            "Breakdown mismatches" to "0",
            "Added" to "4",
            "Waiting" to "5",
            "Blocked" to "6",
            "Failed" to "0",
            "Took" to "38 ms",
            "Lock after" to "1 minute",
            "Screen lock" to "Set up",
        )
    }

    @Test
    fun `each group shows its numbers, one node per row`() {
        seedRecords()
        lastRun.value =
            CatchUpRun(RAN_AT, created = 4, pending = 5, blocked = 6, failedRules = 0, took = Duration.ofMillis(38))
        val expected = expectedRows()
        show()
        open()

        val groups = listOf("App", "Database", "Records", "Integrity", "Last recurring check", "Lock")
        val tops =
            groups.map {
                compose
                    .onNode(hasText(it) and isHeading())
                    .fetchSemanticsNode()
                    .positionInRoot.y
            }
        tops shouldBe tops.sorted()
        expected.map { (label, _) -> texts(label) } shouldBe expected.map { (label, value) -> listOf(label, value) }
        // Nothing is wrong, so nothing is marked.
        compose.onAllNodesWithContentDescription("Warning").fetchSemanticsNodes().size shouldBe 0
        // 14:32 UTC in the clock's zone, written for a 12-hour phone.
        texts("Time").map { it.replace(NARROW_SPACE, ' ') } shouldBe listOf("Time", "8:02 PM")
    }

    @Test
    fun `the check's time follows the phone's 24-hour setting`() {
        blocking { kit.initialise() }
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        lastRun.value = CatchUpRun(RAN_AT, 0, 0, 0, 0, Duration.ZERO)
        show()
        open()

        texts("Time") shouldBe listOf("Time", "20:02")
    }

    @Test
    fun `before any run the check says so and shows no counts`() {
        blocking { kit.initialise() }
        show()
        open()

        texts("Time") shouldBe listOf("Time", "Not run since the app started")
        listOf("Added", "Waiting", "Blocked", "Failed", "Took").filter(::has) shouldBe emptyList()
    }

    @Test
    fun `a mismatch above 0 is marked by a spoken warning icon and the warning tone`() {
        blocking { kit.initialise() }
        val stored = spend(account(), 500)
        blocking {
            val line =
                database.transactionLineDao().byId(
                    stored.lines
                        .single()
                        .meta.id.value,
                )!!
            database.transactionLineDao().update(line.copy(amount = 501))
        }
        show()
        open()

        texts("Breakdown mismatches") shouldBe listOf("Breakdown mismatches", "1")
        descriptions("Breakdown mismatches") shouldBe listOf("Warning")
        styleOfValue("Breakdown mismatches", "1").color shouldBe warningColour
        styleOfValue("Breakdown mismatches", "1").fontWeight shouldBe FontWeight.Bold
        // The control: a row with nothing wrong has neither.
        descriptions("Transactions") shouldBe emptyList()
        (styleOfValue("Transactions", "1").color == warningColour) shouldBe false
    }

    @Test
    fun `Refresh reads again, so a new transaction raises the count`() {
        blocking { kit.initialise() }
        val cash = account()
        show()
        open()
        texts("Transactions") shouldBe listOf("Transactions", "0")

        spend(cash, 100)
        texts("Transactions") shouldBe listOf("Transactions", "0")
        compose.onNodeWithText("Refresh").performClick()

        awaitMain {
            compose.waitForIdle()
            texts("Transactions") == listOf("Transactions", "1")
        }
    }

    @Test
    fun `going back and opening it again reads again`() {
        blocking { kit.initialise() }
        val cash = account()
        show()
        open()
        texts("Transactions") shouldBe listOf("Transactions", "0")
        compose.tabCount() shouldBe 0

        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("1 minute")
        has("Refresh") shouldBe false
        spend(cash, 100)
        openFromSettings()

        texts("Transactions") shouldBe listOf("Transactions", "1")
    }

    @Test
    fun `a read that fails says so in fixed words, and Refresh reads once it can`() {
        blocking { kit.initialise() }
        show()
        openSettings()
        database.openHelper.writableDatabase.execSQL("ALTER TABLE goal RENAME TO goal_gone")

        compose.onNodeWithText("Diagnostics").performClick()
        awaitText("Couldn't read diagnostics")
        has("Accounts") shouldBe false
        spoken().filter { "goal" in it.lowercase() } shouldBe emptyList()

        database.openHelper.writableDatabase.execSQL("ALTER TABLE goal_gone RENAME TO goal")
        compose.onNodeWithText("Refresh").performClick()
        awaitText("Accounts")
        has("Couldn't read diagnostics") shouldBe false
    }

    @Test
    fun `no name, payee, tag, goal, amount or path is shown or spoken`() {
        blocking { kit.identity.initialise("Asha", "Pixel 8") }
        val bank = account("HDFC Salary")
        val coffee = CategoryDraft("Coffee", CategoryColour.CORAL)
        val category = blocking { kit.categories.create(null, CategoryKind.EXPENSE, coffee) }
        val tag = blocking { kit.tags.create("Goa trip") }
        spend(
            bank,
            AMOUNT,
            title = "Blue Tokai Coffee",
            line = LineDraft(amount = Paise(AMOUNT), categoryId = category.meta.id, tagIds = setOf(tag.meta.id)),
        )
        blocking { kit.goals.create(GoalDraft("Emergency fund", Paise(AMOUNT))) }
        lastRun.value = CatchUpRun(RAN_AT, 1, 0, 0, 0, Duration.ofMillis(38))
        // The seed is really there: one of each.
        listOf("account", "tag", "ledger_transaction", "goal", "user_profile", "device")
            .map { database.rowCount(it) } shouldBe List(6) { 1L }
        show()
        open()

        val said = spoken()

        // The scan saw the screen, to its last row, with the seeded records counted.
        said shouldContain "Screen lock"
        said shouldContain "Set up"
        said shouldContain "Devices"
        listOf("Accounts", "Tags", "Transactions", "Goals").map { texts(it)[1] } shouldBe List(4) { "1" }
        val names = listOf("Asha", "Pixel", "HDFC", "Tokai", "Coffee", "Goa trip", "Emergency")
        val secrets = names + listOf("₹", "1,234", "1234", "/data/")
        secrets.filter { secret -> said.any { it.contains(secret, ignoreCase = true) } } shouldBe emptyList()
    }

    /** Every text and description of every node on screen, merged and unmerged. */
    private fun spoken(): List<String> =
        listOf(false, true).flatMap { unmerged ->
            compose
                .onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = unmerged)
                .fetchSemanticsNodes()
                .flatMap { node ->
                    val config = node.config
                    config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                        listOfNotNull(
                            config.getOrNull(SemanticsProperties.StateDescription),
                            config.getOrNull(SemanticsProperties.PaneTitle),
                            config.getOrNull(SemanticsProperties.EditableText)?.text,
                        )
                }
        }

    private companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
        val NOW: Instant = Instant.parse("2026-12-28T15:00:00Z")
        val RAN_AT: Instant = Instant.parse("2026-12-28T14:32:00Z")
        const val AMOUNT = 123_456L
        const val FILE_BYTES = 2_400_000
        const val OLD_SCHEMA = 10

        /** What this phone's clock puts before "PM". */
        val NARROW_SPACE = 0x202F.toChar()
    }
}
