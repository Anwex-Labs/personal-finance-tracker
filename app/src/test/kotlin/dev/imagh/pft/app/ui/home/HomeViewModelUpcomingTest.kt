package dev.imagh.pft.app.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.recurring.SheetChange
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate

/**
 * Home's Upcoming section in [HomeViewModel] against a real Room database (slice E E4f, plan ED13 to ED15): which
 * rows it reads (waiting dates first, at most three, the total beside them), that the whole of Home is still one
 * transaction, that it reads again when the foreground catch-up's run counter ticks (and not for the value the
 * counter already had), and that the confirm sheet opened on a row writes through core and refreshes Home. "Now" is
 * 2026-12-08 10:00 in `Asia/Kolkata`; rules are seeded and caught up through the services (nothing is attached to
 * the lifecycle, so no background writer exists unless a test ticks the counter itself).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeViewModelUpcomingTest {
    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val failingAudit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val services = AppServices(database, EpochMillis.clock(), failingAudit)
    private val store = ViewModelStore()
    private val runs = MutableStateFlow(0)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Clock.fixed(ist(2026, 12, 8, 10), RoomTestKit.ZONE)

    /** How many times the ViewModel asked for the clock: once per read, as the first thing a read does. */
    private var clockAsked = 0
    private val clock: () -> Clock = {
        clockAsked++
        now
    }

    @After
    fun tearDown() {
        store.clear()
        database.closeWhenIdle()
    }

    private fun viewModel(): HomeViewModel =
        ViewModelProvider(store, HomeViewModel.factory(services, clock, runs))[HomeViewModel::class.java]

    private fun loadedViewModel(): HomeViewModel = viewModel().also { vm -> awaitMain { vm.state.value.loaded } }

    private fun rule(
        name: String,
        start: LocalDate,
        mode: RuleMode = RuleMode.CONFIRM,
        rupees: Long = 1_000,
    ): RecurringRule =
        runBlocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = RuleKind.RECURRING,
                    type = TransactionType.EXPENSE,
                    amount = Paise(rupees * 100),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null),
                    mode = mode,
                ),
                today,
            )
        }

    private fun catchUp() = runBlocking { kit.recurringCatchUp.catchUp(today, RoomTestKit.ZONE) }

    private fun HomeViewModel.rows(): List<String> =
        state.value.upcoming.items
            .map { it.rule.name }

    private fun HomeViewModel.recentTitles(): List<String?> =
        state.value.recent.flatMap { day -> day.entries.map { (it as LedgerEntry.Single).transaction.title } }

    private fun HomeViewModel.item(name: String): DueItem =
        state.value.upcoming.items
            .single { it.rule.name == name }

    // --- what the section reads

    @Test
    fun `with nothing waiting and nothing due within a week there is no section`() {
        runBlocking { world.start() }
        rule("Insurance", LocalDate.of(2026, 12, 16))

        val state = loadedViewModel().state.value

        state.upcoming.shown shouldBe false
        state.upcoming.items shouldBe emptyList()
        state.upcoming.total shouldBe 0
    }

    @Test
    fun `an overdue rent and a Netflix due in three days are two rows, rent first`() {
        runBlocking { world.start() }
        rule("Netflix", LocalDate.of(2026, 12, 11), rupees = 649)
        rule("Rent", LocalDate.of(2026, 12, 1), rupees = 25_000)
        catchUp()

        val vm = loadedViewModel()

        vm.rows() shouldContainExactly listOf("Rent", "Netflix")
        vm.item("Rent").overdue shouldBe true
        vm.item("Netflix").dueDate shouldBe LocalDate.of(2026, 12, 11)
        vm.state.value.upcoming.total shouldBe 2
        vm.state.value.upcoming.shown shouldBe true
    }

    @Test
    fun `four waiting dates are three rows with a total of four`() {
        runBlocking { world.start() }
        listOf("A", "B", "C", "D").forEach { rule(it, LocalDate.of(2026, 12, 1)) }
        catchUp()

        val vm = loadedViewModel()

        vm.rows() shouldContainExactly listOf("A", "B", "C")
        vm.state.value.upcoming.total shouldBe 4
    }

    @Test
    fun `dates due soon fill only the rows the waiting ones leave, and the total counts both`() {
        runBlocking { world.start() }
        rule("Rent", LocalDate.of(2026, 12, 1))
        rule("Water", LocalDate.of(2026, 12, 2))
        rule("Gym", LocalDate.of(2026, 12, 9))
        rule("Phone", LocalDate.of(2026, 12, 10))
        rule("Cable", LocalDate.of(2026, 12, 11))
        catchUp()

        val vm = loadedViewModel()

        vm.rows() shouldContainExactly listOf("Rent", "Water", "Gym")
        vm.state.value.upcoming.total shouldBe 5
    }

    // --- one transaction

    @Test
    fun `the whole read, the upcoming rows included, is one transaction`() {
        runBlocking { world.start() }
        rule("Rent", LocalDate.of(2026, 12, 1))
        catchUp()
        val counting = CountingRunner(services.runner)

        val vm =
            HomeViewModel(
                services.identity,
                HomeReads(
                    services.transactionQueries,
                    services.budgetProgress,
                    services.settings,
                    services.recurringOverview,
                    services.recurringCatchUp,
                ),
                { NameLookups.read(services.accounts, services.categories, services.tags) },
                counting,
                TransactionUndo(services.transactions),
                clock,
            )
        awaitMain { vm.state.value.loaded }

        counting.calls shouldBe 1
        vm.rows() shouldContainExactly listOf("Rent")
    }

    // --- the run counter

    @Test
    fun `the creation read covers the counter's current value, and each tick after it reads once more`() {
        runBlocking { world.start() }
        runs.value = 4
        val vm = loadedViewModel()
        database.awaitSettled()
        clockAsked shouldBe 1

        rule("Rent", LocalDate.of(2026, 12, 1))
        catchUp()
        runs.value = 5
        awaitMain { vm.rows() == listOf("Rent") }
        database.awaitSettled()

        clockAsked shouldBe 2
    }

    @Test
    fun `a tick while the confirm sheet is open reads again and leaves the sheet as it was`() {
        runBlocking { world.start() }
        rule("Rent", LocalDate.of(2026, 12, 1))
        catchUp()
        val vm = loadedViewModel()
        vm.sheetDriver.open(vm.item("Rent"))
        awaitMain { vm.state.value.sheet != null }
        vm.sheetDriver.change(SheetChange.Amount("1200"))
        rule("Gym", LocalDate.of(2026, 12, 9))

        runs.value = 1
        awaitMain { vm.rows() == listOf("Rent", "Gym") }

        vm.state.value.sheet!!
            .amount.text shouldBe "1200"
    }

    // --- the confirm sheet on a row

    @Test
    fun `Confirm on an overdue row removes it and Recent shows the transaction`() {
        runBlocking { world.start() }
        rule("Rent", LocalDate.of(2026, 12, 1), rupees = 25_000)
        catchUp()
        val vm = loadedViewModel()
        vm.recentTitles() shouldBe emptyList()

        vm.sheetDriver.open(vm.item("Rent"))
        awaitMain { vm.state.value.sheet != null }
        vm.state.value.sheet!!
            .amount.text shouldBe "25,000.00"
        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.sheet == null && vm.rows().isEmpty() }

        vm.recentTitles() shouldBe listOf("Rent")
        vm.state.value.upcoming.shown shouldBe false
    }

    @Test
    fun `Skip removes the row and creates no transaction`() {
        runBlocking { world.start() }
        val rent = rule("Rent", LocalDate.of(2026, 12, 1))
        catchUp()
        val vm = loadedViewModel()

        vm.sheetDriver.open(vm.item("Rent"))
        awaitMain { vm.state.value.sheet != null }
        vm.sheetDriver.skip()
        awaitMain { vm.state.value.sheet == null && vm.rows().isEmpty() }

        vm.recentTitles() shouldBe emptyList()
        runBlocking {
            kit.occurrenceRepository
                .forRule(rent.meta.id)
                .single()
                .state
        } shouldBe OccurrenceState.SKIPPED
    }

    @Test
    fun `a date not yet due can be confirmed early from its row`() {
        runBlocking { world.start() }
        rule("Netflix", LocalDate.of(2026, 12, 11), rupees = 649)
        val vm = loadedViewModel()
        vm.rows() shouldContainExactly listOf("Netflix")

        vm.sheetDriver.open(vm.item("Netflix"))
        awaitMain { vm.state.value.sheet != null }
        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.sheet == null && vm.rows().isEmpty() }

        vm.recentTitles() shouldBe listOf("Netflix")
    }

    @Test
    fun `a failed Confirm keeps the sheet and says which action failed until it is shown, through a read`() {
        runBlocking { world.start() }
        val rent = rule("Rent", LocalDate.of(2026, 12, 1))
        catchUp()
        val vm = loadedViewModel()
        vm.sheetDriver.open(vm.item("Rent"))
        awaitMain { vm.state.value.sheet != null }
        failingAudit.failure = IllegalStateException("disk")

        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.CONFIRM
        vm.state.value.sheet!!
            .working shouldBe false
        vm.rows() shouldContainExactly listOf("Rent")
        runBlocking {
            kit.occurrenceRepository
                .forRule(rent.meta.id)
                .single()
                .state
        } shouldBe OccurrenceState.PENDING

        // A read (the counter ticks) neither closes the sheet nor drops the message that was not shown yet.
        val asked = clockAsked
        runs.value = 1
        awaitMain { clockAsked > asked }
        database.awaitSettled()
        vm.state.value.failedAction shouldBe EntityAction.CONFIRM
        vm.state.value.sheet!!
            .working shouldBe false

        vm.failureShown()

        vm.state.value.failedAction shouldBe null
    }

    /** Counts how often something asks for a transaction, so "one read" is a number. */
    private class CountingRunner(
        private val real: TransactionRunner,
    ) : TransactionRunner {
        var calls = 0
            private set

        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            calls++
            return real.inTransaction(block)
        }
    }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }
}
