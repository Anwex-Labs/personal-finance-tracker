package dev.imagh.pft.app.recurring

import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.recurring.CatchUpResult
import dev.imagh.pft.recurring.RecurringCatchUp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CancellationException
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration

/**
 * The foreground trigger of recurring catch-up (slice E, plan ED14; slice H, plan HD5): each time the app is in the
 * foreground **and unlocked** it writes the dates rules have fallen due on, so a rule's reminder or automatic
 * transaction is there when the user opens the app. It is the **only background writer** of the app so far, which is
 * why it is small and guarded.
 *
 * [start] is called by the app lock (`AppLock`, built by `AppContainer`) once the database is open: after a successful
 * unlock, and at each return to the foreground that stays unlocked. It observes no lifecycle itself, so nothing is
 * written while the app is locked. Nothing here knows about screens; they collect [runs] and reload when it ticks
 * (core has no `Flow`).
 *
 * - **Not before setup:** with no identity (first run not finished) a start does nothing; there is nobody to
 *   attribute a transaction to.
 * - **Single-flight:** a start while a run is in flight does nothing and does not queue; that run already
 *   covers today. Two runs could not duplicate a date (the `(rule_id, due_date)` index is unique and core retries
 *   a lost date next time), but they would be wasted work and a second tick.
 * - **Never crashes the app:** a failure outside core's per-rule boundary is logged as a fixed event and
 *   swallowed; a cancellation and an `Error` always propagate.
 * - **Never logs content:** the log lines carry counts and a duration only (SEC-5).
 *
 * @param catchUp the core catch-up (the one the services own); it reads today and the zone from [clock].
 * @param identity tells whether first-run setup has finished.
 * @param scope where a run executes: the container's scope, which is IO and never cancelled, so a run belongs to the
 *   process and not to a screen. A test passes a scope it joins before closing the database.
 * @param clock the clock to read today and the zone from, the same provider the navigation host defaults to; a
 *   function so a test can move it past midnight between starts.
 * @param timeSource what a run's duration is measured with; a test passes one it moves itself.
 */
class ForegroundCatchUp(
    private val catchUp: RecurringCatchUp,
    private val identity: IdentityService,
    private val scope: CoroutineScope,
    private val clock: () -> Clock = { Clock.systemDefaultZone() },
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val inFlight = Mutex()
    private val ticks = MutableStateFlow(0)
    private val latest = MutableStateFlow<CatchUpRun?>(null)

    /**
     * How many runs have written something (a transaction, a waiting date or a blocked date) since the process
     * started; it starts at 0. Collect it to reload a list when a run changed the data. A run that wrote nothing
     * (every date already had a row, or only failed) does not tick it.
     */
    val runs: StateFlow<Int> = ticks.asStateFlow()

    /**
     * How the latest run since the process started ended, for the diagnostics screen; null until one has run. It is
     * set after every run, a failed one included. A start before setup, one dropped because a run was in flight and a
     * cancelled run are not runs that ended, so they leave it as it was. Held in memory only.
     */
    val lastRun: StateFlow<CatchUpRun?> = latest.asStateFlow()

    /**
     * Starts a run on [scope] unless one is in flight (then it does nothing at all). Does not block the caller. The
     * mutex is taken here, before the launch, so two starts back to back cannot both pass it.
     */
    fun start() {
        if (!inFlight.tryLock()) return
        scope.launch {
            try {
                run()
            } finally {
                inFlight.unlock()
            }
        }
    }

    private suspend fun run() {
        var started = timeSource.markNow()
        try {
            if (identity.currentIdentity() == null) return
            val now = clock()
            // A run that gets this far is timed over the catch-up alone; one that failed sooner, from its start.
            started = timeSource.markNow()
            val result = catchUp.catchUp(LocalDate.now(now), now.zone)
            val took = started.elapsedNow().toJavaDuration()
            SafeLog.event(result.toEvent(took))
            latest.value = result.toRun(now.instant(), took)
            if (result.wroteAnything()) ticks.update { it + 1 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Any other failure outside core's per-rule boundary: a fixed line (no message, no class), no retry
            // loop; the next start tries again. An Error is not an Exception, so it still propagates.
            SafeLog.event(LogEvent.RecurringCatchUpFailed)
            val took = started.elapsedNow().toJavaDuration()
            latest.value = CatchUpRun(timeOfFailure(), 0, 0, 0, 0, took, failed = true)
        }
    }

    /**
     * When a run failed, or null when the clock cannot say: the clock may be what failed, and nothing may be thrown
     * out of the failure's own handling (the container's scope has no handler, so that would crash the app).
     */
    private fun timeOfFailure(): Instant? =
        try {
            clock().instant()
        } catch (_: Exception) {
            null
        }

    private fun CatchUpResult.toRun(
        at: Instant,
        took: java.time.Duration,
    ) = CatchUpRun(at, created, pending, blocked, failedRules, took)

    private fun CatchUpResult.wroteAnything() = created + pending + blocked > 0

    private fun CatchUpResult.toEvent(took: java.time.Duration) =
        LogEvent.RecurringCatchUpRan(created, pending, blocked, failedRules, took)
}
