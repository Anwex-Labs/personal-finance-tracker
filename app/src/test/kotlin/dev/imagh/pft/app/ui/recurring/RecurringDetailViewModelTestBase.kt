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
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The shared world of the rule detail's ViewModel tests (slice E E4d): real in-memory Room through the production
 * wiring ([RoomTestKit]), an audit log that can be made to fail, a runner that counts the reads' transactions, and a
 * clock a test can move. Today is 8 Dec 2026 (zone `Asia/Kolkata`). Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal abstract class RecurringDetailViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val world = QueryWorld(kit)
    protected val zone = RoomTestKit.ZONE
    protected val today: LocalDate = LocalDate.of(2026, 12, 8)

    /** 12:00 IST on [today]; a test moves it to cross days and months. */
    protected var now: Instant = Instant.parse("2026-12-08T06:30:00Z")
    protected val clock = { Clock.fixed(now, zone) }

    /** The reads' own transactions: one per read of the detail. */
    protected val readRuns = CountingRunner(kit.runner)

    protected val reads =
        RecurringDetailReads(
            readRuns,
            kit.recurringOverview,
            kit.recordNames,
            kit.transactions,
            RecurringHistorySource(kit.auditQueries, kit.identity, kit.recordNames),
        )

    @Before
    fun start() {
        blocking { world.start() }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    protected fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** Counts the transactions it runs. */
    protected class CountingRunner(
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
    protected class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        /** How many entries were written (all of them, whatever they are about): a refusal adds none. */
        var written = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
            written++
        }
    }

    /** A monthly rule from [start] (1 Dec 2026 unless said), through the real service. */
    protected fun rule(
        name: String = "Rent",
        mode: RuleMode = RuleMode.CONFIRM,
        start: LocalDate = LocalDate.of(2026, 12, 1),
        kind: RuleKind = RuleKind.RECURRING,
        type: TransactionType = TransactionType.EXPENSE,
        tags: Set<TagId> = emptySet(),
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = type,
                    amount = Paise(2_500_000),
                    accountId = world.bank.meta.id,
                    toAccountId = if (type == TransactionType.TRANSFER) world.savings.meta.id else null,
                    categoryId = if (type == TransactionType.TRANSFER) null else world.groceries.meta.id,
                    tagIds = tags,
                    schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null),
                    mode = mode,
                ),
                today,
            )
        }

    /** Runs the catch-up for the clock's day, as the foreground trigger would. */
    protected fun catchUpNow() = blocking { kit.recurringCatchUp.catchUp(LocalDate.now(clock()), zone) }

    /** Moves the clock to noon IST on [date]. */
    protected fun moveTo(date: LocalDate) {
        now = date.atTime(12, 0).atZone(zone).toInstant()
    }

    /** Opens rule [id] (raw, untrusted text) and waits until the first read has finished. */
    protected fun detail(id: String?): RecurringDetailViewModel =
        RecurringDetailViewModel(id, reads, kit.recurring, kit.recurringCatchUp, clock).also {
            awaitMain { it.state.value.loaded }
        }

    protected fun detail(rule: RecurringRule) = detail(rule.meta.id.value)

    protected fun trail(id: RecurringRuleId) = blocking { kit.trailOf("recurring_rule", id.value) }.map { it.action }

    protected fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }
}
