package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.ledger.goal.GoalDetail
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.query.LedgerEntry
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * One consistent read of a goal's detail (slice G5c, plan GD7): what core's `GoalOverview.detail` found, the listed
 * contributions as ledger entries (a row needs their lines, or both legs of a transfer) and the names a row points at.
 *
 * @property detail the goal, its progress, its newest contributions and how many it has in all.
 * @property contributions [GoalDetail.contributions] as entries, newest first, in the same order; a transfer is one
 *   [LedgerEntry.Transfer].
 * @property names the accounts, categories and tags a row points at, archived ones included.
 * @property history the audit rows behind the History section and the names they need, read in the same transaction
 *   (G5d, plan GD8); null only for a read built by hand, which draws no History.
 */
internal data class GoalDetailRead(
    val detail: GoalDetail,
    val contributions: List<LedgerEntry>,
    val names: NameLookups,
    val history: GoalHistoryRead? = null,
)

/** How the detail ended, as far as the screen is concerned: it pops back, once. */
internal sealed interface GoalDetailOutcome {
    /** The id names no live goal (unknown, deleted, malformed, or deleted from elsewhere): pop with a fixed notice. */
    data object NotFound : GoalDetailOutcome

    /** The goal was deleted from here: pop back to the Goals list, which offers Undo for [goalId]. */
    data class Deleted(
        val goalId: GoalId,
    ) : GoalDetailOutcome
}

/** What the goal detail's overflow can do to the goal; [GoalDetailViewModel.onAction] takes one. */
internal sealed interface GoalAction {
    /** Moves an active goal to the archived section; it keeps its contributions. */
    data object Archive : GoalAction

    /** Makes an archived goal active again. */
    data object Unarchive : GoalAction

    /** Deletes the goal (a tombstone); the detail then leaves with [GoalDetailOutcome.Deleted]. */
    data object Delete : GoalAction
}

/**
 * Everything the goal detail shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so nothing flashes.
 * @property zone the user's zone (the clock's), for the days of the contributions.
 * @property today the day the last read was made for, in [zone]: it says which contributions need a year.
 * @property read what the last read found; null before it and when the goal is not found.
 * @property working an action on the goal is in flight: its menu is disabled.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [GoalDetailViewModel.failureShown].
 * @property notice why the last Undo of a transaction delete did not bring it back, until shown.
 * @property outcome set once when the screen must pop back; null while it stays.
 */
internal data class GoalDetailUiState(
    val loaded: Boolean = false,
    val zone: ZoneId = ZoneOffset.UTC,
    val today: LocalDate = LocalDate.ofEpochDay(0),
    val read: GoalDetailRead? = null,
    val working: Boolean = false,
    val failedAction: EntityAction? = null,
    val notice: UndoNotice? = null,
    val outcome: GoalDetailOutcome? = null,
)
