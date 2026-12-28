package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.time.LocalDate

/**
 * The recurring rule form end to end (slice E E4c, plan ED17): real in-memory Room, the real navigation host and the
 * real services, opened from the Recurring screen's add button. It asserts what is on screen and what is persisted
 * (the stored rule, its occurrences, its audit trail). "Today" is 8 Dec 2026 in Kolkata (a Tuesday). Dates read in the
 * test locale (en-US).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringEditFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), zone)
    private var navController: NavHostController? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(), RoomAuditLog(database.auditDao())),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = controller,
                        clock = { now },
                        catchUpRuns = MutableStateFlow(0),
                    )
                }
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

    private fun awaitGone(text: String) =
        awaitMain {
            compose.waitForIdle()
            !has(text)
        }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun tapField(description: String) = compose.onNodeWithContentDescription(description).performClick()

    /** A picker or date field speaks as one button by its content description (its label and value together). */
    private fun hasField(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    /** True when a field whose spoken description starts with [label] is on screen, whatever its value. */
    private fun hasFieldLabelled(label: String) =
        compose.onAllNodesWithContentDescription("$label,", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            hasField(label)

    private fun awaitField(description: String) =
        awaitMain {
            compose.waitForIdle()
            hasField(description)
        }

    private fun awaitFieldLabelled(label: String) =
        awaitMain {
            compose.waitForIdle()
            hasFieldLabelled(label)
        }

    private fun awaitNoFieldLabelled(label: String) =
        awaitMain {
            compose.waitForIdle()
            !hasFieldLabelled(label)
        }

    private fun typeInto(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextInput(text)

    private fun save() = compose.onNodeWithText("Save").performClick()

    private fun storedRules(): List<RecurringRule> = blocking { kit.recurringRuleRepository.allLive() }

    private fun occurrenceCount() = database.rowCount("recurring_occurrence")

    /** More, its "Recurring" row, then the add button, and the form's fields (a form draws nothing until it loads). */
    private fun openForm() {
        compose.openMore()
        tap("Recurring")
        awaitText("0 active")
        compose.onNodeWithContentDescription("Add rule").performClick()
        awaitText("New rule")
        awaitText("When due")
    }

    private fun chooseAccount(
        label: String,
        name: String,
    ) {
        tapField(label)
        awaitText("Choose account")
        tap(name)
        awaitGone("Choose account")
    }

    /** Picks [date] (a day in the month [monthsAhead] months from the field's date) in the date dialog of [field]. */
    private fun pickDate(
        field: String,
        monthsAhead: Int,
        date: String,
    ) {
        tapField(field)
        awaitText("OK")
        val step = if (monthsAhead > 0) "Change to next month" else "Change to previous month"
        repeat(kotlin.math.abs(monthsAhead)) { compose.onNodeWithContentDescription(step).performClick() }
        compose.onNodeWithText(date).performClick()
        tap("OK")
    }

    private fun chooseFromSheet(
        field: String,
        title: String,
        choice: String,
    ) {
        tapField(field)
        awaitText(title)
        compose.onNode(isSelectable() and hasText(choice)).performClick()
        awaitGone(title)
    }

    private fun seededRent(): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = "Rent",
                    kind = RuleKind.RECURRING,
                    type = TransactionType.EXPENSE,
                    amount = Paise(2_500_000),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, LocalDate.of(2026, 12, 1), null, null),
                    mode = RuleMode.CONFIRM,
                ),
                today,
            )
        }

    /** Opens the Recurring screen, then the form for the rule [id] the way a row's Edit would. */
    private fun openEdit(id: String) {
        compose.openMore()
        tap("Recurring")
        awaitText("1 active")
        compose.runOnUiThread { navController!!.navigate(Routes.recurringEdit(id)) }
        awaitText("When due")
    }

    // --- create

    @Test
    fun `the add button opens the form, and Rent every month from the 5th that asks first is saved and listed`() {
        blocking { world.start() }
        show()
        openForm()
        // Ask me first is the default.
        compose.onNode(isSelectable() and hasText("Ask me first")).assertIsDisplayed()
        compose
            .onNode(isSelectable() and hasText("Ask me first"))
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Selected) shouldBe true

        typeInto("Name", "Rent")
        typeInto("Amount", "25000")
        chooseAccount("Account", "HDFC")
        pickDate("First due on, Dec 8, 2026", monthsAhead = 1, date = "Tuesday, January 5, 2027")
        compose.onNodeWithContentDescription("First due on, Jan 5, 2027").assertIsDisplayed()
        awaitText("Next: Tue, Jan 5")
        has("past date") shouldBe false
        save()

        awaitText("Every month · next Jan 5, 2027 · asks you")
        has("Needs you") shouldBe false
        val rule = storedRules().single()
        rule.name shouldBe "Rent"
        rule.amount shouldBe Paise(2_500_000)
        rule.kind shouldBe RuleKind.RECURRING
        rule.type shouldBe TransactionType.EXPENSE
        rule.accountId shouldBe world.bank.meta.id
        rule.frequency shouldBe Frequency.MONTHLY
        rule.repeatEvery shouldBe 1
        rule.startDate shouldBe LocalDate.of(2027, 1, 5)
        rule.mode shouldBe RuleMode.CONFIRM
        occurrenceCount() shouldBe 0L
        blocking { kit.trailOf("recurring_rule", rule.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE)
    }

    @Test
    fun `choosing Subscription removes the type field and renames the name to Provider, and Repeating restores them`() {
        blocking { world.start() }
        show()
        openForm()
        compose.onNodeWithText("Type").assertIsDisplayed()
        compose.onNodeWithText("Name").assertIsDisplayed()

        tap("Subscription")

        awaitGone("Type")
        has("Name") shouldBe false
        compose.onNodeWithText("Provider").assertIsDisplayed()
        has("Transfer") shouldBe false

        tap("Repeating")

        awaitText("Type")
        compose.onNodeWithText("Name").assertIsDisplayed()
        has("Provider") shouldBe false
    }

    @Test
    fun `a subscription that adds automatically is saved as an expense subscription on today's date`() {
        blocking { world.start() }
        show()
        openForm()
        tap("Subscription")
        awaitText("Provider")
        typeInto("Provider", "Netflix")
        typeInto("Amount", "649")
        chooseAccount("Account", "HDFC")
        tap("Add automatically")
        // The first date is today, so it falls due the moment the rule is saved.
        awaitText("It falls due today and will be added now")
        save()

        awaitText("1 active")
        val rule = storedRules().single()
        rule.kind shouldBe RuleKind.SUBSCRIPTION
        rule.type shouldBe TransactionType.EXPENSE
        rule.mode shouldBe RuleMode.AUTO
        rule.startDate shouldBe today
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `choosing Transfer offers To account and drops Category, and choosing another type drops the destination`() {
        blocking { world.start() }
        show()
        openForm()
        hasFieldLabelled("Category (optional)") shouldBe true
        hasFieldLabelled("To account") shouldBe false

        tap("Transfer")

        awaitFieldLabelled("To account")
        hasFieldLabelled("Category (optional)") shouldBe false
        chooseAccount("To account", "SBI")
        compose.onNodeWithContentDescription("To account, SBI").assertIsDisplayed()

        tap("Expense")

        awaitNoFieldLabelled("To account")
        hasFieldLabelled("Category (optional)") shouldBe true

        tap("Transfer")

        awaitFieldLabelled("To account")
        // The destination was dropped, not kept hidden.
        hasField("To account, SBI") shouldBe false
        hasField("To account") shouldBe true
    }

    @Test
    fun `Every refuses 0, 100 and non-ASCII digits with an inline error and saves nothing`() {
        blocking { world.start() }
        show()
        openForm()
        typeInto("Name", "Rent")
        typeInto("Amount", "25000")
        chooseAccount("Account", "HDFC")

        listOf("0", "100", "٣", "１").forEach { typed ->
            compose.onNodeWithText("Every").performTextReplacement(typed)
            save()
            awaitText("Enter a whole number from 1 to 99")
            storedRules() shouldBe emptyList()
        }
        compose.onNodeWithText("Every").performTextReplacement("2")
        // A typed value clears its own error.
        awaitGone("Enter a whole number from 1 to 99")
    }

    @Test
    fun `Ends is never, on a date or after a number of times, one at a time, and a count of 0 is refused`() {
        blocking { world.start() }
        show()
        openForm()
        typeInto("Name", "Rent")
        typeInto("Amount", "25000")
        chooseAccount("Account", "HDFC")
        hasField("Ends, Never") shouldBe true

        chooseFromSheet("Ends, Never", "When does it end?", "On a date")
        awaitField("Ends on, Dec 8, 2027")
        hasFieldLabelled("Ends on") shouldBe true

        chooseFromSheet("Ends, On a date", "When does it end?", "After a number of times")
        awaitText("Number of times")
        hasFieldLabelled("Ends on") shouldBe false
        typeInto("Number of times", "0")
        save()
        awaitText("Enter a whole number from 1 to 1200")
        storedRules() shouldBe emptyList()

        chooseFromSheet("Ends, After a number of times", "When does it end?", "Never")
        awaitGone("Number of times")
        hasFieldLabelled("Ends on") shouldBe false
    }

    @Test
    fun `a first date two months ago says 2 past dates will wait for you, and saving lists them under Needs you`() {
        blocking { world.start() }
        show()
        openForm()
        typeInto("Name", "Rent")
        typeInto("Amount", "25000")
        chooseAccount("Account", "HDFC")

        pickDate("First due on, Dec 8, 2026", monthsAhead = -2, date = "Tuesday, October 20, 2026")

        awaitText("2 past dates will wait for you")
        awaitText("Next: Sun, Dec 20")
        save()

        awaitText("Needs you")
        compose.onNodeWithText("Due Oct 20").assertIsDisplayed()
        compose.onNodeWithText("Due Nov 20").assertIsDisplayed()
        occurrenceCount() shouldBe 2L
        storedRules().single().startDate shouldBe LocalDate.of(2026, 10, 20)
    }

    // --- edit

    @Test
    fun `editing shows kind, type, repeats and first due as facts, and a new amount is one audited update`() {
        blocking { world.start() }
        val rent = seededRent()
        show()
        openEdit(rent.meta.id.value)

        compose.onNodeWithText("Edit rule").assertIsDisplayed()
        // The create-only fields are facts: no segmented choice and no text field for them, only Name and Amount.
        compose.onNodeWithText("Repeating").assertIsDisplayed()
        compose.onAllNodes(isSelectable() and hasText("Repeating")).fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Expense").assertIsDisplayed()
        compose.onNodeWithText("Every month").assertIsDisplayed()
        compose.onNodeWithText("Dec 1, 2026").assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size shouldBe 2
        compose.onNodeWithText("Rent").assertIsDisplayed()

        compose.onNodeWithText("25,000.00").performTextReplacement("30000")
        save()

        awaitText("−₹30,000.00")
        val stored = storedRules().single()
        stored.amount shouldBe Paise(3_000_000)
        stored.startDate shouldBe LocalDate.of(2026, 12, 1)
        stored.frequency shouldBe Frequency.MONTHLY
        stored.kind shouldBe RuleKind.RECURRING
        blocking { kit.trailOf("recurring_rule", rent.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `a rule id that does not exist closes the form without drawing it`() {
        blocking { world.start() }
        show()
        compose.openMore()
        tap("Recurring")
        awaitText("0 active")

        compose.runOnUiThread { navController!!.navigate(Routes.recurringEdit("no-such-rule")) }

        awaitMain {
            compose.waitForIdle()
            navController!!.currentDestination?.route == Routes.RECURRING
        }
        has("When due") shouldBe false
        has("Edit rule") shouldBe false
    }

    @Test
    fun `Edit rule on a blocked date opens the form, and choosing another account saves it`() {
        blocking { world.start() }
        val netflix =
            blocking {
                kit.recurring.create(
                    RecurringRuleDraft(
                        name = "Netflix",
                        kind = RuleKind.SUBSCRIPTION,
                        type = TransactionType.EXPENSE,
                        amount = Paise(64_900),
                        accountId = world.bank.meta.id,
                        toAccountId = null,
                        categoryId = null,
                        tagIds = emptySet(),
                        schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, LocalDate.of(2026, 12, 1), null, null),
                        mode = RuleMode.AUTO,
                    ),
                    today.minusDays(7),
                )
            }
        blocking { kit.accounts.archive(world.bank.meta.id) }
        blocking { kit.recurringCatchUp.catchUp(today, zone) }
        show()
        compose.openMore()
        tap("Recurring")
        awaitText("Due Dec 1 · Couldn't add automatically")
        compose.onAllNodesWithText("Netflix")[0].performClick()
        awaitText("Edit rule")
        tap("Edit rule")
        awaitText("When due")

        compose.onNodeWithText("Provider").assertIsDisplayed()
        chooseAccount("Account, HDFC", "SBI")
        save()

        awaitMain {
            compose.waitForIdle()
            navController!!.currentDestination?.route == Routes.RECURRING
        }
        storedRules().single().accountId shouldBe world.savings.meta.id
        blocking { kit.trailOf("recurring_rule", netflix.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }
}
