package dev.imagh.pft.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import dev.imagh.pft.app.data.account.AccountDao
import dev.imagh.pft.app.data.account.AccountEntity
import dev.imagh.pft.app.data.audit.AuditDao
import dev.imagh.pft.app.data.audit.AuditEntryEntity
import dev.imagh.pft.app.data.budget.BudgetCategoryEntity
import dev.imagh.pft.app.data.budget.BudgetDao
import dev.imagh.pft.app.data.budget.BudgetEntity
import dev.imagh.pft.app.data.budget.BudgetRevisionDao
import dev.imagh.pft.app.data.budget.BudgetRevisionEntity
import dev.imagh.pft.app.data.budget.BudgetTagEntity
import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.app.data.category.CategoryDao
import dev.imagh.pft.app.data.category.CategoryEntity
import dev.imagh.pft.app.data.diagnostics.DiagnosticsDao
import dev.imagh.pft.app.data.goal.GoalDao
import dev.imagh.pft.app.data.goal.GoalEntity
import dev.imagh.pft.app.data.identity.DeviceEntity
import dev.imagh.pft.app.data.identity.IdentityDao
import dev.imagh.pft.app.data.identity.UserProfileEntity
import dev.imagh.pft.app.data.loan.LoanDao
import dev.imagh.pft.app.data.loan.LoanEntity
import dev.imagh.pft.app.data.recurring.RecurringOccurrenceDao
import dev.imagh.pft.app.data.recurring.RecurringOccurrenceEntity
import dev.imagh.pft.app.data.recurring.RecurringRuleDao
import dev.imagh.pft.app.data.recurring.RecurringRuleEntity
import dev.imagh.pft.app.data.recurring.RecurringRuleTagEntity
import dev.imagh.pft.app.data.settings.AppSettingDao
import dev.imagh.pft.app.data.settings.AppSettingEntity
import dev.imagh.pft.app.data.tag.TagDao
import dev.imagh.pft.app.data.tag.TagEntity
import dev.imagh.pft.app.data.transaction.LedgerTransactionEntity
import dev.imagh.pft.app.data.transaction.TransactionDao
import dev.imagh.pft.app.data.transaction.TransactionFtsEntity
import dev.imagh.pft.app.data.transaction.TransactionLineDao
import dev.imagh.pft.app.data.transaction.TransactionLineEntity
import dev.imagh.pft.app.data.transaction.TransactionLineFtsEntity
import dev.imagh.pft.app.data.transaction.TransactionLineTagEntity
import dev.imagh.pft.app.data.transaction.TransactionQueryDao

/**
 * The app's Room database, `pft.db` (plan §4). Version 1 holds the identity, settings and audit
 * tables, version 2 adds `account` (slice B1), version 3 adds `category` (slice B3), version 4 adds `tag`
 * (slice B5) and version 5 adds `ledger_transaction`, `transaction_line` and `transaction_line_tag` (slice
 * C1c), version 6 adds the full-text indexes `transaction_fts` and `transaction_line_fts` (slice C3b) and
 * version 7 adds `budget`, `budget_category`, `budget_tag`, `budget_revision` and `budget_transaction`
 * (slice D3), version 8 adds `recurring_rule`, `recurring_rule_tag` and `recurring_occurrence` (slice E3) and
 * version 9 adds `loan` and the loan link columns of `ledger_transaction` and `recurring_rule` (slice F2) and
 * version 10 adds `recurring_rule.anchor_day`, the real day of a loan's EMI rule whose start was clamped to a short
 * month's last day (slice F5d) and version 11 adds `goal` and the goal link column of `ledger_transaction` (slice
 * G2); each later slice adds its tables through its own migration and a migration test.
 *
 * Schemas are exported to `app/schemas/` and committed. **Build it only with [create]** (production
 * and tests alike), which is `internal` to the app module: the only production caller is
 * [DatabaseFactory], so no other code can build an unkeyed (plaintext) database. It adds the
 * migrations and the callback that installs and repairs the audit triggers, so the audit trail
 * cannot end up unprotected. In the app the file is encrypted:
 * [DatabaseFactory] passes SQLCipher's open-helper factory to [create]. Tests use the framework's
 * SQLite in memory (Robolectric), and the instrumented `EncryptedDatabaseTest` covers SQLCipher.
 */
@Database(
    entities = [
        UserProfileEntity::class,
        DeviceEntity::class,
        AppSettingEntity::class,
        AuditEntryEntity::class,
        AccountEntity::class,
        CategoryEntity::class,
        TagEntity::class,
        LedgerTransactionEntity::class,
        TransactionLineEntity::class,
        TransactionLineTagEntity::class,
        TransactionFtsEntity::class,
        TransactionLineFtsEntity::class,
        BudgetEntity::class,
        BudgetCategoryEntity::class,
        BudgetTagEntity::class,
        BudgetRevisionEntity::class,
        BudgetTransactionEntity::class,
        RecurringRuleEntity::class,
        RecurringRuleTagEntity::class,
        RecurringOccurrenceEntity::class,
        LoanEntity::class,
        GoalEntity::class,
    ],
    version = PftDatabase.VERSION,
    exportSchema = true,
)
// A Room @Database declares one abstract DAO accessor per DAO; with budgets (v7) that was already past
// detekt's per-class function cap (11). This is a framework requirement, not a design smell: each accessor is
// a one-line binding with no logic, so the rule is suppressed here (as Migrations suppresses MagicNumber).
@Suppress("TooManyFunctions")
abstract class PftDatabase : RoomDatabase() {
    companion object {
        /** The current schema version; bump it with a migration in [Migrations] and a migration test. */
        const val VERSION = 11

        /** The database file name. */
        const val NAME = "pft.db"

        /**
         * The one way to build a [PftDatabase]. Registers [Migrations.ALL] and the audit-trigger
         * callback ([AuditTriggers.callback]). `internal` on purpose: with a null [openHelperFactory]
         * the database is plaintext, so only [DatabaseFactory] (and the app's tests) may call it.
         *
         * @param name the database file, or null for an in-memory database (tests).
         * @param openHelperFactory a custom open helper, SQLCipher's in the app ([DatabaseFactory]);
         *   null uses the framework's.
         */
        internal fun create(
            context: Context,
            name: String? = NAME,
            openHelperFactory: SupportSQLiteOpenHelper.Factory? = null,
        ): PftDatabase = build(context, PftDatabase::class.java, name, openHelperFactory)

        /** [create] for a subclass (the tests' `SampleDatabase`), with the same migrations and triggers. */
        internal fun <T : PftDatabase> build(
            context: Context,
            databaseClass: Class<T>,
            name: String?,
            openHelperFactory: SupportSQLiteOpenHelper.Factory?,
        ): T {
            val appContext = context.applicationContext
            val builder =
                if (name == null) {
                    Room.inMemoryDatabaseBuilder(appContext, databaseClass)
                } else {
                    Room.databaseBuilder(appContext, databaseClass, name)
                }
            if (openHelperFactory != null) builder.openHelperFactory(openHelperFactory)
            Migrations.ALL.forEach { builder.addMigrations(it) }
            return builder.addCallback(AuditTriggers.callback).build()
        }
    }

    /** Users and devices. */
    abstract fun identityDao(): IdentityDao

    /** The audit trail (insert and select only). */
    abstract fun auditDao(): AuditDao

    /** Runtime settings. */
    abstract fun appSettingDao(): AppSettingDao

    /** Accounts (schema v2). */
    abstract fun accountDao(): AccountDao

    /** Categories (schema v3). */
    abstract fun categoryDao(): CategoryDao

    /** Tags (schema v4). */
    abstract fun tagDao(): TagDao

    /** Transactions (schema v5). */
    abstract fun transactionDao(): TransactionDao

    /** Transaction lines and their tag rows (schema v5). */
    abstract fun transactionLineDao(): TransactionLineDao

    /** The filter, month, search and balance reads over the transaction tables (no schema of its own). */
    abstract fun transactionQueryDao(): TransactionQueryDao

    /** Budgets and their scope join rows (schema v7). */
    abstract fun budgetDao(): BudgetDao

    /** Budget limit revisions (schema v7). */
    abstract fun budgetRevisionDao(): BudgetRevisionDao

    /** Recurring rules and their tag rows (schema v8). */
    abstract fun recurringRuleDao(): RecurringRuleDao

    /** Recurring occurrences (schema v8). */
    abstract fun recurringOccurrenceDao(): RecurringOccurrenceDao

    /** Loans (schema v9). */
    abstract fun loanDao(): LoanDao

    /** Goals (schema v11). */
    abstract fun goalDao(): GoalDao

    /** The row counts and versions of the diagnostics screen: reads only, over no table of its own. */
    abstract fun diagnosticsDao(): DiagnosticsDao
}
