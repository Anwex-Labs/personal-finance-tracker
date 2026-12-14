package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.recurring.RuleDetail
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The names a rule's references have, whatever state the record is in (archived or deleted too, so the facts always
 * say what the rule points at; the "Needs attention" line says what is wrong with it).
 *
 * @property account the account's name, or null when there is no such record.
 * @property toAccount a transfer's destination account's name, or null (none, or no such record).
 * @property category the category's name, or null (none, or no such record).
 * @property tags the tags' names, sorted by name without case and then as written; a tag with no record is left out.
 */
internal data class RuleNames(
    val account: String? = null,
    val toAccount: String? = null,
    val category: String? = null,
    val tags: List<String> = emptyList(),
)

/**
 * One consistent read of a rule's detail (plan ED13, ED18): what core's `RecurringOverview.detail` found, the names
 * its references have, which of its added dates still have their transaction, and its history.
 *
 * @property detail the rule, its next date, its newest occurrences and the references it can no longer use.
 * @property names the names of the rule's references.
 * @property liveTransactions the ids of the occurrences' transactions that exist and are not deleted; a created date
 *   whose transaction is not in here reads "Added, then deleted".
 * @property history the audit rows behind the History section and the names they need, read in the same transaction.
 *   The production read always sets it; null exists only so a test can build a read without it (the section is
 *   then not drawn).
 */
internal data class RecurringDetailRead(
    val detail: RuleDetail,
    val names: RuleNames,
    val liveTransactions: Set<TransactionId>,
    val history: RecurringHistoryRead? = null,
)

/** How the detail ended, as far as the screen is concerned: it pops back, once. */
internal sealed interface DetailOutcome {
    /** The id names no live rule (unknown, deleted, malformed, or deleted from elsewhere): pop with a fixed notice. */
    data object NotFound : DetailOutcome

    /** The rule was deleted from here: pop back to the list, which offers Undo for [ruleId]. */
    data class Deleted(
        val ruleId: RecurringRuleId,
    ) : DetailOutcome
}

/** What the rule detail's buttons can do to the rule; [RecurringDetailViewModel.onAction] takes one. */
internal sealed interface DetailAction {
    /** Puts an active rule on hold. */
    data object Pause : DetailAction

    /** Starts a paused or cancelled rule again; the dates inside the pause are recorded as skipped. */
    data object Resume : DetailAction

    /** Stops the rule for good (it can still be resumed). */
    data object Cancel : DetailAction

    /** Deletes the rule (a tombstone); the detail then leaves with [DetailOutcome.Deleted]. */
    data object Delete : DetailAction
}

/**
 * Everything the rule detail shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so nothing flashes.
 * @property today the day the read was made for (the clock's zone).
 * @property zone the user's zone (the clock's), for the history's times.
 * @property read what the last read found; null before it and when the rule is not found.
 * @property sheet the open confirm sheet (the next date, or a waiting one), or null.
 * @property working an action on the rule is in flight: its buttons are disabled.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [RecurringDetailViewModel.failureShown].
 * @property outcome set once when the screen must pop back; null while it stays.
 */
internal data class RecurringDetailUiState(
    val loaded: Boolean = false,
    val today: LocalDate = LocalDate.ofEpochDay(0),
    val zone: ZoneId = ZoneOffset.UTC,
    val read: RecurringDetailRead? = null,
    val sheet: ConfirmSheetState? = null,
    val working: Boolean = false,
    val failedAction: EntityAction? = null,
    val outcome: DetailOutcome? = null,
)
