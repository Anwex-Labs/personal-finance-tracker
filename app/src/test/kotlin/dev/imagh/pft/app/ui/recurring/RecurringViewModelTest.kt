package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringOverview
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringRuleRepository
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RecurringTemplateCheck
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateRecord
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * [RecurringViewModel] over real in-memory Room through the production wiring ([RoomTestKit], slice E E4b, plan
 * ED15, ED16): what the screen reads and when (once on creation, the first resume skipped), what confirm and skip
 * write and audit, how each refusal lands, and what a failure logs. The ViewModel runs on the main dispatcher, so
 * tests wait with [awaitMain]. Today is 8 Dec 2026 (zone `Asia/Kolkata`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)

    /** 12:00 IST on [today]; a test moves it to cross midnight. */
    private var now = Instant.parse("2026-12-08T06:30:00Z")
    private val clock = { Clock.fixed(now, zone) }
    private val ruleReads = CountingRules(kit.recurringRuleRepository)
    private val writes = CountingRunner(kit.runner)

    private val overview =
        RecurringOverview(
            kit.runner,
            RecurringStores(ruleReads, kit.occurrenceRepository),
            RecurringTemplateCheck(kit.accountRepository, kit.categoryRepository, kit.tagRepository),
        )

    /** Confirm and skip over a runner that counts its transactions, so a double submit is a number. */
    private val catchUp =
        RecurringCatchUp(
            writes,
            kit.writer,
            RecurringStores(kit.recurringRuleRepository, kit.occurrenceRepository),
            kit.transactions,
            kit.transfers,
            kit.loanLinks,
        )

    @Before
    fun start() {
        blocking { world.start() }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel() =
        RecurringViewModel(overview, catchUp, kit.recurring, kit.categories, kit.runner, clock).also {
            awaitMain { it.state.value.loaded }
        }

    /** Counts how often the lists are read: every read of the lists starts with `allLive`. */
    private class CountingRules(
        private val real: RecurringRuleRepository,
    ) : RecurringRuleRepository by real {
        var reads = 0
            private set

        override suspend fun allLive(): List<RecurringRule> {
            reads++
            return real.allLive()
        }
    }

    /** Counts the transactions it runs: one per confirm or skip that reaches the catch-up. */
    private class CountingRunner(
        private val real: TransactionRunner,
    ) : TransactionRunner {
        var runs = 0
            private set

        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            runs++
            return real.inTransaction(block)
        }
    }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        /** How many entries were written: a refusal adds none. */
        var written = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
            written++
        }
    }

    private fun rule(
        name: String = "Rent",
        mode: RuleMode = RuleMode.CONFIRM,
        start: LocalDate = LocalDate.of(2026, 12, 1),
        kind: RuleKind = RuleKind.RECURRING,
        type: TransactionType = TransactionType.EXPENSE,
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = type,
                    amount = Paise(2_500_000),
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

    private fun catchUpNow() = blocking { kit.recurringCatchUp.catchUp(today, zone) }

    private fun waiting(
        vm: RecurringViewModel,
        name: String = "Rent",
    ): DueItem =
        vm.state.value.lists.needsYou
            .single { it.rule.name == name }

    private fun occurrenceOf(rule: RecurringRule) = blocking { kit.occurrenceRepository.forRule(rule.meta.id).single() }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    private fun openSheet(
        vm: RecurringViewModel,
        item: DueItem,
    ) {
        vm.openSheet(item)
        awaitMain { vm.state.value.sheet != null }
    }

    // --- reading

    @Test
    fun `it reads the three lists and the categories in their core order, once, with today from the clock`() {
        rule("Rent")
        rule("Gym", mode = RuleMode.AUTO, start = LocalDate.of(2026, 12, 20))
        blocking { kit.recurring.pause(rule("Old", start = LocalDate.of(2027, 1, 1)).meta.id, today) }
        catchUpNow()

        val vm = viewModel()

        val state = vm.state.value
        state.lists.needsYou.map { it.rule.name } shouldBe listOf("Rent")
        state.lists.active.map { it.rule.name } shouldBe listOf("Gym", "Rent")
        state.lists.inactive.map { it.rule.name } shouldBe listOf("Old")
        state.today shouldBe today
        state.categories.keys.contains(world.groceries.meta.id) shouldBe true
        ruleReads.reads shouldBe 1
    }

    @Test
    fun `the first resume after creation reads nothing, the second reads once`() {
        val vm = viewModel()
        ruleReads.reads shouldBe 1

        vm.onResume()
        database.awaitSettled()
        ruleReads.reads shouldBe 1

        vm.onResume()
        awaitMain { ruleReads.reads == 2 }
        database.awaitSettled()
        ruleReads.reads shouldBe 2
    }

    @Test
    fun `a reload shows what catch-up wrote meanwhile, and the clock's new day`() {
        val vm = viewModel()
        vm.state.value.lists.needsYou
            .shouldBeEmpty()
        rule("Rent")
        catchUpNow()
        now = Instant.parse("2026-12-09T06:30:00Z")

        vm.reload()
        awaitMain {
            vm.state.value.lists.needsYou
                .isNotEmpty()
        }

        vm.state.value.today shouldBe LocalDate.of(2026, 12, 9)
        waiting(vm).overdue shouldBe true
    }

    // --- the sheet

    @Test
    fun `opening a waiting date fills the sheet from the rule, with the due date as the day`() {
        rule("Rent")
        catchUpNow()
        val vm = viewModel()

        openSheet(vm, waiting(vm))

        val sheet = vm.state.value.sheet!!
        sheet.name shouldBe "Rent"
        sheet.dueDate shouldBe LocalDate.of(2026, 12, 1)
        sheet.occurredOn shouldBe LocalDate.of(2026, 12, 1)
        sheet.amount.text shouldBe "25,000.00"
        sheet.type shouldBe TransactionType.EXPENSE
        sheet.canConfirm shouldBe true
        sheet.working shouldBe false
    }

    @Test
    fun `sheet edits change the amount text untouched and the day, and dismiss closes the sheet`() {
        rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        vm.onSheetChange(SheetChange.Amount("  1,2x "))
        vm.onSheetChange(SheetChange.Day(LocalDate.of(2026, 12, 5)))

        vm.state.value.sheet!!
            .amount.text shouldBe "  1,2x "
        vm.state.value.sheet!!
            .occurredOn shouldBe LocalDate.of(2026, 12, 5)

        vm.dismissSheet()
        vm.state.value.sheet shouldBe null
    }

    @Test
    fun `an automatic date the ledger refused opens with its reasons and no Confirm`() {
        val netflix = rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUpNow()
        val vm = viewModel()
        waiting(vm, "Netflix").blocked shouldBe true

        openSheet(vm, waiting(vm, "Netflix"))

        val sheet = vm.state.value.sheet!!
        sheet.reasons shouldBe setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED))
        sheet.canConfirm shouldBe false
        // Confirm does nothing for it: no write is even attempted.
        vm.confirm()
        database.awaitSettled()
        writes.runs shouldBe 0
        occurrenceOf(netflix).state shouldBe OccurrenceState.PENDING
    }

    // --- confirm

    @Test
    fun `confirm writes a verified transaction for the rule's amount on the due date and closes the sheet`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        vm.confirm()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.lists.needsYou
                    .isEmpty()
        }

        val done = occurrenceOf(rent)
        done.state shouldBe OccurrenceState.CREATED
        val transaction = blocking { kit.transactionRepository.get(done.transactionId!!) }!!
        transaction.state shouldBe TxnState.VERIFIED
        transaction.source shouldBe TxnSource.RECURRING
        transaction.amount shouldBe Paise(2_500_000)
        transaction.title shouldBe "Rent"
        blocking { kit.trailOf("recurring_occurrence", done.meta.id.value) }
            .map { it.action to it.source } shouldBe
            listOf(AuditAction.CREATE to AuditSource.RECURRING, AuditAction.UPDATE to AuditSource.MANUAL)
        logged().shouldBeEmpty()
    }

    @Test
    fun `confirm uses the amount and the day the user changed`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        vm.onSheetChange(SheetChange.Amount("24,310.50"))
        vm.onSheetChange(SheetChange.Day(LocalDate.of(2026, 12, 5)))

        vm.confirm()
        awaitMain { vm.state.value.sheet == null }

        val transaction = blocking { kit.transactionRepository.get(occurrenceOf(rent).transactionId!!) }!!
        transaction.amount shouldBe Paise(2_431_050)
        transaction.occurredAt.atZone(zone).toLocalDate() shouldBe LocalDate.of(2026, 12, 5)
    }

    @Test
    fun `a blank, zero or malformed amount is refused under the field and nothing is written`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        val cases =
            mapOf(
                "" to FieldError.Required,
                "0" to FieldError.InvalidAmount,
                "12abc" to FieldError.InvalidAmount,
            )
        for ((text, error) in cases) {
            vm.onSheetChange(SheetChange.Amount(text))
            vm.confirm()
            vm.state.value.sheet!!
                .amount.error shouldBe error
            vm.state.value.sheet!!
                .amount.text shouldBe text
        }

        database.awaitSettled()
        writes.runs shouldBe 0
        occurrenceOf(rent).state shouldBe OccurrenceState.PENDING
        logged().shouldBeEmpty()
    }

    @Test
    fun `two quick taps on Confirm write once`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        vm.confirm()
        vm.confirm()
        awaitMain { vm.state.value.sheet == null }
        database.awaitSettled()

        writes.runs shouldBe 1
        occurrenceOf(rent).state shouldBe OccurrenceState.CREATED
    }

    @Test
    fun `while a confirm is in flight the sheet cannot be edited or dismissed`() {
        rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        vm.confirm()
        vm.state.value.sheet!!
            .working shouldBe true
        vm.onSheetChange(SheetChange.Amount("1"))
        vm.dismissSheet()

        vm.state.value.sheet!!
            .amount.text shouldBe "25,000.00"
        vm.state.value.sheet!!
            .working shouldBe true
        awaitMain { vm.state.value.sheet == null }
    }

    @Test
    fun `confirming a date that was skipped meanwhile closes the sheet as stale, with no failure and no log`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        blocking { kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 12, 1), today) }

        vm.confirm()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.lists.needsYou
                    .isEmpty()
        }

        vm.state.value.failedAction shouldBe null
        vm.state.value.lists.needsYou
            .shouldBeEmpty()
        occurrenceOf(rent).state shouldBe OccurrenceState.SKIPPED
        logged().shouldBeEmpty()
    }

    @Test
    fun `a rule deleted meanwhile closes the sheet as stale`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        blocking { kit.recurring.delete(rent.meta.id) }

        vm.confirm()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.lists.needsYou
                    .isEmpty()
        }

        vm.state.value.failedAction shouldBe null
        vm.state.value.lists.needsYou
            .shouldBeEmpty()
        logged().shouldBeEmpty()
    }

    @Test
    fun `a reference that became unusable after the sheet opened turns it into the blocked sheet`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        blocking { kit.categories.archive(world.groceries.meta.id) }

        vm.confirm()
        awaitMain {
            vm.state.value.sheet
                ?.canConfirm == false
        }

        val sheet = vm.state.value.sheet!!
        sheet.reasons shouldBe setOf(BlockedReason(TemplateRecord.CATEGORY, ProblemState.ARCHIVED))
        sheet.working shouldBe false
        vm.state.value.failedAction shouldBe null
        occurrenceOf(rent).state shouldBe OccurrenceState.PENDING
        logged().shouldBeEmpty()
    }

    @Test
    fun `an unexpected failure keeps the sheet and what was typed, shows the fixed failure and logs only the enums`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        vm.onSheetChange(SheetChange.Amount("24,310.50"))
        audit.failure = IllegalStateException("secret detail Rent 24310 HDFC")
        ShadowLog.clear()

        vm.confirm()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.CONFIRM
        vm.state.value.sheet!!
            .amount.text shouldBe "24,310.50"
        vm.state.value.sheet!!
            .working shouldBe false
        occurrenceOf(rent).state shouldBe OccurrenceState.PENDING
        logged() shouldBe listOf(LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, EntityAction.CONFIRM).line())
        logged().single() shouldBe "entity_action_failed kind=RECURRING_RULE action=CONFIRM"
        ShadowLog.getLogs().none { "Rent" in it.msg || "secret" in it.msg || "24310" in it.msg } shouldBe true

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }

    // --- skip

    @Test
    fun `skip marks the date skipped, writes no transaction, audits it as the user and closes the sheet`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))

        vm.skip()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.lists.needsYou
                    .isEmpty()
        }

        val done = occurrenceOf(rent)
        done.state shouldBe OccurrenceState.SKIPPED
        done.transactionId shouldBe null
        blocking { kit.trailOf("recurring_occurrence", done.meta.id.value) }
            .map { it.action to it.source } shouldBe
            listOf(AuditAction.CREATE to AuditSource.RECURRING, AuditAction.UPDATE to AuditSource.MANUAL)
        logged().shouldBeEmpty()
    }

    @Test
    fun `skip works on a blocked date, and a failure of skip reports SKIP`() {
        val netflix = rule("Netflix", mode = RuleMode.AUTO)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm, "Netflix"))
        audit.failure = IllegalStateException("boom")
        ShadowLog.clear()

        vm.skip()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.SKIP
        logged().single() shouldBe "entity_action_failed kind=RECURRING_RULE action=SKIP"
        occurrenceOf(netflix).state shouldBe OccurrenceState.PENDING

        audit.failure = null
        vm.failureShown()
        vm.skip()
        awaitMain { vm.state.value.sheet == null }
        occurrenceOf(netflix).state shouldBe OccurrenceState.SKIPPED
    }

    @Test
    fun `skipping a date confirmed meanwhile closes the sheet as stale and leaves the transaction`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = viewModel()
        openSheet(vm, waiting(vm))
        blocking {
            kit.recurringCatchUp.confirm(
                rent.meta.id,
                LocalDate.of(2026, 12, 1),
                ConfirmAdjust(),
                today,
                zone,
            )
        }

        vm.skip()
        awaitMain { vm.state.value.sheet == null }

        vm.state.value.failedAction shouldBe null
        occurrenceOf(rent).state shouldBe OccurrenceState.CREATED
        logged().shouldBeEmpty()
    }

    // --- undoing a delete (the detail deletes, the list offers Undo)

    @Test
    fun `restore brings a deleted rule back into the lists, audited as a restore`() {
        val rent = rule("Rent")
        blocking { kit.recurring.delete(rent.meta.id) }
        val vm = viewModel()
        vm.state.value.lists.active
            .map { it.rule.name }
            .shouldBeEmpty()

        vm.restore(rent.meta.id.value)
        awaitMain {
            vm.state.value.lists.active
                .isNotEmpty()
        }

        vm.state.value.lists.active
            .map { it.rule.name } shouldBe listOf("Rent")
        blocking { kit.trailOf("recurring_rule", rent.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `restoring nothing or an unknown rule writes nothing, shows no failure and logs nothing`() {
        val vm = viewModel()
        val reads = ruleReads.reads
        val written = audit.written

        vm.restore("   ")
        vm.restore("no-such-rule")
        database.awaitSettled()
        awaitMain { true }

        vm.state.value.failedAction shouldBe null
        audit.written shouldBe written
        logged().shouldBeEmpty()
        // The blank one reads nothing; the unknown one reads the lists again (a stale Undo), once.
        ruleReads.reads shouldBe reads + 1
    }

    @Test
    fun `a failed restore leaves the rule deleted, shows the fixed failure and logs the code only`() {
        val rent = rule("Rent")
        blocking { kit.recurring.delete(rent.meta.id) }
        val vm = viewModel()
        audit.failure = IllegalStateException("secret detail Rent 24310 HDFC")
        ShadowLog.clear()

        vm.restore(rent.meta.id.value)
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.RESTORE
        blocking { kit.recurring.get(rent.meta.id) } shouldBe null
        logged() shouldBe listOf("entity_action_failed kind=RECURRING_RULE action=RESTORE")
        ShadowLog.getLogs().none { "Rent" in it.msg || "secret" in it.msg || "24310" in it.msg } shouldBe true
    }
}
