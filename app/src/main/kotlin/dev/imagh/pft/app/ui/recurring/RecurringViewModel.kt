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
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringLists
import dev.imagh.pft.recurring.RecurringOverview
import dev.imagh.pft.recurring.RecurringService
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
 * Everything the Recurring screen shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so the screen does not flash an empty state.
 * @property today the day the lists were read for (the clock's zone), which decides each row's chip.
 * @property lists the waiting dates, the active rules and the inactive ones, in core's order (plan ED13).
 * @property categories the expense and income categories by id, archived ones included, for the rows' glyphs. A
 *   rule whose category is not in here is drawn with the generic symbol.
 * @property sheet the open confirm sheet, or null.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [RecurringViewModel.failureShown].
 */
internal data class RecurringUiState(
    val loaded: Boolean = false,
    val today: LocalDate = NO_DAY,
    val lists: RecurringLists = RecurringLists(emptyList(), emptyList(), emptyList()),
    val categories: Map<CategoryId, Category> = emptyMap(),
    val sheet: ConfirmSheetState? = null,
    val failedAction: EntityAction? = null,
)

/** The day an unloaded state stands on; nothing draws it. */
private val NO_DAY: LocalDate = LocalDate.ofEpochDay(0)

/**
 * The Recurring screen's state and its two actions, confirm and skip a waiting date (plan ED15, ED16). It reads
 * through core only ([RecurringOverview.lists]); it writes only through [RecurringCatchUp.confirm] and
 * [RecurringCatchUp.skip], which are one audited transaction each, so a failed action leaves nothing behind.
 *
 * - **Read on demand.** It reads on construction and when the screen asks: [onResume] skips only the first resume
 *   after construction, which the read made on construction already covers (a second read at start queued behind
 *   it and, in tests, outlived the database); the screen also calls [reload] when the foreground catch-up's run
 *   counter ticks (ED14). Nothing observes the database. "Now" and the zone come from [clock], asked once at the
 *   start of each read and each action. The lists and the categories are read in one transaction, so they agree.
 * - **One at a time.** Reads and actions run one after another (a [Mutex]), so a read that started before an
 *   action never overwrites the list with older data.
 * - **The sheet.** Opening it, editing it, confirming and skipping (and how each refusal and failure lands) are
 *   [ConfirmSheetDriver]'s, shared with the rule detail; this class is the state it works on. A failure sets
 *   [RecurringUiState.failedAction] (a fixed message, never exception text).
 * - **Not logged.** The rule's name, its amount and its dates are shown, never logged (CLAUDE.md §3.7).
 *
 * @param overview the reads: the three lists, and a rule's detail for the unusable records.
 * @param catchUp confirm and skip.
 * @param recurring restores a rule whose delete is undone.
 * @param categories the category service, for the rows' glyphs.
 * @param runner runs the lists and the categories as one read.
 * @param clock gives the clock for each read and action: its instant is "now" and its zone is the user's.
 */
internal class RecurringViewModel(
    private val overview: RecurringOverview,
    private val catchUp: RecurringCatchUp,
    private val recurring: RecurringService,
    private val categories: CategoryService,
    private val runner: TransactionRunner,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecurringUiState())
    private val serial = Mutex()

    private val sheetDriver =
        ConfirmSheetDriver(
            overview,
            catchUp,
            clock,
            viewModelScope,
            serial,
            object : SheetHost {
                override val sheet: ConfirmSheetState? get() = mutableState.value.sheet

                override fun updateSheet(edit: (ConfirmSheetState?) -> ConfirmSheetState?) =
                    mutableState.update { it.copy(sheet = edit(it.sheet)) }

                override fun failed(action: EntityAction) = mutableState.update { it.copy(failedAction = action) }

                override suspend fun refresh() = this@RecurringViewModel.refresh()
            },
        )

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<RecurringUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads the lists again (the screen calls this when the foreground catch-up wrote something). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    /**
     * Opens the confirm sheet for [item], one of [RecurringUiState.lists]'s waiting dates (see
     * [ConfirmSheetDriver.open]).
     */
    fun openSheet(item: DueItem) = sheetDriver.open(item)

    /** Applies an edit to the open sheet; ignored with no sheet and while a confirm or skip is in flight. */
    fun onSheetChange(change: SheetChange) = sheetDriver.change(change)

    /** Closes the sheet; ignored while a confirm or skip is in flight. */
    fun dismissSheet() = sheetDriver.dismiss()

    /** Accepts the open sheet's date as a verified transaction (see [ConfirmSheetDriver.confirm]). */
    fun confirm() = sheetDriver.confirm()

    /** Declines the open sheet's date: no transaction is created (see [ConfirmSheetDriver.skip]). */
    fun skip() = sheetDriver.skip()

    /**
     * Brings the rule [raw] back: the Undo of a delete made on the rule's detail, which pops here with the id. [raw] is
     * untrusted text (it crossed navigation): a blank one restores nothing. An audited restore, then the lists are
     * read again. A refusal of core (the rule is unknown) is a stale Undo, not an error; any other exception shows
     * [RecurringUiState.failedAction] ([EntityAction.RESTORE]) and logs one enum-only event. A restored rule's gap
     * is filled by the next catch-up, never silently (plan ED10).
     */
    fun restore(raw: String) {
        if (raw.isBlank()) return
        viewModelScope.launch {
            serial.withLock {
                try {
                    recurring.restore(RecurringRuleId(raw))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: LedgerError) {
                    // An unknown rule: nothing was written and the read below shows the truth.
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and the restore is one audited
                    // transaction so nothing partial exists. The exception is dropped on purpose (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, EntityAction.RESTORE))
                    mutableState.update { it.copy(failedAction = EntityAction.RESTORE) }
                    return@withLock
                }
                refresh()
            }
        }
    }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun refresh() {
        val now = clock()
        val today = LocalDate.now(now)
        val read =
            runner.inTransaction {
                val lists = overview.lists(today)
                val expense = categories.lists(CategoryKind.EXPENSE)
                val income = categories.lists(CategoryKind.INCOME)
                lists to (expense.active + expense.archived + income.active + income.archived)
            }
        mutableState.update {
            it.copy(
                loaded = true,
                today = today,
                lists = read.first,
                categories = read.second.associateBy { category -> category.meta.id },
            )
        }
    }

    companion object {
        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    RecurringViewModel(
                        services.recurringOverview,
                        services.recurringCatchUp,
                        services.recurring,
                        services.categories,
                        services.runner,
                        clock,
                    )
                }
            }
    }
}
