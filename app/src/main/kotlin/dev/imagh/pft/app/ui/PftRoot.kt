package dev.imagh.pft.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.DeviceAuthenticator
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.ui.lock.LockGate
import dev.imagh.pft.app.ui.nav.PftNavHost
import dev.imagh.pft.app.ui.startup.DataUnavailableCause
import dev.imagh.pft.app.ui.startup.DataUnavailableScreen

/**
 * The root of everything the activity shows: it asks [container] to open the database (through
 * [LaunchViewModel], off the main thread) and draws what the answer calls for.
 *
 * - [LaunchState.Opening]: nothing. The window background already equals the canvas colour, so there
 *   is no flash while the database opens.
 * - [LaunchState.KeyUnavailable], [LaunchState.IdentityCorrupt] and [LaunchState.StartFailed]: the fail-closed
 *   [DataUnavailableScreen] with a fixed code. Nothing is created or overwritten.
 * - [LaunchState.Ready]: the [LockGate] over the app, the [PftNavHost] (Setup on a fresh install, otherwise the
 *   tabbed app). The app is composed only while the lock is open; its navigation controller is kept above the gate
 *   from the first unlock on, so a relock does not rebuild it. The fail-closed screens are not gated: they hold no
 *   data.
 *
 * [authenticator] shows the phone's prompt for the gate.
 *
 * The caller provides the theme and the surface (`MainActivity`).
 */
@Composable
fun PftRoot(
    container: AppContainer,
    authenticator: DeviceAuthenticator,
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
        is LaunchState.Ready -> {
            val navController = rememberNavControllerFromFirstUnlock(current.lock)
            LockGate(current.lock, authenticator, modifier) {
                if (navController != null) {
                    PftNavHost(
                        current.services,
                        current.hasIdentity,
                        current.lock,
                        modifier,
                        navController = navController,
                        catchUpRuns = current.catchUpRuns,
                        lastRun = current.lastRun,
                    )
                }
            }
        }
    }
}

/**
 * The navigation controller, held above the [LockGate] so that every relock and unlock reuses it: a `NavHost`
 * (navigation-compose 2.8.9) never stops observing the activity for a controller it was given, so a new controller
 * per unlock would stay reachable for as long as the activity.
 *
 * It is null until [lock] has been open once. A controller restored after the activity or the process was recreated
 * gets its back stack back only when the navigation host gives it the graph; one created while locked has no graph,
 * would save no back stack, and a second recreation on the lock screen would lose the place. Not creating it until
 * then leaves the saved back stack untouched.
 */
@Composable
private fun rememberNavControllerFromFirstUnlock(lock: AppLock): NavHostController? {
    val state by lock.state.collectAsState()
    var opened by remember(lock) { mutableStateOf(false) }
    if (state == LockState.Unlocked) opened = true
    return if (opened) rememberNavController() else null
}
