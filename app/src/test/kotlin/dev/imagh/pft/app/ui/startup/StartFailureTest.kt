package dev.imagh.pft.app.ui.startup

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import dev.imagh.pft.app.data.PreMigrationBackupFailed
import dev.imagh.pft.app.data.SchemaVersionNotRecorded
import io.kotest.matchers.shouldBe
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** [StartFailure.of] turns whatever stopped the start into one of three fixed codes (slice H plan HD8). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartFailureTest {
    @Test
    fun `a failed pre-migration backup is BACKUP_FAILED`() {
        StartFailure.of(PreMigrationBackupFailed("IOException")) shouldBe StartFailure.BACKUP_FAILED
    }

    @Test
    fun `a wrong key or a damaged header, as SQLCipher reports it, is DATABASE_UNOPENABLE`() {
        StartFailure.of(SQLiteNotADatabaseException("file is not a database")) shouldBe
            StartFailure.DATABASE_UNOPENABLE
    }

    @Test
    fun `a corrupt database is DATABASE_UNOPENABLE`() {
        StartFailure.of(SQLiteDatabaseCorruptException("database disk image is malformed")) shouldBe
            StartFailure.DATABASE_UNOPENABLE
    }

    @Test
    fun `any other failure is START_FAILED`() {
        val others =
            listOf(
                IllegalStateException("migration missing"),
                RuntimeException(),
                IOException("disk"),
                // After the open, so it must not claim that nothing was updated.
                SchemaVersionNotRecorded("IOException"),
                // Other SQLite failures say nothing about the file or the key, so they must not claim it is damaged.
                SQLiteException("generic"),
                SQLiteFullException("disk is full"),
                SQLiteDiskIOException("io"),
            )

        others.map { StartFailure.of(it) } shouldBe others.map { StartFailure.START_FAILED }
    }
}
