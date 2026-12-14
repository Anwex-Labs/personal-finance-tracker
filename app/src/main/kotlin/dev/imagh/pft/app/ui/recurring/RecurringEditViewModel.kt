package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.PaiseFormat
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringOverview
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringService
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
 * Creates or edits one recurring rule or subscription (plan E4c, ED4, ED17). Its save shape is [launchSave], shared
 * with the account, category and budget forms.
 *
 * - **Validation is core's.** Each field goes through core's own rule where one exists (the name through
 *   `Validation.requireName`, the amount through `PaiseParser` and a positive check; "Every" and the count as ASCII
 *   whole numbers) and every invalid field shows its own fixed error at once. `RecurringService` validates again on
 *   save and alone judges what needs the database or today. The form never logs or shows what was typed.
 * - **Create** offers every field. A subscription is an expense and its name is the provider (plan §12 Q10). A new
 *   rule asks first by default (§12 Q4) and starts today.
 * - **Edit** reads the rule on construction and prefills it. **Its kind, type, "Every", unit and first date are
 *   fixed once created** (§12 Q1): changes to them are ignored and the edit carries none of them. The id is an
 *   untrusted navigation argument, compared as text with the stored ids; an unknown, deleted or malformed one ends
 *   in [RecurringEditUiState.notFound].
 * - **One save.** [submit] sets [RecurringEditUiState.saving] before it launches the save and ignores calls while
 *   saving, once saved, before the form has loaded and after not-found. It must be called on the main thread (the
 *   UI does), which makes the check-then-set atomic.
 * - **Dates already due.** Saving a new rule runs the catch-up once and only then reports saved, so the list shows
 *   the waiting dates (or the automatic transactions) of a first date that is today or earlier at once; the catch-up
 *   writes nothing for a date still ahead. A failure there does not undo the saved rule. An edit runs none.
 * - **Refusals and failures.** A refusal that is about a field (a transfer to its own account, an account, category
 *   or tag that cannot be used, a first date that is too old) is shown under that field and nothing is logged. A
 *   rule deleted after the form loaded ends in not-found with nothing logged. Any other failure saves nothing,
 *   resets saving, shows a fixed message, keeps the typed text and logs one enum-only `entity_save_failed` event.
 * - **Reading** is not caught: a corrupt row fails loudly, as on the list.
 *
 * @param recurring the rule service, which writes.
 * @param overview the rules' reads, for the rule being edited.
 * @param lookups the pickers' lists and names.
 * @param clock gives the clock for "today" and the zone; asked once when the form loads and once per save.
 * @param ruleId the id of the rule to edit as it arrived (untrusted text), or null to create.
 * @param catchUp writes the dates a new rule has already made due (see [submit]).
 */
internal class RecurringEditViewModel(
    private val recurring: RecurringService,
    private val overview: RecurringOverview,
    private val lookups: RecurringEditLookups,
    private val clock: () -> Clock,
    ruleId: String?,
    private val catchUp: RecurringCatchUp,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecurringEditUiState(editing = ruleId != null))

    /** The screen's state. */
    val state: StateFlow<RecurringEditUiState> = mutableState.asStateFlow()

    /** The rule being edited, once read; null when creating. Main thread only. */
    private var original: RecurringRule? = null

    init {
        viewModelScope.launch { load(ruleId) }
    }

    /** Applies [change] to the form; its field's error and any save-failed message clear (see [after]). */
    fun onChange(change: RecurringEditChange) = mutableState.update { it.after(change) }

    /**
     * Save was tapped: validates every field and, if all are valid, saves. Errors appear on the field(s) at fault;
     * nothing is saved then. Ignored while saving, once saved, before the form has loaded and when the rule is not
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
        mutableState.value = verdict.state.copy(saving = true, saveFailed = false)
        val target = original
        val now = clock()
        val today = LocalDate.now(now)
        // Only a new rule has dates due that nothing has written yet; an edit never does (it was caught up already).
        val catchUpZone = now.zone.takeIf { target == null }
        viewModelScope.launchSave(
            EntityKind.RECURRING_RULE,
            { finished(it, today, catchUpZone) },
            ::showRefusal,
        ) { write(target, values, today) }
    }

    /** The audited write: an edit of [target], or a new rule when it is null. */
    private suspend fun write(
        target: RecurringRule?,
        values: RecurringValues,
        today: LocalDate,
    ) {
        if (target == null) recurring.create(values.toDraft(), today) else recurring.edit(target.meta.id, values.edit)
    }

    /** Reads the choices (and the rule asked for) and prefills the form, or ends in not found. */
    private suspend fun load(rawId: String?) {
        val today = LocalDate.now(clock())
        val choices = lookups.choices()
        val names = lookups.names()
        val found = rawId?.let { findRule(it, today) }
        original = found
        mutableState.update {
            when {
                rawId == null ->
                    it.copy(
                        loaded = true,
                        choices = choices,
                        names = names,
                        today = today,
                        startsOn = today,
                    )
                found == null -> it.copy(loaded = true, notFound = true)
                else -> it.prefilled(found).copy(loaded = true, choices = choices, names = names, today = today)
            }
        }
    }

    /**
     * The live rule whose id is [rawId], or null. Compared as text, never turned into an id first: the argument is
     * untrusted.
     */
    private suspend fun findRule(
        rawId: String,
        today: LocalDate,
    ): RecurringRule? {
        val lists = overview.lists(today)
        return (lists.active + lists.inactive).map { it.rule }.firstOrNull { it.meta.id.value == rawId }
    }

    /**
     * The save ended as [outcome] (see [launchSave]); the failure has been logged by now. A saved new rule with dates
     * already due ([catchUpZone] is its zone) writes them first, so the list the form returns to shows them.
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
                // The rule vanished since the form loaded: a stale screen, not an error.
                SaveOutcome.VANISHED -> it.copy(saving = false, notFound = true)
                SaveOutcome.FAILED -> it.copy(saving = false, saveFailed = true)
            }
        }
    }

    /**
     * Runs the catch-up once. The rule is saved already, so a failure here is not the save's: it is logged as a fixed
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
     * false for any other rule, which is a vanished rule or an unexpected failure.
     */
    private fun showRefusal(rule: LedgerError): Boolean {
        val shown = mutableState.value.refusedBy(rule) ?: return false
        mutableState.value = shown
        return true
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param ruleId the rule to edit as it arrived (untrusted), or null to create.
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            ruleId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    RecurringEditViewModel(
                        services.recurring,
                        services.recurringOverview,
                        RecurringEditLookups(services.accounts, services.categories, services.tags),
                        clock,
                        ruleId,
                        services.recurringCatchUp,
                    )
                }
            }
    }
}

/** This form filled in from [rule]: every field it shows, the create-only ones as the facts they now are. */
private fun RecurringEditUiState.prefilled(rule: RecurringRule): RecurringEditUiState =
    copy(
        kind = rule.kind,
        type = rule.type,
        name = FieldState(rule.name),
        amount = FieldState(PaiseFormat.format(rule.amount).removePrefix(RUPEE_SIGN)),
        accountId = rule.accountId,
        toAccountId = rule.toAccountId,
        categoryId = rule.categoryId,
        tagIds = rule.tagIds,
        every = FieldState(rule.repeatEvery.toString()),
        frequency = rule.frequency,
        startsOn = rule.startDate,
        ends =
            when {
                rule.endDate != null -> RecurringEnds.ON_DATE
                rule.maxCount != null -> RecurringEnds.AFTER_COUNT
                else -> RecurringEnds.NEVER
            },
        endsOn = rule.endDate,
        count = FieldState(rule.maxCount?.toString().orEmpty()),
        mode = rule.mode,
    )

/** The form cannot take a Save right now: a save is running, or it has not loaded yet. */
private val RecurringEditUiState.busy: Boolean get() = saving || !loaded

/** The form's work is over: it saved, or the rule is gone. */
private val RecurringEditUiState.closed: Boolean get() = saved || notFound
