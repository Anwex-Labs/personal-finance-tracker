package dev.imagh.pft.app.ui.quickadd

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.ui.LaunchState
import dev.imagh.pft.app.ui.LaunchViewModel
import dev.imagh.pft.app.ui.startup.DataUnavailableCause
import dev.imagh.pft.app.ui.startup.DataUnavailableScreen
import dev.imagh.pft.app.ui.transactions.TransactionEditNavigation
import dev.imagh.pft.app.ui.transactions.TransactionEditRequest
import dev.imagh.pft.app.ui.transactions.TransactionEditRoute
import java.time.Clock

/** A new entry with nothing preset. Fixed, so nothing from outside can choose what the form opens. */
private val NEW_ENTRY = TransactionEditRequest(id = null, type = null, split = null)

/**
 * What quick add draws (slice H plan HD17): the existing transaction form in create mode, its accounts shown by
 * name alone, or, failing closed, no form. It opens the database through [LaunchViewModel] as the app does, so there
 * is one open for both.
 *
 * - Opening: nothing.
 * - No database key, an inconsistent identity, or a failed start: the [DataUnavailableScreen], as in the app.
 * - Before first-run setup, or with no screen lock on the phone: a [QuickAddBlockedScreen] that says what to do.
 * - Otherwise: the transaction form. The app stays locked; only the form's own pickers can be opened from it.
 *
 * The screen lock is asked for at every resume ([AppLock.lock][dev.imagh.pft.app.security.AppLock.lock]), so one
 * removed while quick add was in the background takes the form away. The draft lives in the form's ViewModel, so a
 * recreated activity keeps it.
 *
 * @param container the process's container; it is opened, never replaced.
 * @param onSaved called when the entry has been written.
 * @param onClose called when the user leaves without saving.
 */
@Composable
internal fun QuickAddRoot(
    container: AppContainer,
    onSaved: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val factory = remember(container) { LaunchViewModel.factory(container) }
    val launch: LaunchViewModel = viewModel(factory = factory)
    val state by launch.state.collectAsStateWithLifecycle()
    when (val current = state) {
        LaunchState.Opening -> Unit
        is LaunchState.KeyUnavailable ->
            DataUnavailableScreen(DataUnavailableCause.KeyUnavailable(current.reason), modifier)
        LaunchState.IdentityCorrupt ->
            DataUnavailableScreen(DataUnavailableCause.IdentityCorrupt, modifier)
        is LaunchState.StartFailed ->
            DataUnavailableScreen(DataUnavailableCause.StartFailed(current.code), modifier)
        is LaunchState.Ready ->
            if (current.hasIdentity) {
                QuickAddForm(current, onSaved, onClose, modifier)
            } else {
                QuickAddBlockedScreen(R.string.quick_add_needs_setup, onClose, modifier)
            }
    }
}

/** The form, once [ready]'s lock has said that the phone still has a screen lock; nothing until it has been asked. */
@Composable
private fun QuickAddForm(
    ready: LaunchState.Ready,
    onSaved: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var screenLock by remember(ready.lock) { mutableStateOf<Boolean?>(null) }
    LifecycleResumeEffect(ready.lock) {
        ready.lock.lock()
        screenLock = ready.lock.state.value != LockState.Unavailable
        onPauseOrDispose {}
    }
    when (screenLock) {
        null -> Unit
        false -> QuickAddBlockedScreen(R.string.quick_add_needs_screen_lock, onClose, modifier)
        true ->
            TransactionEditRoute(
                ready.services,
                Clock::systemDefaultZone,
                NEW_ENTRY,
                TransactionEditNavigation(onDone = onSaved, onNotFound = onClose, onBack = onClose),
                modifier,
                accountNamesOnly = true,
            )
    }
}
