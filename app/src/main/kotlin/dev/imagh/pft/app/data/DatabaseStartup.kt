package dev.imagh.pft.app.data

import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.security.DbKeyUnavailable
import java.time.Duration

/**
 * How opening the app database ended, as the UI needs to know it.
 *
 * [KeyUnavailable] is the fail-closed outcome (plan decision 9): the database key cannot be
 * produced, so the app shows `DataUnavailableScreen` and does nothing else: no new key, no new
 * database over existing data, no file deleted. Any other failure (a backup that could not be made,
 * a database SQLCipher cannot open, a schema version that could not be recorded after the open) is not
 * caught here: it reaches `LaunchViewModel` through `AppContainer.open` and ends on the same screen with
 * a fixed code, nothing deleted or replaced.
 */
sealed interface DatabaseStartup {
    /** The database is open and migrated. */
    data class Ready(
        val database: PftDatabase,
    ) : DatabaseStartup

    /** The key cannot be produced; [reason] is a fixed code that is safe to show. */
    data class KeyUnavailable(
        val reason: DbKeyUnavailable.Reason,
    ) : DatabaseStartup

    companion object {
        /**
         * Opens the database with [factory], turning a [DbKeyUnavailable] into [KeyUnavailable].
         *
         * Each outcome writes one [LogEvent] through [SafeLog]: [LogEvent.DbOpened] with the schema
         * version and how long the open took, or [LogEvent.DbKeyUnavailable] with the reason code.
         * Nothing else about the open is logged (no path, no key, no exception text).
         */
        fun open(factory: DatabaseFactory): DatabaseStartup {
            val started = System.nanoTime()
            return try {
                val database = factory.open()
                SafeLog.event(LogEvent.DbOpened(PftDatabase.VERSION, Duration.ofNanos(System.nanoTime() - started)))
                Ready(database)
            } catch (e: DbKeyUnavailable) {
                SafeLog.event(LogEvent.DbKeyUnavailable(e.reason))
                KeyUnavailable(e.reason)
            }
        }
    }
}
