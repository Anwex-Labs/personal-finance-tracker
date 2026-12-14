package dev.imagh.pft.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.NEVER_TICKS
import dev.imagh.pft.app.ui.recurring.ConfirmSheetDriver
import dev.imagh.pft.app.ui.recurring.ConfirmSheetState
import dev.imagh.pft.app.ui.recurring.SheetHost
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.app.ui.transactions.groupedByDay
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Everything Home shows. Nothing is drawn until [loaded]: one read fills every field (the greeting and the
 * name, the month's totals and the recent entries), so the screen never flashes a greeting with no card, an
 * empty list before its rows, or a "₹0.00" for a month that has spend.
 *
 * @property loaded false until the first read has finished.
 * @property userName the household member's name, once [loaded]. The phone's name is not here: it is the More
 *   tab's attribution line (plan D8).
 * @property greeting the part of the day the clock was in at the read.
 * @property month this month in the clock's zone (the card's title, and what "See all" opens).
 * @property today the current day in the clock's zone, for "Today" and "Yesterday".
 * @property totals this month's expense and income (core's `Totals`; transfers are in neither).
 * @property recent the newest entries in any month grouped by day, newest first. A day's `net` is not shown
 *   (Home's day headers have no totals; CR D6) and may cover only part of the day.
 * @property names the account, category and tag names the rows use.
 * @property notice why the last Undo did not bring a deleted transaction back, until the screen has shown it.
 * @property budgetCards the budgets the owner pinned, in pin order, each for the period shown today (Home's pages
 *   after "This month", plan BD17). Empty with no pins: Home then shows the month card alone.
 * @property upcoming the Upcoming section's rows and total (plan ED13, ED15); not [UpcomingState.shown] when nothing
 *   waits and nothing is due within a week.
 * @property sheet the open confirm sheet for an Upcoming row, or null (the Recurring screen's own sheet, plan ED15).
 * @property failedAction the sheet action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [HomeViewModel.failureShown].
 */
internal data class HomeUiState(
    val loaded: Boolean = false,
    val userName: String = "",
    val greeting: Greeting = Greeting.MORNING,
    val month: YearMonth = YearMonth.from(NO_DAY),
    val today: LocalDate = NO_DAY,
    val totals: Totals = Totals(Paise.ZERO, Paise.ZERO),
    val recent: List<DayEntries> = emptyList(),
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val notice: UndoNotice? = null,
    val budgetCards: List<BudgetSummary> = emptyList(),
    val upcoming: UpcomingState = UpcomingState(),
    val sheet: ConfirmSheetState? = null,
    val failedAction: EntityAction? = null,
)

/** The day an unloaded state stands on; nothing draws it. */
private val NO_DAY: LocalDate = LocalDate.ofEpochDay(0)

/** How many of the newest entries Home's recent list shows (plan C4d). */
private const val RECENT_COUNT = 5

/**
 * Home's data (plan C4d, CR D9, D4f, ED13): who is using the phone ([IdentityService.requireIdentity]), this month's
 * totals, the newest five entries of any month, the cards of the budgets the owner pinned and the Upcoming section's
 * rows (`RecurringOverview.home`, which nests inside the one transaction). It reads through core
 * only: the totals are the month page's [Totals] (no arithmetic here), the entries are `TransactionQueries.recent`,
 * the names come from the account, category and tag lists, and the pinned budgets' figures are
 * `BudgetProgressService.homeCards`. Home is only reachable once an identity exists, so a missing identity is a
 * bug, not a user state: it is not caught (the same fail-closed stance as `MoreViewModel`), and neither is a
 * read that throws (a stored row core refuses): it fails loudly rather than show made-up money.
 *
 * - **One read fills everything.** [HomeUiState.loaded] turns true only when the identity, the totals, the
 *   entries and the names have all been read, in one state update, so nothing flashes. The reads run inside one
 *   [TransactionRunner.inTransaction], so they see one snapshot (the totals and the entries agree) and the read is
 *   one hop to the database, not a chain of them: a database closed meanwhile (a test's teardown) cannot catch it
 *   between two queries.
 * - **Read on demand (D2).** It reads on construction and when the screen resumes ([onResume] skips only the
 *   first resume after construction, which the read made on construction already covers: a second read at
 *   start queued behind it and, in tests, outlived the database). Reads run one after another (a [Mutex]).
 * - **Reads again on a catch-up.** [HomeReads.catchUpRuns] ticks after a foreground catch-up wrote something (plan
 *   ED14); the ViewModel reads again then. It skips the counter's current value, which the creation read covers.
 * - **Upcoming sheet (ED15).** The confirm sheet for a row is [sheetDriver], shared with the Recurring screen; its
 *   state and its failed action are in [HomeUiState], and a read never closes an open sheet.
 * - **Zone and "now".** [clock] is asked for **once per read, before anything else**, so a device zone change or
 *   a rollover past midnight shows on the next read. Its zone chooses this month, the day and the greeting.
 * - **Undo (C5a).** The detail deletes; the Undo is offered on Home, and [restore] brings the transaction back
 *   through [TransactionUndo] (a refusal or failure becomes [HomeUiState.notice]) and reads again.
 * - **Not logged.** The name, the amounts and the names of the entries are shown, never logged.
 *
 * @param identity the stored identity (the user's name).
 * @param reads the month totals and recent entries, the pinned budgets' cards and the pin list, the Upcoming read, the
 *   sheet's writer and the catch-up run counter ([HomeReads]).
 * @param names reads the names a row draws: every account, category and tag, archived ones included
 *   (`NameLookups.read` over the three services; a function so the constructor stays small).
 * @param runner runs the whole read as one transaction (see above).
 * @param undo restores a deleted transaction.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class HomeViewModel(
    private val identity: IdentityService,
    private val reads: HomeReads,
    private val names: suspend () -> NameLookups,
    private val runner: TransactionRunner,
    private val undo: TransactionUndo,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState())
    private val serial = Mutex()

    /**
     * The confirm sheet's behaviour for the Upcoming rows (plan ED15), the Recurring screen's own: open it with
     * `sheetDriver.open(item)`, edit it with `change`, close it with `dismiss`, and `confirm` or `skip` the date. Its
     * state is [HomeUiState.sheet]; after a write it reads Home again, so the row is gone and Recent shows the new
     * transaction.
     */
    val sheetDriver =
        ConfirmSheetDriver(
            reads.recurring,
            reads.recurringCatchUp,
            clock,
            viewModelScope,
            serial,
            object : SheetHost {
                override val sheet: ConfirmSheetState? get() = mutableState.value.sheet

                override fun updateSheet(edit: (ConfirmSheetState?) -> ConfirmSheetState?) =
                    mutableState.update { it.copy(sheet = edit(it.sheet)) }

                override fun failed(action: EntityAction) = mutableState.update { it.copy(failedAction = action) }

                override suspend fun refresh() = this@HomeViewModel.refresh()
            },
        )

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state; [HomeUiState.loaded] is false until the first read has finished. */
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    init {
        reload()
        // The counter replays its current value to a new collector: that one the read above covers (drop(1)), so only
        // a tick after creation reads again.
        viewModelScope.launch { reads.catchUpRuns.drop(1).collect { reload() } }
    }

    /** Reads again (this month's totals, the newest entries and the name). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Every later resume reads, so a Home kept across a tab switch or a form shows
     * what was written meanwhile. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    /**
     * Brings the deleted transaction [id] back (the Undo the detail's delete offered) and reads again. [id] is
     * untrusted text. If core refuses or the write fails, [HomeUiState.notice] says so; nothing else changes.
     */
    fun restore(id: String) {
        viewModelScope.launch {
            serial.withLock {
                val notice = undo.restore(id)
                mutableState.update { it.copy(notice = notice) }
                refresh()
            }
        }
    }

    /** The screen showed the notice. */
    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    /** The screen showed the failure message of a confirm or skip. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun refresh() {
        val now = clock()
        val zone = now.zone
        val today = LocalDate.now(now)
        val month = YearMonth.from(today)
        val read =
            runner.inTransaction {
                HomeRead(
                    userName = identity.requireIdentity().user.displayName,
                    totals = reads.transactions.month(month, zone).totals,
                    recent = reads.transactions.recent(RECENT_COUNT),
                    names = names(),
                    budgetCards = budgetCards(today, zone),
                    upcoming = UpcomingState.of(reads.recurring.home(today)),
                )
            }
        mutableState.update {
            HomeUiState(
                loaded = true,
                userName = read.userName,
                greeting = greetingAt(now),
                month = month,
                today = today,
                totals = read.totals,
                recent = read.recent.groupedByDay(zone),
                names = read.names,
                notice = it.notice,
                budgetCards = read.budgetCards,
                upcoming = read.upcoming,
                sheet = it.sheet,
                failedAction = it.failedAction,
            )
        }
    }

    /**
     * The pinned budgets' cards in pin order. The pin list is untrusted setting text: it is read only through
     * [BudgetSettingKeys.parseHomeIds] (bad entries dropped, repeats merged, at most six) and the ids are never
     * used to build a query; core skips one that names no active budget. With no pins nothing is read.
     */
    private suspend fun budgetCards(
        today: LocalDate,
        zone: ZoneId,
    ): List<BudgetSummary> {
        val pinned = BudgetSettingKeys.parseHomeIds(reads.settings.get(BudgetSettingKeys.HOME_BUDGET_IDS))
        return if (pinned.isEmpty()) emptyList() else reads.budgets.homeCards(pinned, today, zone)
    }

    /** What one read brings back, before it is grouped by day in the clock's zone. */
    private class HomeRead(
        val userName: String,
        val totals: Totals,
        val recent: List<LedgerEntry>,
        val names: NameLookups,
        val budgetCards: List<BudgetSummary>,
        val upcoming: UpcomingState,
    )

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). [catchUpRuns] is
         * the foreground catch-up's run counter; the default never ticks.
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            catchUpRuns: StateFlow<Int> = NEVER_TICKS,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    HomeViewModel(
                        services.identity,
                        HomeReads(
                            services.transactionQueries,
                            services.budgetProgress,
                            services.settings,
                            services.recurringOverview,
                            services.recurringCatchUp,
                            catchUpRuns,
                        ),
                        { NameLookups.read(services.accounts, services.categories, services.tags) },
                        services.runner,
                        TransactionUndo(services.transactions),
                        clock,
                    )
                }
            }
    }
}
