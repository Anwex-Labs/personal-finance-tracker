package dev.imagh.pft.app.di

import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.DbKeyUnavailable
import kotlinx.coroutines.flow.StateFlow

/**
 * How [AppContainer.open] ended, as the rest of the app needs to know it: the services to use, or the
 * fail-closed reason. Only [DbKeyUnavailable] becomes a value; any other failure to open (a backup
 * that could not be made, a database SQLCipher cannot open) is thrown to every caller, and
 * `LaunchViewModel` turns it into the fail-closed screen without touching data.
 */
sealed interface AppStart {
    /**
     * The database is open; [services] is the object graph over it, [catchUpRuns] is the run counter of the
     * one foreground catch-up trigger the container built (`ForegroundCatchUp.runs`), which screens collect to
     * reload when a run wrote something, [lastRun] is how that trigger's latest run ended
     * (`ForegroundCatchUp.lastRun`), which the diagnostics screen reads, and [lock] is the process's one app lock,
     * which the UI gate asks before it shows any data.
     */
    data class Ready(
        val services: AppServices,
        val catchUpRuns: StateFlow<Int>,
        val lastRun: StateFlow<CatchUpRun?>,
        val lock: AppLock,
    ) : AppStart

    /** The database key cannot be produced; [reason] is a fixed code that is safe to show. */
    data class KeyUnavailable(
        val reason: DbKeyUnavailable.Reason,
    ) : AppStart
}
