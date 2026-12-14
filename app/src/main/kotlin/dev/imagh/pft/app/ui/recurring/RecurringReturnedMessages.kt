package dev.imagh.pft.app.ui.recurring

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.UndoDeleteSnackbar
import dev.imagh.pft.app.ui.transactions.Returned

/**
 * What the rule detail left for the Recurring list, as snackbars on [snackbars]; it draws nothing itself.
 *
 * - **Not found.** While [Returned.notFound] holds, "That rule no longer exists" is shown once, then
 *   [Returned.onNotFoundShown] clears the flag.
 * - **Deleted.** While [Returned.deleted] holds an id, "Rule deleted" with **Undo** is on screen for
 *   `UndoDeleteSnackbar`'s ten seconds. Undo calls [onUndo] with the id (untrusted text, only handed back, never
 *   logged); the timeout, a swipe, **and leaving the screen** end the offer and the delete stands. Every end calls
 *   [Returned.onDeletedHandled], so an expired Undo is never offered again.
 *
 * @param returned what the detail left in this entry's saved state.
 * @param snackbars the screen's snackbar host state.
 * @param onUndo the user tapped Undo for this id; restores the rule.
 */
@Composable
internal fun RecurringReturnedMessages(
    returned: Returned,
    snackbars: SnackbarHostState,
    onUndo: (String) -> Unit,
) {
    val goneText = stringResource(R.string.recurring_not_found)
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(goneText)
            returned.onNotFoundShown()
        }
    }
    val deleted = returned.deleted
    val handled by rememberUpdatedState(returned.onDeletedHandled)
    UndoDeleteSnackbar(
        offer = deleted,
        message = stringResource(R.string.recurring_deleted),
        host = snackbars,
        onUndo = {
            deleted?.let(onUndo)
            handled()
        },
        onDismissed = { handled() },
    )
    // Leaving the screen cancels the snackbar without a result: the delete stands, and the offer ends for good.
    DisposableEffect(Unit) { onDispose { handled() } }
}
