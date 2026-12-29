package dev.imagh.pft.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.di.AppStart
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.DbKeyUnavailable
import dev.imagh.pft.app.ui.startup.StartFailure
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the app is doing at launch, as the root composable needs to draw it. */
sealed interface LaunchState {
    /** The database is opening; nothing is drawn but the canvas. */
    data object Opening : LaunchState

    /** Fail closed: the database key cannot be produced; [reason] is a fixed code safe to show. */
    data class KeyUnavailable(
        val reason: DbKeyUnavailable.Reason,
    ) : LaunchState

    /** Fail closed: the stored identity is inconsistent. Never treated as a new install. */
    data object IdentityCorrupt : LaunchState

    /** Fail closed: the start failed; [code] is a fixed code safe to show. The failure itself is not kept. */
    data class StartFailed(
        val code: StartFailure,
    ) : LaunchState

    /**
     * The database is open. [hasIdentity] is false only on a fresh install (first-run setup is due);
     * [catchUpRuns] is the foreground catch-up's run counter and [lastRun] how its latest run ended, both passed
     * on to the navigation host; [lock] is the process's app lock.
     */
    data class Ready(
        val services: AppServices,
        val hasIdentity: Boolean,
        val catchUpRuns: StateFlow<Int>,
        val lastRun: StateFlow<CatchUpRun?>,
        val lock: AppLock,
    ) : LaunchState
}

/**
 * Decides what the app opens to: it waits for [AppContainer.open], and for the open database reads
 * the current identity, mapping both to a [LaunchState].
 *
 * An inconsistent identity ([LedgerError.IdentityCorrupt]) becomes [LaunchState.IdentityCorrupt]
 * (and one `identity_corrupt` log line) instead of "no identity", so a damaged database is never
 * mistaken for a new install and set up over. Any other `Exception` from the open or from the
 * identity read becomes [LaunchState.StartFailed] with its [StartFailure] code (and one
 * `start_failed` log line); nothing else of it is kept or logged. There is no retry of the open: the
 * container keeps a failed open for the life of the process. The identity read is not kept, so a new
 * LaunchViewModel in the same process reads it again.
 *
 * The work runs on [io] rather than the main dispatcher, so a test can wait for the state from the
 * (Robolectric) main thread without deadlocking the looper.
 */
class LaunchViewModel(
    container: AppContainer,
    io: CoroutineDispatcher,
) : ViewModel() {
    private val mutableState = MutableStateFlow<LaunchState>(LaunchState.Opening)

    /** The launch state; [LaunchState.Opening] until the database has answered. */
    val state: StateFlow<LaunchState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch(io) { mutableState.value = launchState(container) }
    }

    companion object {
        /** A factory that builds the ViewModel over [container] (there is no DI framework). */
        fun factory(
            container: AppContainer,
            io: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory = viewModelFactory { initializer { LaunchViewModel(container, io) } }
    }
}

/**
 * The launch state for [container]'s one open, once it has ended: what [LaunchViewModel] publishes, and its class doc
 * says how each outcome is mapped. An `Error` is rethrown. A `CancellationException` is rethrown only when the caller's
 * own coroutine was cancelled; one thrown by the open or the identity read while the caller is still active is a failed
 * start like any other `Exception`, so the app cannot stay on [LaunchState.Opening] with nothing logged.
 */
internal suspend fun launchState(container: AppContainer): LaunchState =
    runCatching {
        when (val start = container.open()) {
            is AppStart.KeyUnavailable -> LaunchState.KeyUnavailable(start.reason)
            is AppStart.Ready -> readyOrCorrupt(start)
        }
    }.getOrElse { failure ->
        if (failure !is Exception) throw failure
        if (failure is CancellationException) currentCoroutineContext().ensureActive()
        val code = StartFailure.of(failure)
        SafeLog.event(LogEvent.StartFailed(code))
        LaunchState.StartFailed(code)
    }

private suspend fun readyOrCorrupt(start: AppStart.Ready): LaunchState =
    try {
        LaunchState.Ready(
            start.services,
            hasIdentity = start.services.identity.currentIdentity() != null,
            catchUpRuns = start.catchUpRuns,
            lastRun = start.lastRun,
            lock = start.lock,
        )
    } catch (_: LedgerError.IdentityCorrupt) {
        SafeLog.event(LogEvent.IdentityCorrupt)
        LaunchState.IdentityCorrupt
    }
