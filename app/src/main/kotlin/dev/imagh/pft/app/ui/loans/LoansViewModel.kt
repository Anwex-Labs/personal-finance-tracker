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
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanLists
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.loan.LoanScheduleService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Everything the Loans screen shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so the screen does not flash its empty state.
 * @property lists the open loans and the closed ones, each with its progress, in core's order (by name ignoring
 *   case, then id). An "All paid" loan is among the open ones until the user closes it. The rows and the subtitle
 *   are mapped from this by [LoanRowMapper], which needs the string resources and so lives with the screen.
 * @property failedAction the action that failed unexpectedly and has not been shown yet (an Undo of a delete); the
 *   screen shows its fixed "Couldn't ... Try again." message and calls [LoansViewModel.failureShown].
 */
internal data class LoansUiState(
    val loaded: Boolean = false,
    val lists: LoanLists = LoanLists(emptyList(), emptyList()),
    val failedAction: EntityAction? = null,
)

/**
 * The Loans screen's state (plan FD13). It only reads, through core's [LoanOverview.lists], which is one
 * transaction and writes nothing; the loan form and the loan detail make the changes, and this list reads again when
 * the screen resumes.
 *
 * - **Read on demand.** It reads on construction and when the screen asks: [onResume] skips only the first resume
 *   after construction, which the read made on construction already covers (the same shape as `RecurringViewModel`);
 *   [reload] is for a screen that knows something changed. Nothing observes the database.
 * - **One at a time.** Reads run one after another (a [Mutex]), so a read that started before another never
 *   overwrites the newer one.
 * - **Undo of a delete** made on the loan's detail lives here ([restore]): the detail pops with the id and this list
 *   owns the snackbar, so a restore reads the lists again.
 * - **Not logged.** A loan's name and amounts are shown, never logged (CLAUDE.md §3.7).
 *
 * @param overview the read of the open and the closed loans with their progress.
 * @param schedules restores a deleted loan together with its EMI schedule (never `LoanService` directly, FD3).
 */
internal class LoansViewModel(
    private val overview: LoanOverview,
    private val schedules: LoanScheduleService,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LoansUiState())
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<LoansUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads the lists again. */
    fun reload() {
        viewModelScope.launch { serial.withLock { read() } }
    }

    private suspend fun read() {
        val lists = overview.lists()
        mutableState.update { it.copy(loaded = true, lists = lists) }
    }

    /**
     * Brings the loan [raw] back with its schedule: the Undo of a delete made on the loan's detail, which pops here
     * with the id. [raw] is untrusted text (it crossed navigation): a blank one restores nothing. An audited
     * restore, then the lists are read again. A refusal of core (the loan is unknown) is a stale Undo, not an error;
     * any other exception shows [LoansUiState.failedAction] ([EntityAction.RESTORE]) and logs one enum-only event.
     * A restored schedule's gap is filled by the next catch-up, never silently.
     */
    fun restore(raw: String) {
        if (raw.isBlank()) return
        viewModelScope.launch {
            serial.withLock {
                try {
                    schedules.restore(LoanId(raw))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: LedgerError) {
                    // An unknown loan: nothing was written and the read below shows the truth.
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and the restore is one audited
                    // transaction so nothing partial exists. The exception is dropped on purpose (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.LOAN, EntityAction.RESTORE))
                    mutableState.update { it.copy(failedAction = EntityAction.RESTORE) }
                    return@withLock
                }
                read()
            }
        }
    }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    companion object {
        /** A factory that builds the ViewModel over [services] (there is no DI framework). */
        fun factory(services: AppServices): ViewModelProvider.Factory =
            viewModelFactory { initializer { LoansViewModel(services.loanOverview, services.loanSchedules) } }
    }
}
