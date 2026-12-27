package dev.imagh.pft.app.ui.transactions

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import dev.imagh.pft.app.ui.common.UndoDeleteSnackbar

/**
 * What a detail left for the screen underneath it (the Recurring list for a rule's detail, the Loans list for a
 * loan's, the Goals list or a transaction's detail for a goal's), as snackbars on [snackbars]; it draws nothing
 * itself. Each screen says the same things in its own fixed words.
 *
 * - **Not found.** While [Returned.notFound] holds, [notFoundText] is shown once, then [Returned.onNotFoundShown]
 *   clears the flag.
 * - **Deleted.** While [Returned.deleted] holds an id, [deletedText] with **Undo** is on screen for
 *   `UndoDeleteSnackbar`'s ten seconds. Undo calls [onUndo] with the id (untrusted text, only handed back, never
 *   logged); the timeout, a swipe, **and leaving the screen** end the offer and the delete stands. Every end calls
 *   [Returned.onDeletedHandled], so an expired Undo is never offered again.
 *
 * @param returned what the detail left in this entry's saved state.
 * @param snackbars the screen's snackbar host state.
 * @param notFoundText the fixed "That ... no longer exists" message; never a name.
 * @param deletedText the fixed "... deleted" message the Undo is offered on; never a name.
 * @param onUndo the user tapped Undo for this id; restores the record.
 */
@Composable
internal fun ReturnedMessages(
    returned: Returned,
    snackbars: SnackbarHostState,
    notFoundText: String,
    deletedText: String,
    onUndo: (String) -> Unit,
) {
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(notFoundText)
            returned.onNotFoundShown()
        }
    }
    val deleted = returned.deleted
    val handled by rememberUpdatedState(returned.onDeletedHandled)
    UndoDeleteSnackbar(
        offer = deleted,
        message = deletedText,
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
