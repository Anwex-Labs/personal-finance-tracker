package dev.imagh.pft.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.SaveOutcome
import dev.imagh.pft.app.ui.common.launchSave
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.goal.GoalEdit
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.goal.GoalService
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * Creates or edits one goal (plan G5b, GD2, GD12). Its save shape is [launchSave], shared with the other entity
 * forms.
 *
 * - **Validation.** Each field is checked before a save and every invalid field shows its own fixed error at once
 *   (see [validated]); `GoalService` validates again. The form never logs or shows what was typed.
 * - **Edit** reads the goal on construction (archived ones included) and prefills every field (see [prefilled]).
 *   Every field is editable, and an edit that changes nothing writes nothing. The id is an untrusted navigation
 *   argument, compared as text with the stored ids; an unknown, deleted or malformed one ends in
 *   [GoalEditUiState.notFound].
 * - **One save.** [submit] sets [GoalEditUiState.saving] before it launches the save and ignores calls while
 *   saving, once saved, before an edited goal has been read (so an early tap cannot create a second goal) and after
 *   not-found. It must be called on the main thread (the UI does), which makes the check-then-set atomic.
 * - **Refusals and failures.** A name another goal has (archived ones included) is shown under the name field and
 *   nothing is logged. A goal deleted after the form loaded ends in not-found with nothing logged. Any other failure
 *   saves nothing, resets saving, shows a fixed message, keeps the typed text and logs one enum-only
 *   `entity_save_failed` event.
 * - **Reading** is not caught: a corrupt row fails loudly, as on the list.
 *
 * The form's text lives as long as the ViewModel (so it survives a rotation), as on the other entity forms.
 *
 * @param goals the goal service.
 * @param overview the goal reads, for the goal being edited.
 * @param clock gives the day the goal reads are asked for; used only when editing.
 * @param goalId the id of the goal to edit as it arrived (untrusted text), or null to create.
 */
class GoalEditViewModel(
    private val goals: GoalService,
    private val overview: GoalOverview,
    private val clock: () -> Clock,
    goalId: String?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(GoalEditUiState(editing = goalId != null, loaded = goalId == null))

    /** The screen's state. */
    val state: StateFlow<GoalEditUiState> = mutableState.asStateFlow()

    /** The goal being edited, once read; null when creating. Main thread only. */
    private var original: Goal? = null

    init {
        if (goalId != null) viewModelScope.launch { load(goalId) }
    }

    /** Applies [change] to the form; its field's error and any save-failed message clear. */
    fun onChange(change: GoalEditChange) = mutableState.update { it.after(change) }

    /**
     * Save was tapped: validates every field and, if all are valid, saves. Errors appear on the field(s) at fault;
     * nothing is saved then. Ignored while saving, once saved, before the form has loaded and when the goal is not
     * found.
     */
    fun submit() {
        val current = mutableState.value
        if (current.busy || current.closed) return
        val verdict = current.validated()
        val values = verdict.values
        if (values == null) {
            // No save-failed message can be showing here: a failed save had valid fields, so they can only have
            // become invalid through an edit, which clears the message.
            mutableState.value = verdict.state
            return
        }
        mutableState.value = verdict.state.copy(saving = true, saveFailed = false)
        val target = original
        viewModelScope.launchSave(EntityKind.GOAL, ::finished, ::showRefusal) { write(target, values) }
    }

    /** The audited write: an edit of [target], or a new goal when it is null. */
    private suspend fun write(
        target: Goal?,
        values: GoalDraft,
    ) {
        if (target == null) {
            goals.create(values)
        } else {
            val edit = GoalEdit(values.name, values.targetAmount, values.targetDate, values.savedBeforeTracking)
            goals.edit(target.meta.id, edit)
        }
    }

    /** Reads the goal asked for and prefills the form, or ends in not found. */
    private suspend fun load(rawId: String) {
        val lists = overview.lists(LocalDate.now(clock()))
        // Compared as text, never turned into an id first: the argument is untrusted.
        val found = (lists.active + lists.archived).map { it.goal }.firstOrNull { it.meta.id.value == rawId }
        original = found
        mutableState.update {
            val loaded = it.copy(loaded = true)
            if (found == null) loaded.copy(notFound = true) else loaded.prefilled(found)
        }
    }

    /** The save ended as [outcome] (see [launchSave]); the failure has been logged by now. */
    private fun finished(outcome: SaveOutcome) =
        mutableState.update {
            when (outcome) {
                SaveOutcome.SAVED -> it.copy(saving = false, saved = true)
                // The goal vanished since the form loaded: a stale screen, not an error.
                SaveOutcome.VANISHED -> it.copy(saving = false, notFound = true)
                SaveOutcome.FAILED -> it.copy(saving = false, saveFailed = true)
            }
        }

    /**
     * Shows a rule that is about a field (a name another goal has) under it and ends the save without logging.
     * Returns false for any other rule: the form checked those already, so they are an unexpected failure.
     */
    private fun showRefusal(rule: LedgerError): Boolean {
        val error: FieldError = if (rule is LedgerError.DuplicateName) FieldError.Duplicate else return false
        mutableState.update { it.copy(name = it.name.copy(error = error), saving = false) }
        return true
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param goalId the goal to edit as it arrived (untrusted), or null to create.
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            goalId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { GoalEditViewModel(services.goals, services.goalOverview, clock, goalId) }
            }
    }
}

/** The form cannot take a Save right now: a save is running, or it has not loaded yet. */
private val GoalEditUiState.busy: Boolean get() = saving || !loaded

/** The form's work is over: it saved, or the goal is gone. */
private val GoalEditUiState.closed: Boolean get() = saved || notFound
