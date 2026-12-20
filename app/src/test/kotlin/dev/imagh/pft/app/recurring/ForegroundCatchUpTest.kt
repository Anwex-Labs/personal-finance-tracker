package dev.imagh.pft.app.recurring

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringRuleRepository
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The foreground catch-up trigger (slice E E4a, plan ED14) over the real stack: a real in-memory Room database, the
 * production services and a hand-driven [LifecycleRegistry] standing in for the process lifecycle. Zone
 * `Asia/Kolkata`; the clock is a variable so a test can move it past midnight.
 *
 * Claims are made on **rows** (how many occurrences exist, on which dates and in which state), on the `runs`
 * counter and on the log lines. Single-flight is the one claim a row cannot show (a second run would write
 * nothing new), so it is read from the run counter and the number of `recurring_catch_up_ran` lines. The trigger
 * runs on a test-owned scope whose children each test joins, so no run is still in flight when the database closes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForegroundCatchUpTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)

    /** 12:00 IST on [today]; tests move it. */
    private var now = Instant.parse("2026-12-08T06:30:00Z")
    private val clock: () -> Clock = { Clock.fixed(now, zone) }

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)
    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
    private val registry = owner.lifecycle as LifecycleRegistry

    @Before
    fun clearLog() {
        ShadowLog.clear()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        database.closeWhenIdle()
    }

    private fun observe(
        catchUp: RecurringCatchUp = kit.recurringCatchUp,
        identity: dev.imagh.pft.ledger.identity.IdentityService = kit.identity,
    ): ForegroundCatchUp = ForegroundCatchUp(catchUp, identity, scope, clock).also { registry.addObserver(it) }

    private fun start() = registry.handleLifecycleEvent(Lifecycle.Event.ON_START)

    private fun stop() = registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)

    /** Waits for every run the trigger started, so the database is idle before a test reads or closes it. */
    private suspend fun settle() = withTimeout(WAIT_MS) { job.children.toList().joinAll() }

    private suspend fun rule(
        mode: RuleMode = RuleMode.CONFIRM,
        start: LocalDate = today,
    ): RecurringRule =
        kit.recurring.create(
            RecurringRuleDraft(
                name = "Rent",
                kind = RuleKind.RECURRING,
                type = TransactionType.EXPENSE,
                amount = Paise(RENT),
                accountId = world.bank.meta.id,
                toAccountId = null,
                categoryId = world.groceries.meta.id,
                tagIds = emptySet(),
                schedule = RecurrenceSchedule(Frequency.DAILY, 1, start, null, null),
                mode = mode,
            ),
            today,
        )

    private suspend fun occurrencesOf(rule: RecurringRule): List<Pair<LocalDate, OccurrenceState>> =
        kit.occurrenceRepository
            .forRule(rule.meta.id)
            .sortedBy { it.dueDate }
            .map { it.dueDate to it.state }

    /** The catch-up the trigger runs, over the production stores except where a test swaps one. */
    private fun catchUpOver(
        rules: RecurringRuleRepository = kit.recurringRuleRepository,
        occurrences: OccurrenceRepository = kit.occurrenceRepository,
    ) = RecurringCatchUp(
        kit.runner,
        kit.writer,
        RecurringStores(rules, occurrences),
        kit.transactions,
        kit.transfers,
        kit.loanLinks,
    )

    /** The trigger's own log lines (the framework writes others; see the digest). */
    private fun lines(): List<String> =
        ShadowLog
            .getLogs()
            .filter { it.tag == SafeLog.TAG }
            .map { it.msg }
            .filter { it.startsWith("recurring_catch_up") }

    private fun ranLines() = lines().filter { it.startsWith("recurring_catch_up_ran") }

    /** Holds the first read of a rule's occurrences until [release] is completed, so a run is in flight. */
    private class GatedOccurrences(
        private val real: OccurrenceRepository,
        val entered: CompletableDeferred<Unit>,
        val release: CompletableDeferred<Unit>,
    ) : OccurrenceRepository by real {
        override suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence> {
            entered.complete(Unit)
            release.await()
            return real.forRule(ruleId)
        }
    }

    /** Fails reading the live rules once (a failure outside the per-rule boundary), then behaves. */
    private class RulesFailingOnce(
        private val real: RecurringRuleRepository,
        private val failure: () -> Throwable,
    ) : RecurringRuleRepository by real {
        private val armed = AtomicBoolean(true)

        override suspend fun allLive(): List<RecurringRule> {
            if (armed.getAndSet(false)) throw failure()
            return real.allLive()
        }
    }

    /** Fails every read of a rule's occurrences: the per-rule boundary counts it and writes nothing. */
    private class OccurrencesFailing(
        private val real: OccurrenceRepository,
    ) : OccurrenceRepository by real {
        override suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence> = error("read failed")
    }

    @Test
    fun `a start leaves one pending occurrence for a rule due today and a restart leaves still one`() =
        runSuspending {
            world.start()
            val rule = rule()
            observe()

            start()
            settle()
            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)

            stop()
            start()
            settle()
            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)
            ranLines() shouldHaveSize 2
        }

    @Test
    fun `with no identity a start writes nothing, logs nothing and does not throw`() =
        runSuspending {
            world.start()
            val rule = rule()
            // A second, never-set-up database stands for "no identity yet"; the catch-up itself could write.
            val empty = TestDatabase.create()
            try {
                observe(identity = RoomTestKit(empty).identity)

                start()
                settle()

                occurrencesOf(rule).shouldBeEmpty()
                lines().shouldBeEmpty()
            } finally {
                empty.closeWhenIdle()
            }
        }

    @Test
    fun `a second start while a run is in flight does nothing and the run covers every date once`() =
        runSuspending {
            world.start()
            val rule = rule(start = today.minusDays(2))
            val gated = GatedOccurrences(kit.occurrenceRepository, CompletableDeferred(), CompletableDeferred())
            val trigger = observe(catchUp = catchUpOver(occurrences = gated))

            start()
            withTimeout(WAIT_MS) { gated.entered.await() }
            stop()
            start()
            gated.release.complete(Unit)
            settle()

            occurrencesOf(rule) shouldBe
                listOf(
                    today.minusDays(2) to OccurrenceState.PENDING,
                    today.minusDays(1) to OccurrenceState.PENDING,
                    today to OccurrenceState.PENDING,
                )
            ranLines() shouldHaveSize 1
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `a start after a finished run runs again, so the lock is released`() =
        runSuspending {
            world.start()
            rule()
            observe()

            start()
            settle()
            stop()
            start()
            settle()

            ranLines() shouldHaveSize 2
        }

    @Test
    fun `runs ticks once for a run that created a transaction`() =
        runSuspending {
            world.start()
            rule(mode = RuleMode.AUTO)
            val trigger = observe()
            trigger.runs.value shouldBe 0

            start()
            settle()

            ranLines().single() shouldMatch ran(created = 1, pending = 0, blocked = 0, failedRules = 0)
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `an automatic date becomes a transaction at the start of that day in the clock's zone`() =
        runSuspending {
            world.start()
            val rule = rule(mode = RuleMode.AUTO)
            observe()

            start()
            settle()

            val created = kit.occurrenceRepository.forRule(rule.meta.id).single()
            val transaction = kit.transactionRepository.get(created.transactionId!!)!!
            // 8 Dec 00:00 in Asia/Kolkata (UTC+5:30), not 00:00 UTC.
            transaction.occurredAt shouldBe Instant.parse("2026-12-07T18:30:00Z")
        }

    @Test
    fun `runs ticks for a run that only made a waiting date`() =
        runSuspending {
            world.start()
            rule(mode = RuleMode.CONFIRM)
            val trigger = observe()

            start()
            settle()

            ranLines().single() shouldMatch ran(created = 0, pending = 1, blocked = 0, failedRules = 0)
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `runs ticks for a run that only wrote a blocked date`() =
        runSuspending {
            world.start()
            val rule = rule(mode = RuleMode.AUTO)
            kit.accounts.archive(world.bank.meta.id)
            val trigger = observe()

            start()
            settle()

            ranLines().single() shouldMatch ran(created = 0, pending = 0, blocked = 1, failedRules = 0)
            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `runs does not tick for a run that wrote nothing`() =
        runSuspending {
            world.start()
            rule()
            val trigger = observe()
            start()
            settle()
            trigger.runs.value shouldBe 1

            stop()
            start()
            settle()

            ranLines() shouldHaveSize 2
            ranLines().last() shouldMatch ran(created = 0, pending = 0, blocked = 0, failedRules = 0)
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `runs does not tick for a run whose only rule failed, and the failure is counted in the log`() =
        runSuspending {
            world.start()
            val rule = rule()
            val trigger = observe(catchUp = catchUpOver(occurrences = OccurrencesFailing(kit.occurrenceRepository)))

            start()
            settle()

            ranLines().single() shouldMatch ran(created = 0, pending = 0, blocked = 0, failedRules = 1)
            occurrencesOf(rule).shouldBeEmpty()
            trigger.runs.value shouldBe 0
        }

    @Test
    fun `after midnight in the clock's zone a start writes the new day's date`() =
        runSuspending {
            world.start()
            now = Instant.parse("2026-12-08T17:00:00Z") // 22:30 IST on 8 Dec
            val rule = rule()
            observe()
            start()
            settle()
            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)

            now = Instant.parse("2026-12-08T19:00:00Z") // 00:30 IST on 9 Dec, still 8 Dec in UTC
            stop()
            start()
            settle()

            occurrencesOf(rule) shouldBe
                listOf(today to OccurrenceState.PENDING, today.plusDays(1) to OccurrenceState.PENDING)
        }

    @Test
    fun `a failure outside the per-rule boundary is logged without detail, swallowed, and the next start works`() =
        runSuspending {
            world.start()
            val rule = rule()
            val failing = RulesFailingOnce(kit.recurringRuleRepository) { IllegalStateException("secret rule name") }
            val trigger = observe(catchUp = catchUpOver(rules = failing))

            start()
            settle()

            lines() shouldBe listOf("recurring_catch_up_failed")
            occurrencesOf(rule).shouldBeEmpty()
            trigger.runs.value shouldBe 0

            stop()
            start()
            settle()

            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)
            trigger.runs.value shouldBe 1
        }

    @Test
    fun `a cancellation is not a failure, nothing is logged and the next start works`() =
        runSuspending {
            world.start()
            val rule = rule()
            val cancelling = RulesFailingOnce(kit.recurringRuleRepository) { CancellationException() }
            observe(catchUp = catchUpOver(rules = cancelling))

            start()
            settle()

            lines().shouldBeEmpty()
            occurrencesOf(rule).shouldBeEmpty()

            stop()
            start()
            settle()

            occurrencesOf(rule) shouldBe listOf(today to OccurrenceState.PENDING)
        }

    /** The one shape of the success line: fixed keys, digits only, so no id, name, amount or date can be in it. */
    private fun ran(
        created: Int,
        pending: Int,
        blocked: Int,
        failedRules: Int,
    ) = Regex(
        "recurring_catch_up_ran created=$created pending=$pending blocked=$blocked failed_rules=$failedRules ms=\\d+",
    )

    private companion object {
        const val RENT = 1_500_000L
        const val WAIT_MS = 15_000L
    }
}
