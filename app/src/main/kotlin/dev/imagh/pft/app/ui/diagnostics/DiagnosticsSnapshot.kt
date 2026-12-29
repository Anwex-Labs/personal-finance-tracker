package dev.imagh.pft.app.ui.diagnostics

import dev.imagh.pft.app.data.diagnostics.DiagnosticsCounts
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability

/**
 * One read of what the diagnostics screen shows (slice H, plan HD9), as [DiagnosticsReads] reads it: **numbers,
 * versions and fixed codes only** (SEC-5). No name, amount, id, path, transaction date or error text has a place here,
 * so nothing on the screen can leak one. Keep it that way when adding a value: the only strings are versions.
 *
 * @property versionName the app's version name, from the package.
 * @property versionCode the app's version code, from the package.
 * @property buildKind whether this is a release or a debug build.
 * @property schemaVersion the schema version this build expects (`PftDatabase.VERSION`).
 * @property openSchemaVersion the schema version the open database carries; it must equal [schemaVersion].
 * @property encrypted whether the database file is encrypted, from its header: true, false for a plain SQLite file,
 *   or **null when the header could not be read**. Only true may be shown as encrypted.
 * @property cipherVersion SQLCipher's library version as the open database reports it, or null when it reports none.
 *   A version only: it says nothing about the file (see [encrypted]).
 * @property sqliteVersion SQLite's version as the open database reports it.
 * @property databaseBytes the size of `pft.db` itself in bytes, **without its `-wal` file**, so it is not all the
 *   space the data takes (the screen must label it so); 0 if there is no file.
 * @property safetyCopies how many pre-migration copies are kept.
 * @property newestSafetyCopyVersion the newest copy's schema version (0 when that was unknown at the time), or null
 *   with no copy.
 * @property counts the rows of each kind.
 * @property breakdownMismatches live transactions that have no live item, or whose live items do not add up to
 *   their amount; 0 unless something is wrong.
 * @property lastRun the latest recurring check since the app started, or null when none has run.
 * @property lockAfter the "Lock after" choice in force.
 * @property deviceCredential whether the phone can authenticate its user.
 */
data class DiagnosticsSnapshot(
    val versionName: String,
    val versionCode: Long,
    val buildKind: BuildKind,
    val schemaVersion: Int,
    val openSchemaVersion: Int,
    val encrypted: Boolean?,
    val cipherVersion: String?,
    val sqliteVersion: String,
    val databaseBytes: Long,
    val safetyCopies: Int,
    val newestSafetyCopyVersion: Int?,
    val counts: DiagnosticsCounts,
    val breakdownMismatches: Int,
    val lastRun: CatchUpRun?,
    val lockAfter: AutoLockTimeout,
    val deviceCredential: Availability,
)

/** Which build of the app is running. */
enum class BuildKind {
    /** A release build. */
    RELEASE,

    /** A debuggable build. */
    DEBUG,
}
