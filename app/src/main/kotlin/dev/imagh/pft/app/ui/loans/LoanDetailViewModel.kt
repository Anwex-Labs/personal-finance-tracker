package dev.imagh.pft.app.ui.loans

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
import dev.imagh.pft.app.ui.recurring.ConfirmSheetDriver
import dev.imagh.pft.app.ui.recurring.ConfirmSheetState
import dev.imagh.pft.app.ui.recurring.SheetHost
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.loan.LoanScheduleService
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
 * One loan's detail and what the user can do to it (slice F6c, plan FD8, FD11, FD13): close, reopen and delete the
 * loan, and confirm early or skip its next EMI through the confirm sheet the Recurring screens share
 * ([ConfirmSheetDriver], reused as it is).
 *
 * - **The id is untrusted text** (a navigation argument): blank or unknown, or the id of a deleted loan, ends in
 *   [LoanDetailOutcome.NotFound]; the lookup is a bound query, never built from the text. A blank id reads nothing.
 * - **Read on demand, one transaction each.** [LoanDetailReads.read] runs on construction, after every action and
 *   sheet write, and on a resume ([onResume] skips only the first resume, which the read made on construction
 *   already covers). **The state is always the database's**: an action never patches the state, it writes and reads
 *   again, so the EMIs list, the meter and the next date follow a confirm. "Now" and the zone come from [clock],
 *   asked once per read and per action, never `LocalDate.now()`. A read that throws is not caught: it fails loudly.
 * - **Lifecycle goes through `LoanScheduleService`**, never `LoanService`: close cancels the schedule, reopen resumes
 *   it, delete tombstones both (FD3).
 * - **One at a time.** Reads, actions and the sheet's writes run one after another (a [Mutex]). [onAction] sets
 *   [LoanDetailUiState.working] **synchronously** and ignores a call while it is set or once the detail has ended,
 *   so a double tap is one write.
 * - **The next EMI.** [openSheet] opens the sheet only for the schedule's next date (the Needs you list owns the
 *   waiting ones). A confirm on a loan that was deleted behind the open sheet finds the schedule deleted with it, so
 *   the sheet closes and the read ends in not found. A confirm refused with a link error while the schedule is still
 *   live (a loan deleted without its schedule: unreachable through the app) keeps the sheet and shows the sheet's
 *   fixed failure message.
 * - **How a refusal lands.** A [LedgerError] (the loan was deleted elsewhere, so the button is stale) is not an
 *   error: nothing was written, the state is read again and shows the truth, or [LoanDetailOutcome.NotFound] if the
 *   loan is gone. Any other exception writes nothing (each action is one audited transaction), keeps the state, sets
 *   [LoanDetailUiState.failedAction] (a fixed message, never exception text) and logs one enum-only
 *   `entity_action_failed` event with [EntityKind.LOAN]. A cancellation is rethrown.
 * - **Delete** ends the detail with [LoanDetailOutcome.Deleted]; the Loans list offers Undo
 *   (see [LoansViewModel.restore]).
 * - **Not logged.** The loan's name, lender, amounts and dates are shown, never logged (CLAUDE.md §3.7).
 *
 * @param loanId the navigation argument as it arrived: untrusted, null or blank means none.
 * @param reads the one read.
 * @param schedules close, reopen and delete.
 * @param catchUp confirm and skip, for the sheet.
 * @param clock gives the clock for each read and action: its instant is "now" and its zone is the user's.
 */
internal class LoanDetailViewModel(
    loanId: String?,
    private val reads: LoanDetailReads,
    private val schedules: LoanScheduleService,
    catchUp: RecurringCatchUp,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LoanDetailUiState())
    private val serial = Mutex()

    /** The loan's id, or null for a blank or missing argument. */
    private val id: LoanId? = loanId?.takeIf { it.isNotBlank() }?.let(::LoanId)

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<LoanDetailUiState> = mutableState.asStateFlow()

    /**
     * The confirm sheet's behaviour (open is [openSheet]): edit, confirm, skip and dismiss go straight to it, and its
     * state is [LoanDetailUiState.sheet].
     */
    val sheetDriver =
        ConfirmSheetDriver(
            reads.recurring,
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
     * Opens the confirm sheet for [date], which must be the schedule's next EMI ([LoanDetailModel.next]). Anything
     * else (a date that is not next, or a loan with no schedule) opens nothing.
     */
    fun openSheet(date: LocalDate) {
        val state = mutableState.value
        val schedule = state.read?.schedule ?: return
        if (date == schedule.nextDue) {
            sheetDriver.open(DueItem(schedule.rule, date, overdue = date < state.today, blocked = false))
        }
    }

    /**
     * Closes, reopens or deletes the loan. Ignored while another action is in flight, before the first read and once
     * the detail has ended.
     */
    fun onAction(action: LoanAction) {
        val loanId = id
        if (loanId == null || mutableState.value.cannotAct) return
        mutableState.update { it.copy(working = true) }
        viewModelScope.launch { serial.withLock { perform(loanId, action) } }
    }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun perform(
        loanId: LoanId,
        action: LoanAction,
    ) {
        val today = LocalDate.now(clock())
        try {
            when (action) {
                LoanAction.Close -> schedules.close(loanId, today)
                LoanAction.Reopen -> schedules.reopen(loanId, today)
                LoanAction.Delete -> schedules.delete(loanId)
            }
            if (action == LoanAction.Delete) {
                mutableState.update { it.copy(working = false, outcome = LoanDetailOutcome.Deleted(loanId)) }
                return
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: LedgerError) {
            // A stale button (the loan was deleted elsewhere): nothing was written; read the truth.
        } catch (_: Exception) {
            // Deliberately broad: whatever went wrong, the user can retry, and the write is one transaction so
            // nothing partial exists. The exception is dropped on purpose: logs and screens must not carry its
            // text (SEC-5).
            val failed = action.entityAction()
            SafeLog.event(LogEvent.EntityActionFailed(EntityKind.LOAN, failed))
            mutableState.update { it.copy(working = false, failedAction = failed) }
            return
        }
        load()
    }

    /** Reads the loan for the clock's day and publishes it (or the not-found outcome) in one update. */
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
                outcome = if (read == null) LoanDetailOutcome.NotFound else it.outcome,
            )
        }
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param loanId the loan as it arrived (untrusted).
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            loanId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    LoanDetailViewModel(
                        loanId,
                        LoanDetailReads(
                            services.runner,
                            services.loanOverview,
                            services.loanSchedules,
                            services.recurringOverview,
                            services.transactions,
                            LoanDetailLookups(
                                LoanHistorySource(services.auditQueries, services.identity, services.recordNames),
                            ) { NameLookups.read(services.accounts, services.categories, services.tags) },
                        ),
                        services.loanSchedules,
                        services.recurringCatchUp,
                        clock,
                    )
                }
            }
    }
}

/** An action cannot start now: one is in flight, the first read has not finished, or the detail has ended. */
private val LoanDetailUiState.cannotAct: Boolean get() = working || read == null || outcome != null

/** The code a failure of this action is logged and worded under. */
private fun LoanAction.entityAction(): EntityAction =
    when (this) {
        LoanAction.Close -> EntityAction.CLOSE
        LoanAction.Reopen -> EntityAction.REOPEN
        LoanAction.Delete -> EntityAction.DELETE
    }
