package dev.imagh.pft.app.data.diagnostics

import androidx.room.Dao
import androidx.room.Query
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The reads behind the diagnostics screen (slice H, plan HD10): reads only, over no table of its own, so it has no
 * entity and no schema. The SQL is constant and takes no argument.
 */
@Dao
interface DiagnosticsDao {
    /**
     * Every row count in one statement, so the numbers describe one moment. [DiagnosticsCounts] says what "live"
     * means; an item and a recurring date are joined to their parent because deleting the parent leaves them as
     * they were.
     */
    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM account WHERE deleted_at IS NULL) AS accounts, " +
            "(SELECT COUNT(*) FROM category WHERE deleted_at IS NULL) AS categories, " +
            "(SELECT COUNT(*) FROM tag WHERE deleted_at IS NULL) AS tags, " +
            "(SELECT COUNT(*) FROM ledger_transaction WHERE deleted_at IS NULL) AS transactions, " +
            "(SELECT COUNT(*) FROM ledger_transaction WHERE deleted_at IS NOT NULL) AS deletedTransactions, " +
            "(SELECT COUNT(*) FROM transaction_line l JOIN ledger_transaction t ON t.id = l.transaction_id " +
            "WHERE l.deleted_at IS NULL AND t.deleted_at IS NULL) AS transactionLines, " +
            "(SELECT COUNT(*) FROM budget WHERE deleted_at IS NULL) AS budgets, " +
            "(SELECT COUNT(*) FROM recurring_rule WHERE deleted_at IS NULL) AS recurringRules, " +
            "(SELECT COUNT(*) FROM recurring_occurrence o JOIN recurring_rule r ON r.id = o.rule_id " +
            "WHERE o.deleted_at IS NULL AND r.deleted_at IS NULL) AS recurringDates, " +
            "(SELECT COUNT(*) FROM loan WHERE deleted_at IS NULL) AS loans, " +
            "(SELECT COUNT(*) FROM goal WHERE deleted_at IS NULL) AS goals, " +
            "(SELECT COUNT(*) FROM audit_entry) AS auditEntries, " +
            "(SELECT COUNT(*) FROM user_profile) AS users, " +
            "(SELECT COUNT(*) FROM device) AS devices",
    )
    suspend fun counts(): DiagnosticsCounts

    /** The version of the SQLite library that opened the database, asked of it rather than assumed. */
    @Query("SELECT sqlite_version()")
    suspend fun sqliteVersion(): String
}

/**
 * SQLCipher's version as [database] reports it, or null when it reports none or a blank one (a plain SQLite library
 * ignores the pragma and answers no row). It is a version string only: **it does not say the file is encrypted**,
 * because SQLCipher answers it on a plaintext file too. [isEncryptedDatabaseFile] says that (HD10).
 *
 * It is not a [DiagnosticsDao] method because Room's `@Query` takes no `PRAGMA`. The statement is a constant with no
 * argument, so there is nothing to inject.
 */
fun cipherVersion(database: SupportSQLiteDatabase): String? =
    database.query("PRAGMA cipher_version").use { row ->
        if (row.moveToFirst()) row.getString(0)?.takeIf { it.isNotBlank() } else null
    }
