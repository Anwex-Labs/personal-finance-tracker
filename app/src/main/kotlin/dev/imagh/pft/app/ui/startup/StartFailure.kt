package dev.imagh.pft.app.ui.startup

import android.database.sqlite.SQLiteDatabaseCorruptException
import dev.imagh.pft.app.data.PreMigrationBackupFailed
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException

/**
 * Why the start failed, when it is not the database key or the identity (slice H plan HD8). The name is the fixed code
 * the fail-closed screen shows and `start_failed` logs, so a failure reaches either as one of these and never as its
 * class, message or cause.
 */
enum class StartFailure {
    /** The safety copy before a migration could not be made, so the database was not opened. */
    BACKUP_FAILED,

    /** SQLite could not read the file: damaged, or not keyed by this key. */
    DATABASE_UNOPENABLE,

    /** Anything else. */
    START_FAILED,
    ;

    companion object {
        /**
         * The code for [failure]. SQLCipher reports a wrong key or a damaged header as [SQLiteNotADatabaseException]
         * and damage found later as [SQLiteDatabaseCorruptException] (its native error mapping). Other SQLite failures,
         * such as a full disk, say nothing about the file or the key, so they are [START_FAILED].
         */
        fun of(failure: Exception): StartFailure =
            when (failure) {
                is PreMigrationBackupFailed -> BACKUP_FAILED
                is SQLiteNotADatabaseException, is SQLiteDatabaseCorruptException -> DATABASE_UNOPENABLE
                else -> START_FAILED
            }
    }
}
