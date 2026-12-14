package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringService
import dev.imagh.pft.recurring.RuleMode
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
 * One recurring rule's detail and what the user can do to it (slice E E4d, plan ED10, ED11, ED18): pause, resume,
 * cancel and delete the rule, and confirm or skip its next date or a waiting one through the shared confirm sheet.
 *
 * - **The id is untrusted text** (a navigation argument): blank or unknown, or the id of a deleted rule, ends in
 *   [DetailOutcome.NotFound]; the lookup is a bound query, never built from the text. A blank id reads nothing.
 * - **Read on demand, one transaction each.** [RecurringDetailReads.read] runs on construction, after every action and
 *   sheet write, and on a resume ([onResume] skips only the first resume, which the read made on construction already
 *   covers). **The state is always the database's**: an action never patches the state, it writes and reads again, so
 *   a resume shows the dates it recorded as skipped. "Now" and the zone come from [clock], asked once per read and
 *   per action, never `LocalDate.now()`. A read that throws is not caught: it fails loudly.
 * - **One at a time.** Reads, actions and the sheet's writes run one after another (a [Mutex]). [onAction] sets
 *   [RecurringDetailUiState.working] **synchronously** and ignores a call while it is set or once the detail has
 *   ended, so a double tap is one write.
 * - **How a refusal lands.** A [LedgerError] (the rule was deleted or cancelled from elsewhere, so the button is
 *   stale) is not an error: nothing was written, the state is read again and shows the truth, or
 *   [DetailOutcome.NotFound] if the rule is gone. Any other exception writes nothing (each action is one audited
 *   transaction), keeps the state, sets [RecurringDetailUiState.failedAction] (a fixed message, never exception text)
 *   and logs one enum-only `entity_action_failed` event with [EntityKind.RECURRING_RULE]. A cancellation is rethrown.
 * - **Delete** ends the detail with [DetailOutcome.Deleted]; the list offers Undo (see [RecurringViewModel.restore]).
 * - **History.** The audit rows of the rule and of its dates, with the names they point at, are part of the same read
 *   ([RecurringDetailRead.history]), so they refresh with it after every action and sheet write.
 * - **Not logged.** The rule's name, amounts, dates and ids are shown, never logged (CLAUDE.md §3.7).
 *
 * @param ruleId the navigation argument as it arrived: untrusted, null or blank means none.
 * @param reads the one read.
 * @param recurring pause, resume, cancel and delete.
 * @param catchUp confirm and skip, for the sheet.
 * @param clock gives the clock for each read and action: its instant is "now" and its zone is the user's.
 */
internal class RecurringDetailViewModel(
    ruleId: String?,
    private val reads: RecurringDetailReads,
    private val recurring: RecurringService,
    catchUp: RecurringCatchUp,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecurringDetailUiState())
    private val serial = Mutex()

    /** The rule's id, or null for a blank or missing argument. */
    private val id: RecurringRuleId? = ruleId?.takeIf { it.isNotBlank() }?.let(::RecurringRuleId)

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<RecurringDetailUiState> = mutableState.asStateFlow()

    /**
     * The confirm sheet's behaviour (open is [openSheet]): edit, confirm, skip and dismiss go straight to it, and its
     * state is [RecurringDetailUiState.sheet].
     */
    val sheetDriver =
        ConfirmSheetDriver(
            reads.overview,
            catchUp,
            clock,
            viewModelScope,
            serial,
            object : SheetHost {
                override val sheet: ConfirmSheetState? get() = mutableState.value.sheet

                override fun updateSheet(edit: (ConfirmSheetState?) -> ConfirmSheetState?) =
                    mutableState.update { it.copy(sheet = edit(it.sheet)) }

                override fun failed(action: EntityAction) = mutableState.update { it.copy(failedAction = action) }

                override suspend fun refresh() = load()
            },
        )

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
     * Opens the confirm sheet for [date], which must be one the detail offers: the rule's next date or one of its
     * waiting dates. Anything else (a skipped or added date, a date no row mentions) opens nothing.
     */
    fun openSheet(date: LocalDate) {
        val state = mutableState.value
        val detail = state.read?.detail ?: return
        val rule = detail.rule
        val waiting = detail.recent.any { it.dueDate == date && it.state == OccurrenceState.PENDING }
        if (waiting || date == detail.nextDue) {
            // A waiting automatic date is one the ledger refused to add: the sheet reads why before it opens.
            sheetDriver.open(
                DueItem(
                    rule,
                    date,
                    overdue = date < state.today,
                    blocked =
                        waiting && rule.mode == RuleMode.AUTO,
                ),
            )
        }
    }

    /**
     * Pauses, resumes, cancels or deletes the rule. Ignored while another action is in flight, before the first read
     * and once the detail has ended.
     */
    fun onAction(action: DetailAction) {
        val ruleId = id
        val current = mutableState.value
        if (ruleId == null || current.cannotAct) return
        mutableState.update { it.copy(working = true) }
        viewModelScope.launch { serial.withLock { perform(ruleId, action) } }
    }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun perform(
        ruleId: RecurringRuleId,
        action: DetailAction,
    ) {
        val today = LocalDate.now(clock())
        try {
            when (action) {
                DetailAction.Pause -> recurring.pause(ruleId, today)
                DetailAction.Resume -> recurring.resume(ruleId, today)
                DetailAction.Cancel -> recurring.cancel(ruleId, today)
                DetailAction.Delete -> recurring.delete(ruleId)
            }
            if (action == DetailAction.Delete) {
                mutableState.update { it.copy(working = false, outcome = DetailOutcome.Deleted(ruleId)) }
                return
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: LedgerError) {
            // A stale button (the rule was deleted or cancelled elsewhere): nothing was written; read the truth.
        } catch (_: Exception) {
            // Deliberately broad: whatever went wrong, the user can retry, and the write is one transaction so
            // nothing partial exists. The exception is dropped on purpose: logs and screens must not carry its
            // text (SEC-5).
            val failed = action.entityAction()
            SafeLog.event(LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, failed))
            mutableState.update { it.copy(working = false, failedAction = failed) }
            return
        }
        load()
    }

    /** Reads the rule for the clock's day and publishes it (or the not-found outcome) in one update. */
    private suspend fun load() {
        val now = clock()
        val today = LocalDate.now(now)
        val read = id?.let { reads.read(it, today) }
        mutableState.update {
            it.copy(
                loaded = true,
                today = today,
                zone = now.zone,
                read = read,
                working = false,
                outcome = if (read == null) DetailOutcome.NotFound else it.outcome,
            )
        }
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param ruleId the rule as it arrived (untrusted).
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            ruleId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    RecurringDetailViewModel(
                        ruleId,
                        RecurringDetailReads(
                            services.runner,
                            services.recurringOverview,
                            services.recordNames,
                            services.transactions,
                            RecurringHistorySource(services.auditQueries, services.identity, services.recordNames),
                        ),
                        services.recurring,
                        services.recurringCatchUp,
                        clock,
                    )
                }
            }
    }
}

/** An action cannot start now: one is in flight, the first read has not finished, or the detail has ended. */
private val RecurringDetailUiState.cannotAct: Boolean get() = working || read == null || outcome != null

/** The code a failure of this action is logged and worded under. */
private fun DetailAction.entityAction(): EntityAction =
    when (this) {
        DetailAction.Pause -> EntityAction.PAUSE
        DetailAction.Resume -> EntityAction.RESUME
        DetailAction.Cancel -> EntityAction.CANCEL
        DetailAction.Delete -> EntityAction.DELETE
    }
