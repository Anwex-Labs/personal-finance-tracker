package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.FieldState
import java.time.LocalDate

/**
 * Everything the goal form shows (plan GD2, GD12). Every field is editable on create and edit alike.
 *
 * @property editing true when an existing goal is edited, false when one is created.
 * @property loaded false only while the goal being edited is read, so nothing is drawn and no "not found" is said
 *   before the answer is known. A new goal has nothing to read and starts loaded.
 * @property notFound true when the goal asked for does not exist or was deleted, or the id was not an id at all
 *   (an untrusted navigation argument); the route then leaves the screen.
 * @property name the goal's name as typed, with its error.
 * @property target the target amount as typed, with its error.
 * @property targetDate the day to have saved it by, or null for none. A past day is allowed.
 * @property savedBefore the amount already saved before tracking began, as typed, with its error; blank means zero.
 * @property saving true from a valid Save until the save finishes; the screen disables Save.
 * @property saved true once the goal is saved; the route then leaves the screen.
 * @property saveFailed true after an unexpected failure to save: the screen shows a fixed "try again" message,
 *   cleared by editing a field or submitting again; the typed text is kept.
 */
data class GoalEditUiState(
    val editing: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val name: FieldState = FieldState(),
    val target: FieldState = FieldState(),
    val targetDate: LocalDate? = null,
    val savedBefore: FieldState = FieldState(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
)

/** One edit of the form, the single entry point of [GoalEditViewModel.onChange]. */
sealed interface GoalEditChange {
    /** The name field was edited to [text]. */
    data class Name(
        val text: String,
    ) : GoalEditChange

    /** The target amount field was edited to [text]. */
    data class Target(
        val text: String,
    ) : GoalEditChange

    /** A target date was picked, or cleared when [date] is null. */
    data class TargetDate(
        val date: LocalDate?,
    ) : GoalEditChange

    /** The "Already saved" field was edited to [text]. */
    data class SavedBefore(
        val text: String,
    ) : GoalEditChange
}
