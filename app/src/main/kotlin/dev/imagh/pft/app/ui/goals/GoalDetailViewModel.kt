package dev.imagh.pft.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.ledger.goal.GoalService
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/**
 * One goal's detail and what the user can do to it (slice G5c, plan GD12): archive, unarchive and delete the goal,
 * and undo the delete of a transaction opened from here.
 *
 * - **The id is untrusted text** (a navigation argument): blank or unknown, or the id of a deleted goal, ends in
 *   [GoalDetailOutcome.NotFound]; the lookup is a bound query, never built from the text. A blank id reads nothing.
 *   An archived goal has a detail.
 * - **Read on demand, one transaction each.** [GoalDetailReads.read] runs on construction, after every action and
 *   Undo, and on a resume ([onResume] skips only the first resume, which the read made on construction already
 *   covers). **The state is always the database's**: an action never patches the state, it writes and reads again.
 *   "Today" and the zone come from [clock], asked once per read. A read that throws is not caught: it fails loudly.
 * - **One at a time.** Reads and writes run one after another (a [Mutex]). [onAction] sets
 *   [GoalDetailUiState.working] **synchronously** and ignores a call while it is set, before the first read and
 *   once the detail has ended, so a double tap is one write.
 * - **How a refusal lands.** A [LedgerError] (the goal was deleted elsewhere, so the menu is stale) is not an
 *   error: nothing was written, the state is read again and ends in [GoalDetailOutcome.NotFound]. Any other
 *   exception writes nothing (each action is one audited transaction), keeps the state, sets
 *   [GoalDetailUiState.failedAction] (a fixed message, never exception text) and logs one enum-only
 *   `entity_action_failed` event with [EntityKind.GOAL]. A cancellation is rethrown.
 * - **Delete** ends the detail with [GoalDetailOutcome.Deleted]; the Goals list offers Undo
 *   (see [GoalsViewModel.restore]). The outcome is set once and never replaced.
 * - **A transaction deleted from its own detail** pops back here, and this screen offers its Undo ([restore]).
 * - **Not logged.** The goal's name, amounts and date are shown, never logged (CLAUDE.md §3.7).
 *
 * @param goalId the navigation argument as it arrived: untrusted, null or blank means none.
 * @param reads the one read.
 * @param goals archive, unarchive and delete.
 * @param undo restores a deleted transaction.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class GoalDetailViewModel(
    goalId: String?,
    private val reads: GoalDetailReads,
    private val goals: GoalService,
    private val undo: TransactionUndo,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(GoalDetailUiState())
    private val serial = Mutex()

    /** The goal's id, or null for a blank or missing argument. */
    private val id: GoalId? = goalId?.takeIf { it.isNotBlank() }?.let(::GoalId)

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<GoalDetailUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch { serial.withLock { load() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) {
            creationReadCoversResume = false
        } else {
            viewModelScope.launch { serial.withLock { load() } }
        }
    }

    /**
     * Archives, unarchives or deletes the goal. Ignored while another action is in flight, before the first read and
     * once the detail has ended.
     */
    fun onAction(action: GoalAction) {
        val goalId = id
        if (goalId == null || mutableState.value.cannotAct) return
        mutableState.update { it.copy(working = true) }
        viewModelScope.launch { serial.withLock { perform(goalId, action) } }
    }

    /**
     * Brings the transaction [id] back (the Undo that the transaction detail's delete offered) and reads again.
     * [id] is untrusted text. If core refuses or the write fails, [GoalDetailUiState.notice] says so and nothing
     * else changes; the id is never logged.
     */
    fun restore(id: String) {
        viewModelScope.launch {
            serial.withLock {
                val notice = undo.restore(id)
                mutableState.update { it.copy(notice = notice) }
                load()
            }
        }
    }

    /** The screen showed the Undo notice. */
    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun perform(
        goalId: GoalId,
        action: GoalAction,
    ) {
        try {
            when (action) {
                GoalAction.Archive -> goals.archive(goalId)
                GoalAction.Unarchive -> goals.unarchive(goalId)
                GoalAction.Delete -> goals.delete(goalId)
            }
            if (action == GoalAction.Delete) {
                mutableState.update { it.copy(working = false, outcome = GoalDetailOutcome.Deleted(goalId)) }
                return
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: LedgerError) {
            // A stale menu (the goal was deleted elsewhere): nothing was written; read the truth.
        } catch (_: Exception) {
            // Deliberately broad: whatever went wrong, the user can retry, and the write is one transaction so
            // nothing partial exists. The exception is dropped on purpose: logs and screens must not carry its
            // text (SEC-5).
            val failed = action.entityAction()
            SafeLog.event(LogEvent.EntityActionFailed(EntityKind.GOAL, failed))
            mutableState.update { it.copy(working = false, failedAction = failed) }
            return
        }
        load()
    }

    /** Reads the goal for the clock's day and publishes it (or the not-found outcome) in one update. */
    private suspend fun load() {
        val now = clock()
        val today = LocalDate.now(now)
        val read = id?.let { reads.read(it, today) }
        mutableState.update {
            it.copy(
                loaded = true,
                zone = now.zone,
                today = today,
                read = read,
                working = false,
                outcome = it.outcome ?: GoalDetailOutcome.NotFound.takeIf { read == null },
            )
        }
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param goalId the goal as it arrived (untrusted).
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            goalId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    GoalDetailViewModel(
                        goalId,
                        GoalDetailReads(
                            services.runner,
                            services.goalOverview,
                            services.transactions,
                            services.transfers,
                            GoalHistorySource(services.auditQueries, services.identity, services.recordNames),
                        ) { NameLookups.read(services.accounts, services.categories, services.tags) },
                        services.goals,
                        TransactionUndo(services.transactions),
                        clock,
                    )
                }
            }
    }
}

/** An action cannot start now: one is in flight, the first read has not finished, or the detail has ended. */
private val GoalDetailUiState.cannotAct: Boolean get() = working || read == null || outcome != null

/** The code a failure of this action is logged and worded under. */
private fun GoalAction.entityAction(): EntityAction =
    when (this) {
        GoalAction.Archive -> EntityAction.ARCHIVE
        GoalAction.Unarchive -> EntityAction.UNARCHIVE
        GoalAction.Delete -> EntityAction.DELETE
    }
