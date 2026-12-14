package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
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
 * What saving a **new** rule does about the dates that have already fallen due (slice E E4c, plan data flow "Create a
 * rule"): the form runs the catch-up once after the save, so the user sees the waiting dates at once, and reports
 * the rule saved only after that. A date still ahead is never written, and an edit runs no catch-up. Real in-memory
 * Room; today is 8 Dec 2026.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringEditCatchUpTest {
    private val database = TestDatabase.create()
    private val audit = FailsAfter(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Instant.parse("2026-12-08T06:30:00Z")

    @Before
    fun start() {
        blocking { world.start() }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until [allowed] appends have been made; then every append throws, and Room rolls it back. */
    private class FailsAfter(
        private val real: AuditLog,
    ) : AuditLog {
        var allowed: Int? = null

        override suspend fun append(entry: AuditEntry) {
            val left = allowed
            if (left != null) {
                if (left == 0) error("boom")
                allowed = left - 1
            }
            real.append(entry)
        }
    }

    private fun form(rawId: String? = null): RecurringEditViewModel =
        RecurringEditViewModel(
            kit.recurring,
            kit.recurringOverview,
            RecurringEditLookups(kit.accounts, kit.categories, kit.tags),
            { Clock.fixed(now, RoomTestKit.ZONE) },
            rawId,
            kit.recurringCatchUp,
        ).also { awaitMain { it.state.value.loaded } }

    private fun RecurringEditViewModel.fillAndSave(start: LocalDate) {
        onChange(RecurringEditChange.Name("Rent"))
        onChange(RecurringEditChange.Amount("25,000"))
        onChange(RecurringEditChange.Account(world.bank.meta.id))
        onChange(RecurringEditChange.Starts(start))
        submit()
        awaitMain { state.value.saved || state.value.saveFailed }
    }

    private fun rule(): RecurringRule = blocking { kit.recurringRuleRepository.allLive() }.single()

    private fun occurrences() = blocking { kit.occurrenceRepository.forRule(rule().meta.id) }

    @Test
    fun `a new rule whose first date has passed has its waiting dates written before the form reports saved`() {
        val vm = form()

        vm.fillAndSave(LocalDate.of(2026, 10, 20))

        vm.state.value.saved shouldBe true
        occurrences().map { it.dueDate to it.state }.sortedBy { it.first } shouldBe
            listOf(
                LocalDate.of(2026, 10, 20) to OccurrenceState.PENDING,
                LocalDate.of(2026, 11, 20) to OccurrenceState.PENDING,
            )
    }

    @Test
    fun `a rule that starts today has today's date written`() {
        val vm = form()

        vm.fillAndSave(today)

        occurrences().map { it.dueDate } shouldBe listOf(today)
    }

    @Test
    fun `a rule that starts tomorrow writes no date`() {
        val vm = form()

        vm.fillAndSave(today.plusDays(1))

        vm.state.value.saved shouldBe true
        occurrences() shouldBe emptyList()
    }

    @Test
    fun `an edit never runs the catch-up`() {
        val seeded =
            blocking {
                kit.recurring.create(
                    RecurringRuleDraft(
                        name = "Rent",
                        kind = RuleKind.RECURRING,
                        type = TransactionType.EXPENSE,
                        amount = Paise(2_500_000),
                        accountId = world.bank.meta.id,
                        toAccountId = null,
                        categoryId = null,
                        tagIds = emptySet(),
                        schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, LocalDate.of(2026, 12, 1), null, null),
                        mode = RuleMode.CONFIRM,
                    ),
                    today,
                )
            }
        val vm = form(seeded.meta.id.value)

        vm.onChange(RecurringEditChange.Amount("26,000"))
        vm.submit()
        awaitMain { vm.state.value.saved }

        rule().amount shouldBe Paise(2_600_000)
        occurrences() shouldBe emptyList()
    }

    @Test
    fun `dates that could not be written do not undo the saved rule, and nothing is logged`() {
        val vm = form()
        // The rule's own create is the one append that succeeds; every date the catch-up then writes is rolled back.
        audit.allowed = 1

        vm.fillAndSave(LocalDate.of(2026, 10, 20))

        vm.state.value.saved shouldBe true
        vm.state.value.saveFailed shouldBe false
        rule().name shouldBe "Rent"
        occurrences() shouldBe emptyList()
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG } shouldBe emptyList()
    }
}
