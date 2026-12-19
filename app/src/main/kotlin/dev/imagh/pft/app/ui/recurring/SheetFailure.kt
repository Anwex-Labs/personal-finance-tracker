package dev.imagh.pft.app.ui.recurring

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.failureRes

/**
 * Where a failed action's fixed "Couldn't ... Try again." message is shown, for the screens that open the confirm
 * sheet (the Recurring list, the rule detail and the loan detail): in a snackbar, or, while the sheet is open (it
 * would hide the snackbar), inside the sheet until the next attempt or until it closes. A screen with no sheet (the
 * Loans list) passes a null [sheet] and always gets the snackbar.
 *
 * Each [failed] action is reported once through [onShown], whichever way it is shown.
 *
 * @param failed the action that failed and has not been shown yet, or null.
 * @param sheet the open confirm sheet, or null.
 * @param snackbars the screen's snackbar host state.
 * @param onShown the message was handed to the screen; the ViewModel clears [failed].
 * @return the message the open sheet shows, or null.
 */
@Composable
internal fun rememberSheetFailure(
    failed: EntityAction?,
    sheet: ConfirmSheetState?,
    snackbars: SnackbarHostState,
    onShown: () -> Unit,
): String? {
    var inSheet by remember { mutableStateOf<String?>(null) }
    val text = failed?.let { stringResource(it.failureRes()) }
    val sheetOpen = sheet != null
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(failed) {
        if (text != null) {
            if (sheetOpen) {
                inSheet = text
                shown()
            } else {
                snackbars.showSnackbar(text)
                shown()
            }
        }
    }
    // A new attempt, or a closed sheet, ends the message.
    val working = sheet?.working
    LaunchedEffect(sheetOpen, working) { if (!sheetOpen || working == true) inSheet = null }
    return inSheet
}
