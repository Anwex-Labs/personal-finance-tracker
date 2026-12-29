package dev.imagh.pft.app.ui.diagnostics

import android.content.Context
import android.content.pm.ApplicationInfo
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackup
import dev.imagh.pft.app.data.diagnostics.DiagnosticsCounts
import dev.imagh.pft.app.data.diagnostics.cipherVersion
import dev.imagh.pft.app.data.diagnostics.isEncryptedDatabaseFile
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reads what the diagnostics screen shows (slice H, plan HD9, HD10). **It only reads**: nothing is written, so there
 * is no audit entry, and nothing is logged.
 *
 * Where each part is read, in this order:
 * - the database parts (versions, counts and the mismatch count) in one transaction, on Room's transaction thread,
 *   so they describe one moment;
 * - the package's facts and the app's own files (the database file's header and size, the safety copies) on [io];
 * - the lock's two values and the last catch-up run on the caller's thread. Call [read] from the main thread, where
 *   [AppLock] wants to be asked.
 *
 * @param services the open object graph, for its transaction runner.
 * @param database the open database the services are built over.
 * @param context for the package's facts and the app's own files; only sizes, version numbers and whether the
 *   database file has SQLite's plain header are taken from them.
 * @param lock the process's app lock.
 * @param lastRun how the latest foreground catch-up ended (`ForegroundCatchUp.lastRun`); its value is read each time.
 * @param io where the package and the files are read; a test passes its own.
 */
class DiagnosticsReads(
    private val services: AppServices,
    private val database: PftDatabase,
    private val context: Context,
    private val lock: AppLock,
    private val lastRun: StateFlow<CatchUpRun?>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * Everything the screen shows, as it is now. A database that cannot be read throws, as any read does.
     */
    suspend fun read(): DiagnosticsSnapshot {
        val stored = services.runner.inTransaction { readDatabase() }
        val app = withContext(io) { readApp() }
        return DiagnosticsSnapshot(
            versionName = app.versionName,
            versionCode = app.versionCode,
            buildKind = app.buildKind,
            schemaVersion = PftDatabase.VERSION,
            openSchemaVersion = stored.schemaVersion,
            encrypted = app.encrypted,
            cipherVersion = stored.cipherVersion,
            sqliteVersion = stored.sqliteVersion,
            databaseBytes = app.databaseBytes,
            safetyCopies = app.safetyCopyVersions.size,
            newestSafetyCopyVersion = app.safetyCopyVersions.firstOrNull(),
            counts = stored.counts,
            breakdownMismatches = stored.breakdownMismatches,
            lastRun = lastRun.value,
            lockAfter = lock.lockAfter,
            deviceCredential = lock.currentAvailability(),
        )
    }

    private suspend fun readDatabase(): Stored =
        Stored(
            schemaVersion = database.openHelper.readableDatabase.version,
            cipherVersion = cipherVersion(database.openHelper.readableDatabase),
            sqliteVersion = database.diagnosticsDao().sqliteVersion(),
            counts = database.diagnosticsDao().counts(),
            breakdownMismatches = database.transactionLineDao().breakdownMismatchCount(),
        )

    /** Blocking reads of the package and the app's files; call it on [io]. */
    private fun readApp(): OnPhone {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val databaseFile = context.getDatabasePath(PftDatabase.NAME)
        return OnPhone(
            versionName = installed.versionName.orEmpty(),
            versionCode = installed.longVersionCode,
            buildKind = if (debuggable) BuildKind.DEBUG else BuildKind.RELEASE,
            encrypted = isEncryptedDatabaseFile(databaseFile),
            databaseBytes = databaseFile.length(),
            safetyCopyVersions =
                PreMigrationBackup.versionsIn(File(context.noBackupFilesDir, PreMigrationBackup.DIR_NAME)),
        )
    }

    /** What one transaction read from the database. */
    private data class Stored(
        val schemaVersion: Int,
        val cipherVersion: String?,
        val sqliteVersion: String,
        val counts: DiagnosticsCounts,
        val breakdownMismatches: Int,
    )

    /** What the package and the app's files say. */
    private data class OnPhone(
        val versionName: String,
        val versionCode: Long,
        val buildKind: BuildKind,
        val encrypted: Boolean?,
        val databaseBytes: Long,
        val safetyCopyVersions: List<Int>,
    )
}
