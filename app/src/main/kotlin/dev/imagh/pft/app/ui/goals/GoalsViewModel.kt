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
import dev.imagh.pft.ledger.goal.GoalLists
import dev.imagh.pft.ledger.goal.GoalOverview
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
 * Everything the Goals screen shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so the screen does not flash its empty state.
 * @property lists the active goals and the archived ones, each with its progress, in core's order (by name ignoring
 *   case, then id). The rows and the subtitle are mapped from this by [GoalRowMapper], which needs the string
 *   resources and so lives with the screen.
 * @property failedAction the action that failed unexpectedly and has not been shown yet (an Undo of a delete); the
 *   screen shows its fixed "Couldn't ... Try again." message and calls [GoalsViewModel.failureShown].
 */
internal data class GoalsUiState(
    val loaded: Boolean = false,
    val lists: GoalLists = GoalLists(emptyList(), emptyList()),
    val failedAction: EntityAction? = null,
)

/**
 * The Goals screen's state (plan GD12). It reads through core's [GoalOverview.lists], which is one transaction and
 * writes nothing; the goal form and the goal detail make the changes, and this list reads again when the screen
 * resumes. The one write here is [restore].
 *
 * - **Undo of a delete** made on the goal's detail lives here ([restore]): the detail pops with the id and this list
 *   owns the snackbar.
 * - **Read on demand.** It reads on construction and when the screen asks: [onResume] skips only the first resume
 *   after construction, which the read made on construction already covers (the same shape as `LoansViewModel`);
 *   [reload] is for a screen that knows something changed. Nothing observes the database.
 * - **One at a time.** Reads run one after another (a [Mutex]), so a read that started before another never
 *   overwrites the newer one.
 * - **Today** is the day of [clock] in its zone, asked once at the start of each read.
 * - **A read that throws** (a sum that does not fit, which core refuses rather than wraps) is not caught: it fails
 *   loudly rather than showing a made-up list (as the Loans and Budgets lists do).
 * - **Not logged.** A goal's name and amounts are shown, never logged (CLAUDE.md §3.7).
 *
 * @param overview the read of the active and the archived goals with their progress.
 * @param goals restores a deleted goal.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class GoalsViewModel(
    private val overview: GoalOverview,
    private val goals: GoalService,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(GoalsUiState())
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<GoalsUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads the lists again. */
    fun reload() {
        viewModelScope.launch { serial.withLock { read() } }
    }

    private suspend fun read() {
        val lists = overview.lists(LocalDate.now(clock()))
        mutableState.update { it.copy(loaded = true, lists = lists) }
    }

    /**
     * Brings the goal [raw] back: the Undo of a delete made on the goal's detail, which pops here with the id. [raw]
     * is untrusted text (it crossed navigation): a blank one restores nothing. An audited restore, then the lists
     * are read again; its contributions kept their link, so they count again. A refusal of core (the goal is
     * unknown, or another goal has taken its name since) is a stale Undo, not an error; any other exception shows
     * [GoalsUiState.failedAction] ([EntityAction.RESTORE]) and logs one enum-only event.
     */
    fun restore(raw: String) {
        if (raw.isBlank()) return
        viewModelScope.launch {
            serial.withLock {
                try {
                    goals.restore(GoalId(raw))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: LedgerError) {
                    // Nothing was written and the read below shows the truth.
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and the restore is one audited
                    // transaction so nothing partial exists. The exception is dropped on purpose (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.GOAL, EntityAction.RESTORE))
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
        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { GoalsViewModel(services.goalOverview, services.goals, clock) }
            }
    }
}
