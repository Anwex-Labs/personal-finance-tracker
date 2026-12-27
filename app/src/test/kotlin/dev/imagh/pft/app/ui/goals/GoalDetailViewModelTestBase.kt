package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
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
import java.time.ZoneId

/**
 * The shared world of the goal detail's read and ViewModel tests (slice G5c): real in-memory Room through the
 * production wiring ([RoomTestKit]), an audit log that can be made to fail and a clock a test can move. Today is
 * 22 Dec 2026 (zone `Asia/Kolkata`). Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal abstract class GoalDetailViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailingAudit(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val world = QueryWorld(kit)

    /** What the injected clock says now; a test moves it between reads. */
    protected var now: Instant = Instant.parse("2026-12-22T06:00:00Z")
    protected var zone: ZoneId = RoomTestKit.ZONE
    protected val clock = { Clock.fixed(now, zone) }

    protected val today: LocalDate = LocalDate.of(2026, 12, 22)

    /** The reads' own transactions: one per read of the detail. */
    protected val readRuns = CountingRunner(kit.runner)

    protected val reads =
        GoalDetailReads(
            readRuns,
            kit.goalOverview,
            kit.transactions,
            kit.transfers,
            GoalHistorySource(kit.auditQueries, kit.identity, kit.recordNames),
        ) {
            NameLookups.read(kit.accounts, kit.categories, kit.tags)
        }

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

    /** A goal of ₹1,00,000, amounts in rupees. */
    protected fun goal(
        name: String = "Emergency fund",
        by: LocalDate? = null,
        before: Long = 0,
    ): Goal =
        blocking {
            kit.goals.create(GoalDraft(name, Paise(10_000_000), by, savedBeforeTracking = Paise(before * 100)))
        }

    /** An expense of [rupees] on 5 Nov (or [at]), linked to [goal] through the real service. */
    protected fun contribute(
        goal: Goal,
        rupees: Long = 1_000,
        at: Instant = QueryWorld.ist(2026, 11, 5),
    ): TransactionWithLines =
        blocking {
            world.spend(at, world.item(rupees * 100)).also { link(it.transaction.meta.id, goal) }
        }

    protected suspend fun link(
        id: TransactionId,
        goal: Goal,
    ) {
        kit.goalLinks.link(id, goal.meta.id)
    }

    /** Opens goal [id] (raw, untrusted text) and waits until the first read has finished. */
    protected fun detail(id: String?): GoalDetailViewModel =
        unloadedDetail(id).also { awaitMain { it.state.value.loaded } }

    protected fun detail(goal: Goal) = detail(goal.meta.id.value)

    protected fun unloadedDetail(id: String?) =
        GoalDetailViewModel(id, reads, kit.goals, TransactionUndo(kit.transactions), clock)

    protected fun stored(goal: Goal): Goal? = blocking { kit.goalRepository.get(goal.meta.id) }

    protected fun goalTrail(goal: Goal) = blocking { kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    protected fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }
}
