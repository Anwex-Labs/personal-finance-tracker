package dev.imagh.pft.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.ledger.goal.GoalLists
import dev.imagh.pft.ledger.goal.GoalOverview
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
 */
internal data class GoalsUiState(
    val loaded: Boolean = false,
    val lists: GoalLists = GoalLists(emptyList(), emptyList()),
)

/**
 * The Goals screen's state (plan GD12). It only reads, through core's [GoalOverview.lists], which is one
 * transaction and writes nothing.
 *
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
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class GoalsViewModel(
    private val overview: GoalOverview,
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
        ): ViewModelProvider.Factory = viewModelFactory { initializer { GoalsViewModel(services.goalOverview, clock) } }
    }
}
