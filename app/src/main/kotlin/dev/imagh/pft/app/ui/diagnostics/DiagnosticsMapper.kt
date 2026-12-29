package dev.imagh.pft.app.ui.diagnostics

import android.content.res.Resources
import dev.imagh.pft.R
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.ui.settings.lockLabelRes
import java.text.NumberFormat
import java.time.format.DateTimeFormatter

private const val BYTES_PER_MEGABYTE = 1_000_000.0

/**
 * Puts a [DiagnosticsSnapshot] into the screen's sections (slice H, plan HD9 and its mockup): App, Database, Records,
 * Integrity, Last recurring check and Lock, in that order. Pure: it needs no resources, locale or clock, which
 * [text] takes when a value is drawn.
 */
internal object DiagnosticsMapper {
    /** The screen's sections for [snapshot]. */
    fun groups(snapshot: DiagnosticsSnapshot): List<DiagnosticsGroup> =
        listOf(
            app(snapshot),
            database(snapshot),
            records(snapshot),
            integrity(snapshot),
            recurring(snapshot),
            lock(snapshot),
        )

    private fun app(snapshot: DiagnosticsSnapshot): DiagnosticsGroup {
        val build =
            when (snapshot.buildKind) {
                BuildKind.RELEASE -> R.string.diagnostics_build_release
                BuildKind.DEBUG -> R.string.diagnostics_build_debug
            }
        val version =
            DiagnosticsValue.Words(
                R.string.settings_version_value,
                DiagnosticsValue.Version(snapshot.versionName),
                snapshot.versionCode,
            )
        return DiagnosticsGroup(
            R.string.diagnostics_group_app,
            listOf(
                DiagnosticsRow(R.string.settings_version, version),
                DiagnosticsRow(R.string.diagnostics_build, DiagnosticsValue.Words(build)),
            ),
        )
    }

    private fun database(snapshot: DiagnosticsSnapshot): DiagnosticsGroup {
        val schema =
            DiagnosticsValue.Words(
                R.string.diagnostics_schema_value,
                snapshot.schemaVersion,
                snapshot.openSchemaVersion,
            )
        return DiagnosticsGroup(
            R.string.diagnostics_group_database,
            listOf(
                DiagnosticsRow(
                    R.string.diagnostics_schema,
                    schema,
                    warning = snapshot.schemaVersion != snapshot.openSchemaVersion,
                ),
                encryption(snapshot.encrypted, snapshot.cipherVersion),
                DiagnosticsRow(R.string.diagnostics_sqlite, DiagnosticsValue.Version(snapshot.sqliteVersion)),
                DiagnosticsRow(R.string.diagnostics_file_size, DiagnosticsValue.Megabytes(snapshot.databaseBytes)),
                DiagnosticsRow(R.string.diagnostics_safety_copies, safetyCopies(snapshot)),
            ),
        )
    }

    /**
     * Only [encrypted] true, which comes from the file's header, ever reads as encrypted; the library's
     * [cipherVersion] is named beside it and decides nothing. SQLCipher reports it as "4.17.0 community", of which
     * the number is shown.
     */
    private fun encryption(
        encrypted: Boolean?,
        cipherVersion: String?,
    ): DiagnosticsRow {
        val number = cipherVersion?.trim()?.substringBefore(' ')
        val value =
            when {
                encrypted == null -> DiagnosticsValue.Words(R.string.diagnostics_unknown)
                !encrypted -> DiagnosticsValue.Words(R.string.diagnostics_not_encrypted)
                number.isNullOrEmpty() -> DiagnosticsValue.Words(R.string.diagnostics_encrypted)
                else ->
                    DiagnosticsValue.Words(R.string.diagnostics_sqlcipher, DiagnosticsValue.Version(number))
            }
        return DiagnosticsRow(R.string.diagnostics_encryption, value, warning = encrypted != true)
    }

    private fun safetyCopies(snapshot: DiagnosticsSnapshot): DiagnosticsValue {
        val count = DiagnosticsValue.Count(snapshot.safetyCopies)
        return when (val newest = snapshot.newestSafetyCopyVersion) {
            null -> count
            0 -> DiagnosticsValue.Words(R.string.diagnostics_safety_copies_newest_unknown, count)
            else -> DiagnosticsValue.Words(R.string.diagnostics_safety_copies_newest, count, newest)
        }
    }

    private fun records(snapshot: DiagnosticsSnapshot): DiagnosticsGroup {
        val counts = snapshot.counts
        return DiagnosticsGroup(
            R.string.diagnostics_group_records,
            listOf(
                R.string.diagnostics_accounts to counts.accounts,
                R.string.diagnostics_categories to counts.categories,
                R.string.diagnostics_tags to counts.tags,
                R.string.diagnostics_transactions to counts.transactions,
                R.string.diagnostics_deleted_transactions to counts.deletedTransactions,
                R.string.diagnostics_transaction_lines to counts.transactionLines,
                R.string.diagnostics_budgets to counts.budgets,
                R.string.diagnostics_recurring_rules to counts.recurringRules,
                R.string.diagnostics_recurring_dates to counts.recurringDates,
                R.string.diagnostics_loans to counts.loans,
                R.string.diagnostics_goals to counts.goals,
                R.string.diagnostics_audit_entries to counts.auditEntries,
                R.string.diagnostics_users to counts.users,
                R.string.diagnostics_devices to counts.devices,
            ).map { (label, count) -> DiagnosticsRow(label, DiagnosticsValue.Count(count)) },
        )
    }

    private fun integrity(snapshot: DiagnosticsSnapshot) =
        DiagnosticsGroup(
            R.string.diagnostics_group_integrity,
            listOf(
                DiagnosticsRow(
                    R.string.diagnostics_mismatches,
                    DiagnosticsValue.Count(snapshot.breakdownMismatches),
                    warning = snapshot.breakdownMismatches > 0,
                ),
            ),
        )

    /** A run that failed as a whole has four zero counts that say nothing, so they are left out. */
    private fun recurring(snapshot: DiagnosticsSnapshot): DiagnosticsGroup {
        val run = snapshot.lastRun
        val rows =
            if (run == null) {
                listOf(
                    DiagnosticsRow(R.string.diagnostics_time, DiagnosticsValue.Words(R.string.diagnostics_not_run)),
                )
            } else {
                val time =
                    run.at?.let(DiagnosticsValue::TimeOfDay)
                        ?: DiagnosticsValue.Words(R.string.diagnostics_unknown)
                val outcome =
                    if (run.failed) {
                        listOf(
                            DiagnosticsRow(
                                R.string.diagnostics_failed,
                                DiagnosticsValue.Words(R.string.diagnostics_check_failed),
                                warning = true,
                            ),
                        )
                    } else {
                        listOf(
                            DiagnosticsRow(R.string.diagnostics_added, DiagnosticsValue.Count(run.created)),
                            DiagnosticsRow(R.string.diagnostics_waiting, DiagnosticsValue.Count(run.pending)),
                            DiagnosticsRow(R.string.diagnostics_blocked, DiagnosticsValue.Count(run.blocked)),
                            DiagnosticsRow(
                                R.string.diagnostics_failed,
                                DiagnosticsValue.Count(run.failedRules),
                                warning = run.failedRules > 0,
                            ),
                        )
                    }
                val took =
                    DiagnosticsValue.Words(
                        R.string.diagnostics_milliseconds,
                        DiagnosticsValue.Count(run.took.toMillis().toInt()),
                    )
                listOf(DiagnosticsRow(R.string.diagnostics_time, time)) + outcome +
                    DiagnosticsRow(R.string.diagnostics_took, took)
            }
        return DiagnosticsGroup(R.string.diagnostics_group_recurring, rows)
    }

    private fun lock(snapshot: DiagnosticsSnapshot): DiagnosticsGroup {
        val screenLock =
            when (snapshot.deviceCredential) {
                Availability.AVAILABLE -> R.string.diagnostics_screen_lock_set
                Availability.UNAVAILABLE -> R.string.diagnostics_screen_lock_not_set
            }
        return DiagnosticsGroup(
            R.string.diagnostics_group_lock,
            listOf(
                DiagnosticsRow(
                    R.string.settings_lock_after,
                    DiagnosticsValue.Words(lockLabelRes(snapshot.lockAfter)),
                ),
                DiagnosticsRow(
                    R.string.diagnostics_screen_lock,
                    DiagnosticsValue.Words(screenLock),
                    warning = snapshot.deviceCredential != Availability.AVAILABLE,
                ),
            ),
        )
    }
}

/**
 * This value in words: numbers in the locale of [resources], and a time of day as [time] writes it (which carries
 * the zone and the phone's 12 or 24 hour clock).
 */
fun DiagnosticsValue.text(
    resources: Resources,
    time: DateTimeFormatter,
): String {
    val locale = resources.configuration.locales[0]
    return when (this) {
        is DiagnosticsValue.Version -> version
        is DiagnosticsValue.Words -> {
            val filled = { arg: Any? -> if (arg is DiagnosticsValue) arg.text(resources, time) else arg }
            // A placeholder a string does not have is ignored, so one call serves none, one or two.
            resources.getString(id, filled(first), filled(second))
        }
        is DiagnosticsValue.Count -> NumberFormat.getIntegerInstance(locale).format(count.toLong())
        is DiagnosticsValue.Megabytes -> {
            val oneDecimal =
                NumberFormat.getNumberInstance(locale).apply {
                    minimumFractionDigits = 1
                    maximumFractionDigits = 1
                }
            resources.getString(R.string.diagnostics_megabytes, oneDecimal.format(bytes / BYTES_PER_MEGABYTE))
        }
        is DiagnosticsValue.TimeOfDay -> time.format(at)
    }
}
