package dev.imagh.pft.app.di

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ProcessLifecycleOwner
import dev.imagh.pft.app.data.DatabaseFactory
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.recurring.ForegroundCatchUp
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.DeviceAuthenticator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.time.Clock

/**
 * The process-wide owner of *when* the encrypted database opens (the services are [AppServices]).
 * `PftApplication` holds the one instance; the UI ([dev.imagh.pft.app.ui.LaunchViewModel]) and, later,
 * M1b's SMS receiver ask it for the services through [open].
 *
 * Constructing it opens nothing. [open] guarantees:
 * - **off the caller's thread:** the open runs on [io] (SQLCipher's key derivation, the backup copy and
 *   any migration take a moment), never on the main thread, and the caller suspends rather than blocks;
 * - **once:** the first call starts the open and every caller, concurrent or later, shares its one
 *   result (the same [AppServices] instance);
 * - **independent of any one caller:** the open belongs to the container, not to the first caller's
 *   coroutine, so a caller that is cancelled (a screen closed mid-open) does not abort it for the others;
 * - **one app lock, owned here:** once the services exist the container reads the stored "Lock after" choice (on
 *   [io]), builds the one [AppLock] of the process, hands it to `attachLock` and surfaces it on [AppStart.Ready.lock].
 *   It lives as long as the process, so recreating an activity never relocks;
 * - **one background writer, gated on that lock:** the container builds the one [ForegroundCatchUp] of the process
 *   and only the lock starts it, so nothing is written while the app is locked. Its `runs` counter is surfaced on
 *   [AppStart.Ready.catchUpRuns] for the screens that reload on it, and its latest run on [AppStart.Ready.lastRun]
 *   for diagnostics;
 * - **fail closed:** a key that cannot be produced is the value [AppStart.KeyUnavailable]; any other
 *   failure is rethrown to every caller, and nothing is cached as [AppStart.Ready]. The container never
 *   retries, so a failed start cannot create a second database over the first attempt.
 *
 * @param openDatabase opens the database. The app passes the real factory ([forApp]); it is a function,
 *   not an interface, as a test seam for a slow open and for a key that is unavailable. It is called
 *   on [io], at most once.
 * @param baseClock the clock the services are built on, truncated to whole milliseconds (the A4a
 *   criterion); tests pass a fixed clock.
 * @param io where the open runs.
 * @param attachLock registers the app lock the container builds once the services exist: the app adds it to the
 *   process lifecycle ([attachToProcessLifecycle]). It is a function, not an interface, as a test seam: **every test
 *   that builds a container passes its own** (a no-op, or one that captures the lock), so no test leaves an observer,
 *   and through it a background writer, on the process. Called once, on [io], only when the open produced services;
 *   never for an unavailable key or a failed open.
 * @param availability whether the phone can authenticate now; the lock asks it ([AppLock]). The app passes its
 *   [DeviceAuthenticator] ([forApp]). The default says it cannot, so a container built without one never unlocks
 *   (fail closed).
 * @param elapsedRealtime the lock's ticker: milliseconds since boot, counting deep sleep, never the wall clock.
 */
class AppContainer(
    private val openDatabase: () -> DatabaseStartup,
    private val baseClock: Clock = Clock.systemUTC(),
    io: CoroutineDispatcher = Dispatchers.IO,
    private val attachLock: (AppLock) -> Unit = ::attachToProcessLifecycle,
    private val availability: () -> Availability = { Availability.UNAVAILABLE },
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    // Process-scoped and never cancelled: the open must outlive any one caller. SupervisorJob so a
    // failed open reaches callers through await() and nothing else.
    private val scope = CoroutineScope(SupervisorJob() + io)

    // The lock once the open has built it, for [lockNow], which cannot wait for [open].
    @Volatile private var builtLock: AppLock? = null

    // `lazy` is synchronized, so concurrent first callers start exactly one open.
    private val opening: Deferred<AppStart> by lazy {
        scope.async {
            when (val started = openDatabase()) {
                is DatabaseStartup.Ready -> {
                    val services = AppServices(started.database, EpochMillis.clock(baseClock))
                    val timeout = AutoLockTimeout.parse(services.settings.get(AutoLockTimeout.SETTING_KEY))
                    val catchUp = ForegroundCatchUp(services.recurringCatchUp, services.identity, scope)
                    val lock = AppLock(availability, elapsedRealtime, timeout, onForegroundUnlocked = catchUp::start)
                    builtLock = lock
                    attachLock(lock)
                    AppStart.Ready(services, catchUp.runs, catchUp.lastRun, lock)
                }
                is DatabaseStartup.KeyUnavailable -> AppStart.KeyUnavailable(started.reason)
            }
        }
    }

    /**
     * Opens the database on the first call and returns the shared result; later and concurrent calls
     * return the same one.
     *
     * @throws Exception whatever the open threw other than a key failure (for example
     *   `PreMigrationBackupFailed`); every caller gets it and nothing is deleted or replaced.
     */
    suspend fun open(): AppStart = opening.await()

    /**
     * Locks the app before it returns, if the lock exists ([AppLock.lock]). It opens nothing and never waits: a lock
     * not built yet needs nothing, because it starts locked. For quick add, which must close the app before the process
     * hears that it is in the foreground again. Call it on the main thread.
     */
    fun lockNow() {
        builtLock?.lock()
    }

    companion object {
        /**
         * The app's container: the real encrypted database, `pft.db`, opened on first [open], and a lock that asks
         * [authenticator] whether the phone can authenticate.
         */
        fun forApp(
            context: Context,
            authenticator: DeviceAuthenticator,
        ): AppContainer {
            val app = context.applicationContext
            return AppContainer(
                openDatabase = { DatabaseStartup.open(DatabaseFactory.forApp(app)) },
                availability = { authenticator.availability(app) },
            )
        }
    }
}

/**
 * The container's default `attachLock`: registers [lock] on the process lifecycle, so it sees every trip to the
 * background and back. `ProcessLifecycleOwner` accepts observers on the main thread only and the container calls this
 * from its IO scope, so the registration is posted to the main looper. A lifecycle replays `ON_START` to an observer
 * added after the process started, so the lock learns it is in the foreground without a separate trigger.
 *
 * A test must never reach this: it would leave a real observer on a process-wide singleton which, once unlocked,
 * writes to a database a later test has closed (the hang in the digest's `testing.md`). Tests pass their own
 * `attachLock`.
 */
internal fun attachToProcessLifecycle(lock: AppLock) {
    Handler(Looper.getMainLooper()).post { ProcessLifecycleOwner.get().lifecycle.addObserver(lock) }
}
