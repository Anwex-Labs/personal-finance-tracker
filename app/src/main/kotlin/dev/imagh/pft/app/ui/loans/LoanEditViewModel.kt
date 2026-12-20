package dev.imagh.pft.app.ui.loans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.SaveOutcome
import dev.imagh.pft.app.ui.common.launchSave
import dev.imagh.pft.app.ui.transactions.RUPEE_SIGN
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountService
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.PaiseFormat
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.loan.LoanScheduleService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * Creates or edits one loan with its EMI schedule (slice F6b, plan FD2, FD10, FD11, FD13). Its save shape is
 * [launchSave], shared with the account, category, budget and recurring forms.
 *
 * - **Validation is core's.** Each field goes through core's own rule where one exists (the names through
 *   `Validation.requireName`, the amounts through `PaiseParser` and a positive check, the fragment through
 *   `AccountRules`), the rate through [RateText] and the tenure and EMIs already paid as ASCII whole numbers. Every
 *   invalid field shows its own fixed error at once and nothing is clamped. `LoanScheduleService` validates again on
 *   save and alone judges what needs the database or today. The form never logs or shows what was typed.
 * - **Create** offers every field and saves the loan and, when "Track upcoming EMIs" is on, its EMI rule in one
 *   transaction (`LoanScheduleService.create`): a refused schedule leaves no loan. A new loan asks first by default
 *   (plan §12 Q11), starts today and tracks its EMIs.
 * - **Edit** reads the loan (and its live EMI rule) on construction and prefills it. **Its first EMI date and EMIs
 *   already paid are fixed once created** (plan §12 Q4): changes to them are ignored and the edit carries neither.
 *   A save goes through `LoanScheduleService.edit`, which updates the loan and brings its rule in line (name, amount,
 *   count, and the account and mode when the schedule section is shown) in one transaction. A loan with no schedule
 *   shows no schedule section, except in schedule mode (below). The id is an untrusted navigation argument,
 *   compared as text with the stored ids; an unknown, deleted or malformed one ends in [LoanEditUiState.notFound].
 *   **A tenure at or below the EMIs the schedule starts after is refused on the tenure field** (the form asks for
 *   more), because core would leave the schedule no EMI.
 * - **Schedule mode** (the loan detail's "Set up EMI schedule", F6c) opens an existing loan **only to give it a
 *   schedule**: the section is on and the loan's fields are read-only facts. Saving calls `addSchedule` alone (never
 *   `edit`), which starts the schedule after the EMIs the loan already has, then runs the catch-up as for a new loan.
 *   It applies only to a loan that can take one (no live schedule, open, EMIs left to pay); for any other the
 *   argument is ignored and the ordinary edit form opens. A start still more than a year back after counting the
 *   linked EMIs is said by the form ([LoanEditUiState.scheduleTooOld]) and refused by core, nothing logged.
 * - **Converting a purchase** (the transaction detail's "New loan from this purchase", F7a) opens the **new-loan** form
 *   prefilled from that purchase ([convertedFrom]): lender, principal, first EMI a month on and Pays from. The argument
 *   is untrusted: [ConvertRequest] accepts only a live, unlinked expense, and for anything else the form is the
 *   ordinary empty one and converts nothing. Save is `LoanScheduleService.create` with the purchase, so the loan, its
 *   schedule and the conversion are **one transaction** (a purchase that was linked, deleted or turned into an income
 *   meanwhile writes nothing: a deleted one ends in not-found, the others say so in
 *   [LoanEditUiState.purchaseRefusal]).
 * - **One save.** [submit] sets [LoanEditUiState.saving] before it launches the save and ignores calls while saving,
 *   once saved, before the form has loaded and after not-found. It must be called on the main thread (the UI does),
 *   which makes the check-then-set atomic.
 * - **EMIs already due.** Saving a new loan with a schedule, or a late schedule for an existing loan, runs the
 *   catch-up once and only then reports saved, so Needs you shows the waiting EMIs (or the automatic ones are added)
 *   at once, exactly as many as [LoanEditUiState.preview] said. A failure there does not undo the saved schedule. An
 *   edit runs none.
 * - **Refusals and failures.** A refusal that is about a field is shown under it and nothing is logged (see
 *   [refusedBy], which tells the three meanings of `InvalidRange` apart). A loan deleted after the form loaded ends in
 *   not-found with nothing logged. Any other failure saves nothing, resets saving, shows a fixed message, keeps the
 *   typed text and logs one enum-only `entity_save_failed` event.
 * - **Reading** is not caught: a corrupt row fails loudly, as on the list.
 *
 * @param schedules the loan with its schedule, which writes and reads the schedule.
 * @param overview the loans' reads, for the loan being edited.
 * @param accounts the accounts "Pays from" offers and names.
 * @param clock gives the clock for "today" and the zone; asked once when the form loads and once per save.
 * @param loanId the id of the loan to edit as it arrived (untrusted text), or null to create.
 * @param catchUp writes the EMIs a new loan or a late schedule has already made due (see [submit]).
 * @param scheduleMode open the existing loan [loanId] to give it a schedule (see above); ignored when [loanId] is null.
 * @param convert the purchase to convert into the new loan, from the route's `convert=` (see "Converting a purchase");
 *   ignored when [loanId] is set.
 */
internal class LoanEditViewModel(
    private val schedules: LoanScheduleService,
    private val overview: LoanOverview,
    private val accounts: AccountService,
    private val clock: () -> Clock,
    loanId: String?,
    private val catchUp: RecurringCatchUp,
    private val scheduleMode: Boolean = false,
    private val convert: ConvertRequest? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LoanEditUiState(editing = loanId != null))

    /** The screen's state. */
    val state: StateFlow<LoanEditUiState> = mutableState.asStateFlow()

    /** The loan being edited, once read; null when creating. Main thread only. */
    private var original: Loan? = null

    /** The purchase this new loan converts, once read and found convertible; null otherwise. Main thread only. */
    private var purchase: LedgerTransaction? = null

    init {
        viewModelScope.launch { load(loanId) }
    }

    /** Applies [change] to the form; its field's error and any save-failed message clear (see [after]). */
    fun onChange(change: LoanEditChange) = mutableState.update { it.after(change) }

    /**
     * Save was tapped: validates every field and, if all are valid, saves. Errors appear on the field(s) at fault;
     * nothing is saved then. Ignored while saving, once saved, before the form has loaded and when the loan is not
     * found.
     */
    fun submit() {
        val current = mutableState.value
        if (current.busy || current.closed) return
        val verdict = current.validated()
        val values = verdict.values
        if (values == null) {
            mutableState.value = verdict.state.copy(saveFailed = false)
            return
        }
        mutableState.value = verdict.state.copy(saving = true, saveFailed = false, purchaseRefusal = null)
        val target = original
        val now = clock()
        val today = LocalDate.now(now)
        // Only a new loan or a late schedule has EMIs due that nothing has written yet; an edit never does.
        val catchUpZone = now.zone.takeIf { (target == null || current.scheduleMode) && values.schedule != null }
        viewModelScope.launchSave(
            EntityKind.LOAN,
            { finished(it, today, catchUpZone) },
            { showRefusal(it, today) },
        ) {
            write(target, current.scheduleMode, values, today)
        }
    }

    /**
     * The one write of a valid form: a new loan with its schedule, a late schedule for an existing loan (nothing of the
     * loan is edited), or an edit of the loan and its schedule.
     */
    private suspend fun write(
        target: Loan?,
        schedulesOnly: Boolean,
        values: LoanValues,
        today: LocalDate,
    ) {
        val schedule = values.schedule
        when {
            target == null ->
                schedules.create(values.toDraft(), schedule, convertedPurchase = purchase?.meta?.id, today = today)
            schedulesOnly -> schedules.addSchedule(target.meta.id, checkNotNull(schedule), today)
            else -> schedules.edit(target.meta.id, values.edit, schedule)
        }
    }

    /** Reads the accounts (and the loan asked for, with its schedule) and prefills the form, or ends in not found. */
    private suspend fun load(rawId: String?) {
        val today = LocalDate.now(clock())
        val lists = accounts.lists()
        val names = (lists.active + lists.archived).associate { it.meta.id to it.name }
        val found = rawId?.let { findLoan(it) }
        val rule = found?.let { schedules.scheduleOf(it.meta.id) }
        val linked = found?.takeIf { scheduleMode && rule == null }?.let { linkedEmisOfOpen(it) }
        val bought = if (rawId == null) readPurchase(lists.active + lists.archived) else null
        original = found
        purchase = bought?.first
        mutableState.update {
            val loaded = it.copy(loaded = true, accounts = lists.active, accountNames = names, today = today)
            when {
                bought != null -> loaded.convertedFrom(bought.first, bought.second, clock().zone)
                rawId == null -> loaded.copy(firstEmiOn = today)
                found == null -> loaded.copy(notFound = true)
                linked != null ->
                    loaded.prefilled(found, rule).copy(scheduleMode = true, tracking = true, linkedEmis = linked)
                else -> loaded.prefilled(found, rule)
            }
        }
    }

    /**
     * The purchase the route asked to convert with the account it was paid from, or null when there is none to convert
     * (no argument, or one that names nothing convertible: see [ConvertRequest]). The account is one of [accounts],
     * archived ones included.
     */
    private suspend fun readPurchase(accounts: List<Account>): Pair<LedgerTransaction, Account>? {
        val found = convert?.purchase() ?: return null
        return accounts.firstOrNull { it.meta.id == found.accountId }?.let { found to it }
    }

    /**
     * How many EMIs [loan] already has, when it can be given a schedule (open, EMIs left to pay: the cases core's
     * `addSchedule` accepts), else null, which opens the ordinary edit form.
     */
    private suspend fun linkedEmisOfOpen(loan: Loan): Int? {
        val detail = overview.detail(loan.meta.id)
        return detail?.emiCount?.takeUnless { loan.isClosed || detail.progress.allPaid }
    }

    /**
     * The live loan whose id is [rawId], or null. Compared as text, never turned into an id first: the argument is
     * untrusted.
     */
    private suspend fun findLoan(rawId: String): Loan? {
        val lists = overview.lists()
        return (lists.open + lists.closed).map { it.loan }.firstOrNull { it.meta.id.value == rawId }
    }

    /**
     * The save ended as [outcome] (see [launchSave]); the failure has been logged by now. A saved new loan with EMIs
     * already due ([catchUpZone] is its zone) writes them first, so the lists the form returns to show them.
     */
    private fun finished(
        outcome: SaveOutcome,
        today: LocalDate,
        catchUpZone: ZoneId?,
    ) {
        if (outcome == SaveOutcome.SAVED && catchUpZone != null) {
            viewModelScope.launch {
                writeDueDates(today, catchUpZone)
                mutableState.update { it.copy(saving = false, saved = true) }
            }
            return
        }
        mutableState.update {
            when (outcome) {
                SaveOutcome.SAVED -> it.copy(saving = false, saved = true)
                // The loan vanished since the form loaded: a stale screen, not an error.
                SaveOutcome.VANISHED -> it.copy(saving = false, notFound = true)
                SaveOutcome.FAILED -> it.copy(saving = false, saveFailed = true)
            }
        }
    }

    /**
     * Runs the catch-up once. The loan is saved already, so a failure here is not the save's: it is logged as a fixed
     * event (like the foreground trigger's) and the next foreground tries again. Core isolates a failing rule itself.
     */
    private suspend fun writeDueDates(
        today: LocalDate,
        zone: ZoneId,
    ) {
        try {
            catchUp.catchUp(today, zone)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SafeLog.event(LogEvent.RecurringCatchUpFailed)
        }
    }

    /**
     * Shows a refusal that is about a field under it and ends the save without logging (see [refusedBy]). Returns
     * false for any other rule, which is a vanished loan or an unexpected failure.
     */
    private fun showRefusal(
        rule: LedgerError,
        today: LocalDate,
    ): Boolean {
        val shown = mutableState.value.refusedBy(rule, today) ?: return false
        mutableState.value = shown
        return true
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param loanId the loan to edit as it arrived (untrusted), or null to create.
         * @param scheduleMode open [loanId] only to give it an EMI schedule (the route's `schedule=1`).
         * @param convert the route's `convert=<transactionId>` (untrusted), to prefill a new loan from that purchase.
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            loanId: String?,
            scheduleMode: Boolean = false,
            convert: String? = null,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    LoanEditViewModel(
                        services.loanSchedules,
                        services.loanOverview,
                        services.accounts,
                        clock,
                        loanId,
                        services.recurringCatchUp,
                        scheduleMode,
                        convert?.let { ConvertRequest(it, services.transactions) },
                    )
                }
            }
    }
}

/**
 * This form filled in from [loan] and its live EMI [rule] (null when it has none): every field it shows, the
 * create-only ones as the facts they now are, and the schedule section on exactly when there is a rule (schedule mode
 * switches it on for a loan with none).
 */
private fun LoanEditUiState.prefilled(
    loan: Loan,
    rule: RecurringRule?,
): LoanEditUiState =
    copy(
        lender = FieldState(loan.lender),
        name = FieldState(loan.name.orEmpty()),
        emiAmount = FieldState(PaiseFormat.format(loan.emiAmount).removePrefix(RUPEE_SIGN)),
        firstEmiOn = loan.firstEmiDate,
        tenure = FieldState(loan.tenureMonths?.toString().orEmpty()),
        emisPaid = FieldState(loan.emisBeforeTracking.toString()),
        principal = FieldState(loan.principal?.let { PaiseFormat.format(it).removePrefix(RUPEE_SIGN) }.orEmpty()),
        rate = FieldState(loan.interestRateBps?.let(RateText::format).orEmpty()),
        fragment = FieldState(loan.accountFragment.orEmpty()),
        tracking = rule != null,
        accountId = rule?.accountId,
        mode = rule?.mode ?: mode,
        scheduleStartsAfter = rule?.let { emisBeforeSchedule(loan.firstEmiDate, it.startDate) } ?: 0,
    )

/** The form cannot take a Save right now: a save is running, or it has not loaded yet. */
private val LoanEditUiState.busy: Boolean get() = saving || !loaded

/** The form's work is over: it saved, or the loan is gone. */
private val LoanEditUiState.closed: Boolean get() = saved || notFound
