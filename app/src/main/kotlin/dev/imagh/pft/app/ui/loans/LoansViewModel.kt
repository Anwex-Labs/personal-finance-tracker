package dev.imagh.pft.app.ui.loans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.ledger.loan.LoanLists
import dev.imagh.pft.ledger.loan.LoanOverview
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
 */
internal data class LoansUiState(
    val loaded: Boolean = false,
    val lists: LoanLists = LoanLists(emptyList(), emptyList()),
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
 * - **Not logged.** A loan's name and amounts are shown, never logged (CLAUDE.md §3.7).
 *
 * @param overview the read of the open and the closed loans with their progress.
 */
internal class LoansViewModel(
    private val overview: LoanOverview,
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
        viewModelScope.launch {
            serial.withLock {
                val lists = overview.lists()
                mutableState.update { it.copy(loaded = true, lists = lists) }
            }
        }
    }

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
            viewModelFactory { initializer { LoansViewModel(services.loanOverview) } }
    }
}
