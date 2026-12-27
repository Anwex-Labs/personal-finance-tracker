package dev.imagh.pft.app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every schema migration of [PftDatabase], in version order. Each slice that bumps
 * [PftDatabase.VERSION] adds its `MIGRATION_n_n+1` here and to [ALL] (plan §4), together with a
 * `migrateNToN+1` test; `MigrationTest` fails if a step is missing or out of order, and checks after
 * every migration that the audit trail and its triggers survived.
 *
 * Migrations are forward-only and use SQL only (no core code, which may change after the
 * migration shipped). A migration that rebuilds `audit_entry` must re-create the audit triggers.
 *
 * Room's full-text content-sync triggers are different: Room drops them before any migration runs
 * (`onPreMigrate`) and recreates them afterwards (`onPostMigrate`), so in production it is `onPostMigrate`, not a
 * migration, that gives a migrated database its sync triggers. A migration that **writes or rebuilds a content
 * table** (`ledger_transaction`, `transaction_line`) must still end with the two `rebuild` statements
 * (`TransactionFts.REBUILD`), because no trigger runs for rows it writes while the triggers are gone.
 */
@Suppress("MagicNumber") // The version numbers of `Migration(from, to)` are the point of this file.
object Migrations {
    /**
     * 1 to 2 (slice B1): adds the `account` table. The statement is Room's own `CREATE TABLE` for
     * `AccountEntity`, copied from the exported `schemas/.../2.json` with the table name filled in, so
     * a migrated database and a fresh one have the identical table (`MigrationTest` validates it
     * against that schema). Embedded meta columns come last because Room lists them there.
     *
     * No `CHECK` constraint and no index: Room cannot declare a CHECK on an entity, so one added
     * here would exist only in migrated databases (plan §2); the INR rule lives in `AccountMapper`.
     */
    val MIGRATION_1_2: Migration =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `account` (`name` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                        "`currency` TEXT NOT NULL, `opening_balance` INTEGER NOT NULL, " +
                        "`masked_identifier` TEXT, `issuer` TEXT, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`))",
                )
            }
        }

    /**
     * 2 to 3 (slice B3): adds the `category` table and its two indexes. The statements are Room's own
     * for `CategoryEntity`, copied from the exported `schemas/.../3.json` with the table name filled in,
     * so a migrated database and a fresh one are identical (`MigrationTest` validates it against that
     * schema): the self-referencing foreign key on `parent_id`, the index Room requires for it, and the
     * unique index on `system_key` (SQLite allows many NULLs, so only system categories take part).
     *
     * No `CHECK` constraint and no partial index, as in 1 to 2: Room cannot declare either on an
     * entity (plan §2), so name uniqueness among live siblings and the two-level rule live in
     * `CategoryService`. No default categories are inserted here: first-run setup seeds them (plan D6),
     * and a database that already has an identity does not get them (owner decision Q4).
     */
    val MIGRATION_2_3: Migration =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `category` (`parent_id` TEXT, `kind` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, `colour` TEXT NOT NULL, `icon_key` TEXT, " +
                        "`sort_order` INTEGER NOT NULL, `system_key` TEXT, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`parent_id`) REFERENCES `category`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_category_parent_id` ON `category` (`parent_id`)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_category_system_key` ON `category` (`system_key`)",
                )
            }
        }

    /**
     * 3 to 4 (slice B5): adds the `tag` table. The statement is Room's own `CREATE TABLE` for `TagEntity`,
     * copied from the exported `schemas/.../4.json` with the table name filled in, so a migrated database
     * and a fresh one have the identical table (`MigrationTest` validates it against that schema).
     *
     * No index, no `CHECK` constraint and no partial or `NOCASE` unique index, as in the earlier steps: Room
     * cannot declare those on an entity (plan §2), so "unique among live tags, ignoring case" lives in
     * `TagService`, in the write transaction. Nothing is seeded: tags start empty.
     */
    val MIGRATION_3_4: Migration =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tag` (`name` TEXT NOT NULL, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`))",
                )
            }
        }

    /**
     * 4 to 5 (slice C1c): adds `ledger_transaction`, `transaction_line` and `transaction_line_tag`, with
     * their indexes and foreign keys, in that order (a child after its parent). The statements are Room's
     * own for the three entities, copied from the exported `schemas/.../5.json` with the table names
     * filled in, so a migrated database and a fresh one are identical (`MigrationTest` validates it
     * against that schema). Embedded meta columns come last because Room lists them there.
     *
     * No `CHECK` constraint, no partial or unique index on `(transaction_id, position)` and no
     * `ON DELETE` action: Room cannot declare a `CHECK` or a partial index on an entity (plan §2), and rows
     * are tombstoned, never removed. The amount and position rules live in core and in the mappers; the
     * "live lines add up to the amount" invariant is checked by core and counted by
     * `TransactionLineDao.breakdownMismatchCount`, not enforced by a trigger (data-model.md). Nothing is
     * seeded: the tables start empty, and no old row changes.
     */
    val MIGRATION_4_5: Migration =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ledger_transaction` (`type` TEXT NOT NULL, " +
                        "`direction` TEXT NOT NULL, `amount` INTEGER NOT NULL, `occurred_at` INTEGER NOT NULL, " +
                        "`account_id` TEXT NOT NULL, `title` TEXT, `description` TEXT, `state` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, `bank_ref` TEXT, `source_message_id` TEXT, " +
                        "`account_fragment` TEXT, `transfer_group_id` TEXT, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`account_id`) REFERENCES `account`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_occurred_at` " +
                        "ON `ledger_transaction` (`occurred_at`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_account_id_occurred_at` " +
                        "ON `ledger_transaction` (`account_id`, `occurred_at`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_transfer_group_id` " +
                        "ON `ledger_transaction` (`transfer_group_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transaction_line` (`transaction_id` TEXT NOT NULL, " +
                        "`position` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `category_id` TEXT, " +
                        "`note` TEXT, `id` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                        "`updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT NOT NULL, " +
                        "`created_on_device_id` TEXT NOT NULL, `deleted_at` INTEGER, `archived_at` INTEGER, " +
                        "PRIMARY KEY(`id`), FOREIGN KEY(`transaction_id`) REFERENCES `ledger_transaction`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`category_id`) " +
                        "REFERENCES `category`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transaction_line_transaction_id` " +
                        "ON `transaction_line` (`transaction_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transaction_line_category_id` " +
                        "ON `transaction_line` (`category_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transaction_line_tag` (`line_id` TEXT NOT NULL, " +
                        "`tag_id` TEXT NOT NULL, PRIMARY KEY(`line_id`, `tag_id`), " +
                        "FOREIGN KEY(`line_id`) REFERENCES `transaction_line`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`tag_id`) " +
                        "REFERENCES `tag`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transaction_line_tag_tag_id` " +
                        "ON `transaction_line_tag` (`tag_id`)",
                )
            }
        }

    /**
     * The Devanagari combining marks the version 6 full-text tables treat as word characters (`tokenchars=`),
     * copied from `6.json`. A frozen copy of `TransactionFts.DEVANAGARI_MARKS` as it was at version 6: a migration
     * never changes after it ships, whatever the current tokenizer is.
     */
    private const val FTS_TOKENCHARS_V6: String =
        "\u0900\u0901\u0902\u0903" +
            "\u093A\u093B\u093C\u093E\u093F\u0940\u0941\u0942\u0943\u0944\u0945" +
            "\u0946\u0947\u0948\u0949\u094A\u094B\u094C\u094D\u094E\u094F" +
            "\u0951\u0952\u0953\u0954\u0955\u0956\u0957" +
            "\u0962\u0963"

    /**
     * 5 to 6 (slice C3b): adds the full-text indexes `transaction_fts` (title, description) and
     * `transaction_line_fts` (note). Both are external-content FTS4 tables with the `unicode61` tokenizer,
     * and each comes with Room's four content-sync triggers (before and after update, before delete, after
     * insert). The statements are Room's own, copied from the exported `schemas/.../6.json` with the table
     * names filled in, so a migrated database and a fresh one are identical. In production Room
     * drops the content-sync triggers before a migration and recreates them after it (`onPostMigrate`), so
     * the copies here are not what protects a user's database: they keep a migrated database identical to a fresh
     * one and serve `MigrationTestHelper`, which runs no callbacks. `MigrationTest` checks them by writing through
     * them and by comparing them with a fresh database's.
     *
     * An external-content index starts empty, so the last two statements are `rebuild`,
     * which fills each index from the rows that already exist (the same statements as
     * `TransactionFts.REBUILD`, spelled out because a migration is frozen). No old row changes, and the new tables are
     * derived, unaudited indexes (data-model.md).
     */
    val MIGRATION_5_6: Migration =
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `transaction_fts` USING FTS4(`title` TEXT, " +
                        "`description` TEXT, tokenize=unicode61 `tokenchars=$FTS_TOKENCHARS_V6`, " +
                        "content=`ledger_transaction`)",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_fts_BEFORE_UPDATE BEFORE " +
                        "UPDATE ON `ledger_transaction` BEGIN DELETE FROM `transaction_fts` WHERE " +
                        "`docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_fts_BEFORE_DELETE BEFORE " +
                        "DELETE ON `ledger_transaction` BEGIN DELETE FROM `transaction_fts` WHERE " +
                        "`docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_fts_AFTER_UPDATE AFTER " +
                        "UPDATE ON `ledger_transaction` BEGIN INSERT INTO `transaction_fts`(`docid`, `title`, " +
                        "`description`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`description`); END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_fts_AFTER_INSERT AFTER " +
                        "INSERT ON `ledger_transaction` BEGIN INSERT INTO `transaction_fts`(`docid`, `title`, " +
                        "`description`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`description`); END",
                )
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `transaction_line_fts` USING FTS4(`note` TEXT, " +
                        "tokenize=unicode61 `tokenchars=$FTS_TOKENCHARS_V6`, content=`transaction_line`)",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_line_fts_BEFORE_UPDATE " +
                        "BEFORE UPDATE ON `transaction_line` BEGIN DELETE FROM `transaction_line_fts` WHERE " +
                        "`docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_line_fts_BEFORE_DELETE " +
                        "BEFORE DELETE ON `transaction_line` BEGIN DELETE FROM `transaction_line_fts` WHERE " +
                        "`docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_line_fts_AFTER_UPDATE " +
                        "AFTER UPDATE ON `transaction_line` BEGIN INSERT INTO `transaction_line_fts`(`docid`, " +
                        "`note`) VALUES (NEW.`rowid`, NEW.`note`); END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_transaction_line_fts_AFTER_INSERT " +
                        "AFTER INSERT ON `transaction_line` BEGIN INSERT INTO `transaction_line_fts`(`docid`, " +
                        "`note`) VALUES (NEW.`rowid`, NEW.`note`); END",
                )
                // Fill both indexes from the rows that already exist. Spelled out, not shared with
                // TransactionFts.REBUILD: a migration is a frozen snapshot of what ran at 5 to 6.
                db.execSQL("INSERT INTO `transaction_fts`(`transaction_fts`) VALUES('rebuild')")
                db.execSQL("INSERT INTO `transaction_line_fts`(`transaction_line_fts`) VALUES('rebuild')")
            }
        }

    /**
     * 6 to 7 (slice D3): adds `budget`, `budget_category`, `budget_tag`, `budget_revision` and
     * `budget_transaction`, with their indexes and foreign keys, in that order (a child after its
     * parent `budget`, which has none). The statements are Room's own for the five entities, copied
     * from the exported `schemas/.../7.json` with the table names filled in, so a migrated database and
     * a fresh one are identical (`MigrationTest` validates it against that schema). Embedded meta columns
     * come last because Room lists them there.
     *
     * No `CHECK` constraint and no `ON DELETE` action: Room cannot declare a `CHECK` on an entity (plan
     * §2), and rows are tombstoned, never removed. The scope-shape rule (the `scope_kind` must agree with
     * the join rows), the CUSTOM-end rule, the positive limit and the threshold range live in core and in
     * the mappers, not in the schema (data-model.md). `budget_transaction` is created here but has no
     * writer yet: D3b (the transaction side) writes it. Nothing is seeded, and no old row changes.
     *
     * The migration writes no full-text content table, so it needs no `rebuild`; Room's eight
     * content-sync triggers are recreated by `onPostMigrate` in production and are left untouched here.
     */
    val MIGRATION_6_7: Migration =
        object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget` (`name` TEXT NOT NULL, `period_type` TEXT NOT NULL, " +
                        "`anchor_date` TEXT NOT NULL, `custom_end_date` TEXT, `counting_mode` TEXT NOT NULL, " +
                        "`scope_kind` TEXT, `alert_threshold_bps` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_category` (`budget_id` TEXT NOT NULL, " +
                        "`category_id` TEXT NOT NULL, PRIMARY KEY(`budget_id`, `category_id`), " +
                        "FOREIGN KEY(`budget_id`) REFERENCES `budget`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION , " +
                        "FOREIGN KEY(`category_id`) REFERENCES `category`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_budget_category_category_id` ON `budget_category` " +
                        "(`category_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_tag` (`budget_id` TEXT NOT NULL, `tag_id` TEXT NOT NULL, " +
                        "PRIMARY KEY(`budget_id`, `tag_id`), FOREIGN KEY(`budget_id`) REFERENCES `budget`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`tag_id`) REFERENCES `tag`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_tag_tag_id` ON `budget_tag` (`tag_id`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_revision` (`budget_id` TEXT NOT NULL, " +
                        "`effective_from` TEXT NOT NULL, `limit_amount` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`budget_id`) REFERENCES `budget`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_budget_revision_budget_id_effective_from` " +
                        "ON `budget_revision` (`budget_id`, `effective_from`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_transaction` (`budget_id` TEXT NOT NULL, " +
                        "`transaction_id` TEXT NOT NULL, PRIMARY KEY(`budget_id`, `transaction_id`), " +
                        "FOREIGN KEY(`budget_id`) REFERENCES `budget`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION , " +
                        "FOREIGN KEY(`transaction_id`) REFERENCES `ledger_transaction`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_budget_transaction_transaction_id` ON `budget_transaction` " +
                        "(`transaction_id`)",
                )
            }
        }

    /**
     * v7 to v8 (slice E, E3): adds `recurring_rule`, `recurring_rule_tag` and `recurring_occurrence` (plan §4),
     * the tables behind recurring rules and subscriptions. The SQL is copied from the exported `8.json` (a
     * statement written from memory has drifted before); Room writes the embedded meta columns last.
     *
     * No `CHECK` constraint and no `ON DELETE` action: Room cannot declare a `CHECK` on an entity, and rows are
     * tombstoned, never removed. Every rule (a positive amount and step, one end, a transfer's destination, the
     * status date, an occurrence's transaction exactly when CREATED) lives in core and in the mappers, which
     * fail closed. The one constraint the database does enforce is the **unique** index on an occurrence's
     * (`rule_id`, `due_date`), which keeps two concurrent catch-ups from writing a date twice. The link from a
     * generated transaction to its rule is `recurring_occurrence.transaction_id`: `ledger_transaction` is not
     * altered. Nothing is seeded and no old row changes.
     *
     * The migration writes no full-text content table, so it needs no `rebuild`; Room's eight content-sync
     * triggers are recreated by `onPostMigrate` in production and are left untouched here.
     */
    val MIGRATION_7_8: Migration =
        object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recurring_rule` (`name` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `account_id` TEXT NOT NULL, " +
                        "`to_account_id` TEXT, `category_id` TEXT, `frequency` TEXT NOT NULL, `repeat_every` " +
                        "INTEGER NOT NULL, `start_date` TEXT NOT NULL, `end_date` TEXT, `max_count` INTEGER, `mode` " +
                        "TEXT NOT NULL, `status` TEXT NOT NULL, `status_since` TEXT, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT " +
                        "NOT NULL, `created_on_device_id` TEXT NOT NULL, `deleted_at` INTEGER, `archived_at` " +
                        "INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`account_id`) REFERENCES `account`(`id`) ON UPDATE " +
                        "NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`to_account_id`) REFERENCES `account`(`id`) ON " +
                        "UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`category_id`) REFERENCES " +
                        "`category`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_rule_account_id` ON `recurring_rule` " +
                        "(`account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_rule_to_account_id` ON `recurring_rule` " +
                        "(`to_account_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_rule_category_id` ON `recurring_rule` " +
                        "(`category_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recurring_rule_tag` (`rule_id` TEXT NOT NULL, `tag_id` TEXT " +
                        "NOT NULL, PRIMARY KEY(`rule_id`, `tag_id`), FOREIGN KEY(`rule_id`) REFERENCES " +
                        "`recurring_rule`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`tag_id`) " +
                        "REFERENCES `tag`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_rule_tag_tag_id` ON `recurring_rule_tag` " +
                        "(`tag_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recurring_occurrence` (`rule_id` TEXT NOT NULL, `due_date` " +
                        "TEXT NOT NULL, `state` TEXT NOT NULL, `transaction_id` TEXT, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT " +
                        "NOT NULL, `created_on_device_id` TEXT NOT NULL, `deleted_at` INTEGER, `archived_at` " +
                        "INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`rule_id`) REFERENCES `recurring_rule`(`id`) ON " +
                        "UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`transaction_id`) REFERENCES " +
                        "`ledger_transaction`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_recurring_occurrence_rule_id_due_date` ON " +
                        "`recurring_occurrence` (`rule_id`, `due_date`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_occurrence_transaction_id` ON " +
                        "`recurring_occurrence` (`transaction_id`)",
                )
            }
        }

    /**
     * v8 to v9 (slice F, F2): adds `loan` and the loan links (plan §4). The SQL is copied from the exported `9.json`
     * (a statement written from memory has drifted before): the `CREATE TABLE` for `LoanEntity` with the embedded
     * meta columns last, and three `ALTER TABLE ... ADD COLUMN` statements, each with Room's own `REFERENCES`
     * clause: `ledger_transaction.loan_id` and `ledger_transaction.neutralised_by_loan_id` (nullable, EMI link and
     * converted-purchase link) and `recurring_rule.loan_id` (nullable, set for an EMI rule), each with an index.
     *
     * **`ALTER TABLE`, never a rebuild.** `ledger_transaction` is the content table of the `transaction_fts`
     * full-text index, which joins on its implicit `rowid`: copying the table into a new one would renumber the
     * rows and need an FTS `rebuild`. `ADD COLUMN` keeps every row and rowid, and SQLite allows a `REFERENCES`
     * column with a NULL default even with foreign keys on. The migration writes no content row, so it needs no
     * `rebuild`: Room drops its eight content-sync triggers before it and recreates them after
     * (`MigrationTest.migrate8To9` proves both ways that they still fire).
     *
     * No `CHECK` constraint and no `ON DELETE` action: Room cannot declare a `CHECK` on an entity, and rows are
     * tombstoned, never removed. The rules (positive amounts, ranges, at most one link and only on an expense, an
     * EMI rule exactly when it has a loan) live in core and in the mappers, which fail closed. Nothing is seeded
     * and no old row changes: every new column is null on an existing row.
     */
    val MIGRATION_8_9: Migration =
        object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loan` (`lender` TEXT NOT NULL, `name` TEXT, " +
                        "`account_fragment` TEXT, `emi_amount` INTEGER NOT NULL, `first_emi_date` TEXT NOT NULL, " +
                        "`tenure_months` INTEGER, " +
                        "`emis_before_tracking` INTEGER NOT NULL, `principal` INTEGER, `interest_rate_bps` INTEGER, " +
                        "`closed_on` TEXT, `id` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER " +
                        "NOT NULL, `created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "ALTER TABLE `ledger_transaction` ADD COLUMN `loan_id` TEXT REFERENCES `loan`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION",
                )
                db.execSQL(
                    "ALTER TABLE `ledger_transaction` ADD COLUMN `neutralised_by_loan_id` TEXT " +
                        "REFERENCES `loan`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION",
                )
                db.execSQL(
                    "ALTER TABLE `recurring_rule` ADD COLUMN `loan_id` TEXT REFERENCES `loan`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_loan_id` ON `ledger_transaction` " +
                        "(`loan_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_neutralised_by_loan_id` ON " +
                        "`ledger_transaction` (`neutralised_by_loan_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recurring_rule_loan_id` ON `recurring_rule` (`loan_id`)",
                )
            }
        }

    /**
     * v9 to v10 (slice F, F5d): adds `recurring_rule.anchor_day`, a nullable integer (anchor day plan §4, AN6). The
     * SQL is copied from the exported `10.json`. It is the real day of the month (29 to 31) of an EMI rule whose
     * first due date was clamped to a short month's last day, so the rule keeps producing the loan's own days
     * (31 Mar, 30 Apr) instead of drifting to the clamped one (28 Mar, 28 Apr).
     *
     * **`ALTER TABLE ... ADD COLUMN`, never a rebuild**, as in [MIGRATION_8_9]: it keeps every row and rowid and
     * needs no copy. The migration writes no row, so there is no FTS `rebuild` (`recurring_rule` is not an FTS
     * content table, and `ledger_transaction`'s eight sync triggers are untouched). No index (nothing queries by it),
     * no `CHECK` (Room cannot declare one; core's `RecurrenceSchedule.validated()` and the mapper fail closed on a
     * bad value) and no `DEFAULT`: every existing row reads NULL.
     *
     * **No back-fill (AN7).** NULL is valid for every frequency and keeps exactly today's dates, so a rule that
     * exists before this version behaves as it did. No EMI rule exists outside tests (nothing outside tests calls
     * `LoanScheduleService.create` before the loan form), so a SQL back-fill from `loan.first_emi_date` would be
     * untested code for an unreachable case. This is a new migration and not an edit of [MIGRATION_8_9]: a
     * database already at v9 has to open, and changing a shipped migration changes Room's identity hash.
     */
    val MIGRATION_9_10: Migration =
        object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `recurring_rule` ADD COLUMN `anchor_day` INTEGER")
            }
        }

    /**
     * v10 to v11 (slice G, G2): adds `goal` and the goal link (slice G plan §4). The SQL is copied from the
     * exported `11.json`: the `CREATE TABLE` for `GoalEntity` with the embedded meta columns last,
     * `ledger_transaction.goal_id` (nullable, with Room's own `REFERENCES` clause) and its index.
     *
     * **`ALTER TABLE ... ADD COLUMN`, never a rebuild**, as in [MIGRATION_8_9]: `ledger_transaction` is the
     * content table of the `transaction_fts` full-text index, which joins on its implicit `rowid`. Every row and
     * rowid is kept, and SQLite allows a `REFERENCES` column with a NULL default with foreign keys on. The
     * migration writes no content row, so it needs no FTS `rebuild`.
     *
     * No `CHECK` constraint and no `ON DELETE` action (rows are tombstoned, never removed): the rules live in core
     * and in the mappers, which fail closed. Nothing is seeded and no old row changes: `goal_id` is null on every
     * existing row.
     */
    val MIGRATION_10_11: Migration =
        object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal` (`name` TEXT NOT NULL, `target_amount` INTEGER NOT NULL, " +
                        "`target_date` TEXT, `saved_before_tracking` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`created_by_user_id` TEXT NOT NULL, `created_on_device_id` TEXT NOT NULL, " +
                        "`deleted_at` INTEGER, `archived_at` INTEGER, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "ALTER TABLE `ledger_transaction` ADD COLUMN `goal_id` TEXT REFERENCES `goal`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE NO ACTION",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_transaction_goal_id` ON `ledger_transaction` " +
                        "(`goal_id`)",
                )
            }
        }

    /** All migrations for `Room.databaseBuilder(...).addMigrations(*Migrations.ALL.toTypedArray())`. */
    val ALL: List<Migration> =
        listOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
        )
}
