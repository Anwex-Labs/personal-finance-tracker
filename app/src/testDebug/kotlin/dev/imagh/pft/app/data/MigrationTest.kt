package dev.imagh.pft.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.recurring.RecurringRuleMapper
import dev.imagh.pft.app.testing.AuditedTables
import dev.imagh.pft.app.testing.MigrationTestSupport
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Migration tests against the exported schemas in `app/schemas/` (INT-5, plan §6 A4a). Every
 * slice that bumps the version adds a `migrateNToN+1` test here, built on [MigrationTestSupport],
 * which also checks after every migration that the audit trail and its triggers survived.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    @get:Rule
    val support = MigrationTestSupport()

    @Test
    fun `the exported v1 schema opens as the current entities with the seeded data intact`() {
        support.createV1 { it.execSQL("INSERT INTO user_profile (id, display_name) VALUES ('u1', 'Akash')") }

        val db = support.migrateTo(1)

        db.query("SELECT display_name FROM user_profile WHERE id = 'u1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Akash"
        }
    }

    @Test
    fun `the migration chain from v1 reaches the current version and keeps the audit trail`() {
        support.createV1()

        val db = support.migrateTo(PftDatabase.VERSION, *Migrations.ALL.toTypedArray())

        db.version shouldBe PftDatabase.VERSION
        support.auditRowCount(db) shouldBe 1
        columnsOf(db, "account").isNotEmpty() shouldBe true
        columnsOf(db, "category").isNotEmpty() shouldBe true
        columnsOf(db, "tag").isNotEmpty() shouldBe true
        columnsOf(db, "ledger_transaction").isNotEmpty() shouldBe true
        columnsOf(db, "transaction_line").isNotEmpty() shouldBe true
        columnsOf(db, "transaction_line_tag").isNotEmpty() shouldBe true
        columnsOf(db, "transaction_fts").isNotEmpty() shouldBe true
        columnsOf(db, "transaction_line_fts").isNotEmpty() shouldBe true
        columnsOf(db, "budget").isNotEmpty() shouldBe true
        columnsOf(db, "budget_category").isNotEmpty() shouldBe true
        columnsOf(db, "budget_tag").isNotEmpty() shouldBe true
        columnsOf(db, "budget_revision").isNotEmpty() shouldBe true
        columnsOf(db, "budget_transaction").isNotEmpty() shouldBe true
        columnsOf(db, "recurring_rule").isNotEmpty() shouldBe true
        columnsOf(db, "recurring_rule_tag").isNotEmpty() shouldBe true
        columnsOf(db, "recurring_occurrence").isNotEmpty() shouldBe true
        columnsOf(db, "loan").isNotEmpty() shouldBe true
        columnsOf(db, "goal").isNotEmpty() shouldBe true
    }

    @Test
    fun `every version step has exactly one migration, in order, ending at the current version`() {
        val steps = Migrations.ALL.map { it.startVersion to it.endVersion }

        steps shouldBe (1 until PftDatabase.VERSION).map { it to it + 1 }
    }

    @Test
    fun `the migrations so far are one step at a time from 1 to 11`() {
        Migrations.ALL.map { it.startVersion to it.endVersion } shouldBe
            listOf(1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 6, 6 to 7, 7 to 8, 8 to 9, 9 to 10, 10 to 11)
    }

    @Test
    fun `migrate1To2 creates the account table, keeps the old data and the audit triggers`() {
        support.createV1 { it.execSQL("INSERT INTO user_profile (id, display_name) VALUES ('u1', 'Akash')") }

        val db = support.migrateTo(2, Migrations.MIGRATION_1_2)

        db.version shouldBe 2
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "account").toSet() shouldBe
            setOf(
                "id" to "TEXT",
                "created_at" to "INTEGER",
                "updated_at" to "INTEGER",
                "created_by_user_id" to "TEXT",
                "created_on_device_id" to "TEXT",
                "deleted_at" to "INTEGER",
                "archived_at" to "INTEGER",
                "name" to "TEXT",
                "type" to "TEXT",
                "currency" to "TEXT",
                "opening_balance" to "INTEGER",
                "masked_identifier" to "TEXT",
                "issuer" to "TEXT",
            )
        db.query("SELECT display_name FROM user_profile WHERE id = 'u1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Akash"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `an account row can be written to the migrated table`() {
        support.createV1()
        val db = support.migrateTo(2, Migrations.MIGRATION_1_2)

        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', -500)",
        )

        db.query("SELECT opening_balance, masked_identifier FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getLong(0) shouldBe -500L
            it.isNull(1) shouldBe true
        }
    }

    @Test
    fun `migrate2To3 creates category with its indexes and key, keeping the account and the audit triggers`() {
        support.createAt(2) {
            it.execSQL(
                "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                    "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', -500)",
            )
        }

        val db = support.migrateTo(3, Migrations.MIGRATION_2_3)

        db.version shouldBe 3
        columnsOf(db, "category").toSet() shouldBe
            setOf(
                "id" to "TEXT",
                "created_at" to "INTEGER",
                "updated_at" to "INTEGER",
                "created_by_user_id" to "TEXT",
                "created_on_device_id" to "TEXT",
                "deleted_at" to "INTEGER",
                "archived_at" to "INTEGER",
                "parent_id" to "TEXT",
                "kind" to "TEXT",
                "name" to "TEXT",
                "colour" to "TEXT",
                "icon_key" to "TEXT",
                "sort_order" to "INTEGER",
                "system_key" to "TEXT",
            )
        // name to unique flag, for the two indexes the entity declares (Room validated them too).
        db.query("SELECT name, \"unique\" FROM pragma_index_list('category') WHERE origin = 'c'").use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) to cursor.getInt(1) else null }.toSet()
        } shouldBe setOf("index_category_parent_id" to 0, "index_category_system_key" to 1)
        db.query("SELECT \"from\", \"table\", \"to\" FROM pragma_foreign_key_list('category')").use {
            it.moveToFirst() shouldBe true
            listOf(it.getString(0), it.getString(1), it.getString(2)) shouldBe listOf("parent_id", "category", "id")
            it.moveToNext() shouldBe false
        }
        db.query("SELECT name, opening_balance FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
            it.getLong(1) shouldBe -500L
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated category table refuses a dangling parent and a second system category`() {
        support.createAt(2)
        val db = support.migrateTo(3, Migrations.MIGRATION_2_3)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun insert(
            id: String,
            parent: String?,
            systemKey: String?,
        ) = db.execSQL(
            "INSERT INTO category (id, created_at, updated_at, created_by_user_id, created_on_device_id, parent_id, " +
                "kind, name, colour, sort_order, system_key) VALUES (?, 1, 1, 'u1', 'd1', ?, 'EXPENSE', ?, 'slate', 0, ?)",
            arrayOf(id, parent, id, systemKey),
        )

        insert("c1", null, "LOAN_EMI")
        insert("c2", "c1", null)
        insert("c3", null, null)

        shouldThrow<SQLiteConstraintException> { insert("c4", "missing", null) }
        shouldThrow<SQLiteConstraintException> { insert("c5", null, "LOAN_EMI") }
    }

    @Test
    fun `migrate3To4 creates tag, keeping the account, the category and the audit triggers`() {
        support.createAt(3) {
            it.execSQL(
                "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                    "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', -500)",
            )
            // A top-level category: the self-referencing key on parent_id is enforced, so a child would need its
            // parent inserted first.
            it.execSQL(
                "INSERT INTO category (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                    "parent_id, kind, name, colour, sort_order, system_key) " +
                    "VALUES ('c1', 1, 1, 'u1', 'd1', NULL, 'EXPENSE', 'Food', 'coral', 0, NULL)",
            )
        }

        val db = support.migrateTo(4, Migrations.MIGRATION_3_4)

        db.version shouldBe 4
        columnsOf(db, "tag").toSet() shouldBe
            setOf(
                "id" to "TEXT",
                "created_at" to "INTEGER",
                "updated_at" to "INTEGER",
                "created_by_user_id" to "TEXT",
                "created_on_device_id" to "TEXT",
                "deleted_at" to "INTEGER",
                "archived_at" to "INTEGER",
                "name" to "TEXT",
            )
        // No index and no key beyond the primary key (plan §2: Room cannot declare a partial or NOCASE index).
        db.query("SELECT name FROM pragma_index_list('tag') WHERE origin = 'c'").use { it.count } shouldBe 0
        db.query("SELECT COUNT(*) FROM pragma_foreign_key_list('tag')").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 0
        }
        db.query("SELECT name, opening_balance FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
            it.getLong(1) shouldBe -500L
        }
        db.query("SELECT name, colour FROM category WHERE id = 'c1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Food"
            it.getString(1) shouldBe "coral"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `a tag row can be written to the migrated table, and two tags may share a name in the table`() {
        support.createAt(3)
        val db = support.migrateTo(4, Migrations.MIGRATION_3_4)

        fun insert(id: String) =
            db.execSQL(
                "INSERT INTO tag (id, created_at, updated_at, created_by_user_id, created_on_device_id, name) " +
                    "VALUES (?, 1, 1, 'u1', 'd1', 'Travel')",
                arrayOf(id),
            )
        insert("t1")
        // Uniqueness is the service's rule, not the table's (a fresh install has the same table).
        insert("t2")

        db.query("SELECT COUNT(*) FROM tag WHERE name = 'Travel'").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 2
        }
    }

    @Test
    fun `migrate4To5 creates the transaction tables empty, keeping the old rows and the audit triggers`() {
        support.createAt(4, seed = ::seedV4)

        val db = support.migrateTo(5, Migrations.MIGRATION_4_5)

        db.version shouldBe 5
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "ledger_transaction").toSet() shouldBe metaColumns + transactionColumns
        columnsOf(db, "transaction_line").toSet() shouldBe metaColumns + lineColumns
        // The join table is not a ledger entity: no meta columns.
        columnsOf(db, "transaction_line_tag").toSet() shouldBe setOf("line_id" to "TEXT", "tag_id" to "TEXT")
        for (table in listOf("ledger_transaction", "transaction_line", "transaction_line_tag")) {
            db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst() shouldBe true
                it.getInt(0) shouldBe 0
            }
        }
        // The rows that existed at v4 are intact.
        db.query("SELECT name, opening_balance FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
            it.getLong(1) shouldBe -500L
        }
        db.query("SELECT name FROM category WHERE id = 'c1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Food"
        }
        db.query("SELECT name FROM tag WHERE id = 't1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Travel"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated transaction tables have the indexes and keys the entities declare`() {
        support.createAt(4, seed = ::seedV4)
        val db = support.migrateTo(5, Migrations.MIGRATION_4_5)

        indexesOf(db, "ledger_transaction") shouldBe
            setOf(
                "index_ledger_transaction_occurred_at",
                "index_ledger_transaction_account_id_occurred_at",
                "index_ledger_transaction_transfer_group_id",
            )
        indexesOf(db, "transaction_line") shouldBe
            setOf("index_transaction_line_transaction_id", "index_transaction_line_category_id")
        indexesOf(db, "transaction_line_tag") shouldBe setOf("index_transaction_line_tag_tag_id")
        foreignKeysOf(db, "ledger_transaction") shouldBe setOf(Triple("account_id", "account", "id"))
        foreignKeysOf(db, "transaction_line") shouldBe
            setOf(Triple("transaction_id", "ledger_transaction", "id"), Triple("category_id", "category", "id"))
        foreignKeysOf(db, "transaction_line_tag") shouldBe
            setOf(Triple("line_id", "transaction_line", "id"), Triple("tag_id", "tag", "id"))
    }

    @Test
    fun `the migrated tables refuse dangling references and accept a full transaction with a tagged line`() {
        support.createAt(4, seed = ::seedV4)
        val db = support.migrateTo(5, Migrations.MIGRATION_4_5)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun insertTransaction(accountId: String) =
            db.execSQL(
                "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                    "created_on_device_id, type, direction, amount, occurred_at, account_id, state, source) " +
                    "VALUES ('x1', 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, ?, 'VERIFIED', 'MANUAL')",
                arrayOf(accountId),
            )

        fun insertLine(
            transactionId: String,
            categoryId: String?,
        ) = db.execSQL(
            "INSERT INTO transaction_line (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "transaction_id, position, amount, category_id) VALUES ('l1', 1, 1, 'u1', 'd1', ?, 1, 500, ?)",
            arrayOf(transactionId, categoryId),
        )

        fun insertTag(
            lineId: String,
            tagId: String,
        ) = db.execSQL("INSERT INTO transaction_line_tag (line_id, tag_id) VALUES (?, ?)", arrayOf(lineId, tagId))

        shouldThrow<SQLiteConstraintException> { insertTransaction("missing") }
        insertTransaction("a1")
        shouldThrow<SQLiteConstraintException> { insertLine("missing", "c1") }
        shouldThrow<SQLiteConstraintException> { insertLine("x1", "missing") }
        insertLine("x1", "c1")
        shouldThrow<SQLiteConstraintException> { insertTag("missing", "t1") }
        shouldThrow<SQLiteConstraintException> { insertTag("l1", "missing") }
        insertTag("l1", "t1")
        // The primary key is the pair: the same tag twice on one line is refused.
        shouldThrow<SQLiteConstraintException> { insertTag("l1", "t1") }
    }

    /** The transaction ids an index returns for [query], through the content table's rowid, as search does. */
    private fun matches(
        db: SupportSQLiteDatabase,
        index: String,
        query: String,
    ): Set<String> {
        val content = if (index == "transaction_fts") "ledger_transaction" else "transaction_line"
        return db
            .query(
                "SELECT c.id FROM $content c WHERE c.rowid IN (SELECT rowid FROM $index WHERE $index MATCH ?)",
                arrayOf(query),
            ).use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet() }
    }

    /**
     * How many rows [index] holds for [query], read from the index **alone**. [matches] joins to the content table,
     * so it cannot see an entry left behind by a deleted content row; this can.
     */
    private fun indexRows(
        db: SupportSQLiteDatabase,
        index: String,
        query: String,
    ): Int =
        db.query("SELECT COUNT(*) FROM $index WHERE $index MATCH ?", arrayOf(query)).use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** `name` to `sql` of the two full-text tables and Room's content-sync triggers, as SQLite stored them. */
    private fun ftsSchema(db: SupportSQLiteDatabase): Map<String, String?> =
        db
            .query(
                "SELECT name, sql FROM sqlite_master WHERE name IN ('transaction_fts', 'transaction_line_fts') " +
                    "OR (type = 'trigger' AND name LIKE 'room_fts_content_sync_%')",
            ).use { cursor ->
                generateSequence {
                    if (cursor.moveToNext()) {
                        cursor.getString(
                            0,
                        ) to cursor.getString(1)
                    } else {
                        null
                    }
                }.toMap()
            }

    @Test
    fun `migrate5To6 indexes the rows that existed at v5, keeping them and the audit triggers`() {
        support.createAt(5, seed = ::seedV5)

        val db = support.migrateTo(6, Migrations.MIGRATION_5_6)

        db.version shouldBe 6
        // Both texts and a line's note, written before the index existed, are found: the backfill ran.
        matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
        matches(db, "transaction_fts", "\"lunch*\"") shouldBe setOf("x1")
        matches(db, "transaction_line_fts", "\"notebook*\"") shouldBe setOf("l1")
        matches(db, "transaction_fts", "\"rent*\"") shouldBe setOf("x2")
        // The old rows are untouched, and the migration added no row to the content tables.
        db.query("SELECT COUNT(*) FROM ledger_transaction").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 2
        }
        db.query("SELECT title FROM ledger_transaction WHERE id = 'x1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Swiggy order"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `migrate5To6 leaves the content sync triggers, so later writes are indexed`() {
        support.createAt(5, seed = ::seedV5)
        val db = support.migrateTo(6, Migrations.MIGRATION_5_6)

        db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, title, state, source) " +
                "VALUES ('x3', 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', 'Zomato', 'VERIFIED', 'MANUAL')",
        )
        db.execSQL(
            "INSERT INTO transaction_line (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "transaction_id, position, amount, note) VALUES ('l3', 1, 1, 'u1', 'd1', 'x3', 1, 500, 'pencil')",
        )
        matches(db, "transaction_fts", "\"zomato*\"") shouldBe setOf("x3")
        matches(db, "transaction_line_fts", "\"pencil*\"") shouldBe setOf("l3")

        db.execSQL("UPDATE ledger_transaction SET title = 'Blinkit' WHERE id = 'x3'")
        db.execSQL("UPDATE transaction_line SET note = 'eraser' WHERE id = 'l3'")
        matches(db, "transaction_fts", "\"zomato*\"") shouldBe emptySet()
        matches(db, "transaction_fts", "\"blinkit*\"") shouldBe setOf("x3")
        matches(db, "transaction_line_fts", "\"pencil*\"") shouldBe emptySet()
        matches(db, "transaction_line_fts", "\"eraser*\"") shouldBe setOf("l3")

        db.execSQL("DELETE FROM transaction_line WHERE id = 'l3'")
        db.execSQL("DELETE FROM ledger_transaction WHERE id = 'x3'")
        // Read from the indexes themselves: a join to the (now empty) content tables would hide a stale entry.
        indexRows(db, "transaction_fts", "\"blinkit*\"") shouldBe 0
        indexRows(db, "transaction_line_fts", "\"eraser*\"") shouldBe 0
    }

    @Test
    fun `migrate5To6 leaves the full-text tables and triggers exactly as a fresh v6 database has them`() {
        support.createAt(5, seed = ::seedV5)
        val migrated = ftsSchema(support.migrateTo(6, Migrations.MIGRATION_5_6))
        val fresh = TestDatabase.create()

        try {
            val created = ftsSchema(fresh.openHelper.writableDatabase)

            migrated.size shouldBe 10
            migrated shouldBe created
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `migrate6To7 creates the five budget tables empty, keeping the old rows and the audit triggers`() {
        support.createAt(6, seed = ::seedV6)

        val db = support.migrateTo(7, Migrations.MIGRATION_6_7)

        db.version shouldBe 7
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "budget").toSet() shouldBe metaColumns + budgetColumns
        columnsOf(db, "budget_revision").toSet() shouldBe metaColumns + revisionColumns
        // The three join tables are not ledger entities: no meta columns.
        columnsOf(db, "budget_category").toSet() shouldBe setOf("budget_id" to "TEXT", "category_id" to "TEXT")
        columnsOf(db, "budget_tag").toSet() shouldBe setOf("budget_id" to "TEXT", "tag_id" to "TEXT")
        columnsOf(db, "budget_transaction").toSet() shouldBe setOf("budget_id" to "TEXT", "transaction_id" to "TEXT")
        for (table in listOf("budget", "budget_category", "budget_tag", "budget_revision", "budget_transaction")) {
            db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst() shouldBe true
                it.getInt(0) shouldBe 0
            }
        }
        // The rows that existed at v6 are intact.
        db.query("SELECT name FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
        }
        db.query("SELECT title FROM ledger_transaction WHERE id = 'x1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Swiggy order"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated budget tables have the indexes and keys the entities declare`() {
        support.createAt(6, seed = ::seedV6)
        val db = support.migrateTo(7, Migrations.MIGRATION_6_7)

        indexesOf(db, "budget") shouldBe emptySet()
        indexesOf(db, "budget_category") shouldBe setOf("index_budget_category_category_id")
        indexesOf(db, "budget_tag") shouldBe setOf("index_budget_tag_tag_id")
        indexesOf(db, "budget_revision") shouldBe setOf("index_budget_revision_budget_id_effective_from")
        indexesOf(db, "budget_transaction") shouldBe setOf("index_budget_transaction_transaction_id")
        foreignKeysOf(db, "budget") shouldBe emptySet()
        foreignKeysOf(db, "budget_category") shouldBe
            setOf(Triple("budget_id", "budget", "id"), Triple("category_id", "category", "id"))
        foreignKeysOf(db, "budget_tag") shouldBe
            setOf(Triple("budget_id", "budget", "id"), Triple("tag_id", "tag", "id"))
        foreignKeysOf(db, "budget_revision") shouldBe setOf(Triple("budget_id", "budget", "id"))
        foreignKeysOf(db, "budget_transaction") shouldBe
            setOf(Triple("budget_id", "budget", "id"), Triple("transaction_id", "ledger_transaction", "id"))
    }

    @Test
    fun `the migrated budget tables refuse dangling references and accept a full budget with scope rows`() {
        support.createAt(6, seed = ::seedV6)
        val db = support.migrateTo(7, Migrations.MIGRATION_6_7)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun insertBudget(id: String) =
            db.execSQL(
                "INSERT INTO budget (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                    "name, period_type, anchor_date, counting_mode, scope_kind, alert_threshold_bps) " +
                    "VALUES (?, 1, 1, 'u1', 'd1', 'Food', 'MONTHLY', '2026-11-01', 'AUTO', 'SELECTED', 8000)",
                arrayOf(id),
            )

        fun insertCategoryRow(
            budgetId: String,
            categoryId: String,
        ) = db.execSQL(
            "INSERT INTO budget_category (budget_id, category_id) VALUES (?, ?)",
            arrayOf(budgetId, categoryId),
        )

        fun insertTagRow(
            budgetId: String,
            tagId: String,
        ) = db.execSQL("INSERT INTO budget_tag (budget_id, tag_id) VALUES (?, ?)", arrayOf(budgetId, tagId))

        fun insertRevision(
            id: String,
            budgetId: String,
        ) = db.execSQL(
            "INSERT INTO budget_revision (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "budget_id, effective_from, limit_amount) VALUES (?, 1, 1, 'u1', 'd1', ?, '2026-11-01', 80000)",
            arrayOf(id, budgetId),
        )

        fun insertAssignment(
            budgetId: String,
            transactionId: String,
        ) = db.execSQL(
            "INSERT INTO budget_transaction (budget_id, transaction_id) VALUES (?, ?)",
            arrayOf(budgetId, transactionId),
        )

        insertBudget("b1")
        shouldThrow<SQLiteConstraintException> { insertCategoryRow("missing", "c1") }
        shouldThrow<SQLiteConstraintException> { insertCategoryRow("b1", "missing") }
        insertCategoryRow("b1", "c1")
        shouldThrow<SQLiteConstraintException> { insertTagRow("b1", "missing") }
        insertTagRow("b1", "t1")
        shouldThrow<SQLiteConstraintException> { insertRevision("r1", "missing") }
        insertRevision("r1", "b1")
        shouldThrow<SQLiteConstraintException> { insertAssignment("missing", "x1") }
        shouldThrow<SQLiteConstraintException> { insertAssignment("b1", "missing") }
        insertAssignment("b1", "x1")
        // The primary key is the pair: the same transaction twice on one budget is refused.
        shouldThrow<SQLiteConstraintException> { insertAssignment("b1", "x1") }
    }

    @Test
    fun `migrate6To7 leaves the full-text content-sync triggers in place, so later writes are indexed`() {
        support.createAt(6, seed = ::seedV6)

        val db = support.migrateTo(7, Migrations.MIGRATION_6_7)

        // The eight triggers seeded at v6 (migrate5To6 creates them in production) are not dropped by 6 to 7.
        val triggers =
            db
                .query("SELECT name FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'room_fts_content_sync_%'")
                .use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet() }
        triggers shouldBe AuditedTables.ftsSyncTriggers
    }

    @Test
    fun `migrate7To8 creates the three recurring tables empty, keeping the old rows and the audit triggers`() {
        support.createAt(7, seed = ::seedV7)

        val db = support.migrateTo(8, Migrations.MIGRATION_7_8)

        db.version shouldBe 8
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "recurring_rule").toSet() shouldBe metaColumns + recurringRuleColumns
        columnsOf(db, "recurring_occurrence").toSet() shouldBe metaColumns + occurrenceColumns
        // The tag table is a join table, not a ledger entity: no meta columns.
        columnsOf(db, "recurring_rule_tag").toSet() shouldBe setOf("rule_id" to "TEXT", "tag_id" to "TEXT")
        for (table in listOf("recurring_rule", "recurring_rule_tag", "recurring_occurrence")) {
            db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst() shouldBe true
                it.getInt(0) shouldBe 0
            }
        }
        // The rows that existed at v7 are intact, `ledger_transaction` included (it gains no column).
        db.query("SELECT name FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
        }
        db.query("SELECT title FROM ledger_transaction WHERE id = 'x1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Swiggy order"
        }
        db.query("SELECT name FROM budget WHERE id = 'b1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Food"
        }
        columnsOf(db, "ledger_transaction").toSet() shouldBe metaColumns + transactionColumns
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated recurring tables have the indexes and keys the entities declare`() {
        support.createAt(7, seed = ::seedV7)
        val db = support.migrateTo(8, Migrations.MIGRATION_7_8)

        indexesOf(db, "recurring_rule") shouldBe
            setOf(
                "index_recurring_rule_account_id",
                "index_recurring_rule_to_account_id",
                "index_recurring_rule_category_id",
            )
        indexesOf(db, "recurring_rule_tag") shouldBe setOf("index_recurring_rule_tag_tag_id")
        indexesOf(db, "recurring_occurrence") shouldBe
            setOf(
                "index_recurring_occurrence_rule_id_due_date",
                "index_recurring_occurrence_transaction_id",
            )
        uniqueIndexesOf(db, "recurring_occurrence") shouldBe setOf("index_recurring_occurrence_rule_id_due_date")
        indexColumns(db, "index_recurring_occurrence_rule_id_due_date") shouldBe listOf("rule_id", "due_date")
        uniqueIndexesOf(db, "recurring_rule") shouldBe emptySet()
        foreignKeysOf(db, "recurring_rule") shouldBe
            setOf(
                Triple("account_id", "account", "id"),
                Triple("to_account_id", "account", "id"),
                Triple("category_id", "category", "id"),
            )
        foreignKeysOf(db, "recurring_rule_tag") shouldBe
            setOf(Triple("rule_id", "recurring_rule", "id"), Triple("tag_id", "tag", "id"))
        foreignKeysOf(db, "recurring_occurrence") shouldBe
            setOf(Triple("rule_id", "recurring_rule", "id"), Triple("transaction_id", "ledger_transaction", "id"))
    }

    @Test
    fun `the migrated recurring tables refuse dangling references and a second occurrence for a date`() {
        support.createAt(7, seed = ::seedV7)
        val db = support.migrateTo(8, Migrations.MIGRATION_7_8)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun insertRule(
            id: String,
            accountId: String,
            toAccountId: String? = null,
            categoryId: String? = null,
        ) = db.execSQL(
            "INSERT INTO recurring_rule (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "name, kind, type, amount, account_id, to_account_id, category_id, frequency, repeat_every, " +
                "start_date, mode, status) VALUES (?, 1, 1, 'u1', 'd1', 'Rent', 'RECURRING', 'EXPENSE', 1500000, " +
                "?, ?, ?, 'MONTHLY', 1, '2026-12-01', 'AUTO', 'ACTIVE')",
            arrayOf(id, accountId, toAccountId, categoryId),
        )

        fun insertTagRow(
            ruleId: String,
            tagId: String,
        ) = db.execSQL("INSERT INTO recurring_rule_tag (rule_id, tag_id) VALUES (?, ?)", arrayOf(ruleId, tagId))

        fun insertOccurrence(
            id: String,
            ruleId: String,
            dueDate: String,
            transactionId: String? = null,
        ) = db.execSQL(
            "INSERT INTO recurring_occurrence (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, rule_id, due_date, state, transaction_id) " +
                "VALUES (?, 1, 1, 'u1', 'd1', ?, ?, 'PENDING', ?)",
            arrayOf(id, ruleId, dueDate, transactionId),
        )

        shouldThrow<SQLiteConstraintException> { insertRule("r0", "missing") }
        shouldThrow<SQLiteConstraintException> { insertRule("r0", "a1", toAccountId = "missing") }
        shouldThrow<SQLiteConstraintException> { insertRule("r0", "a1", categoryId = "missing") }
        insertRule("r1", "a1", categoryId = "c1")
        shouldThrow<SQLiteConstraintException> { insertTagRow("missing", "t1") }
        shouldThrow<SQLiteConstraintException> { insertTagRow("r1", "missing") }
        insertTagRow("r1", "t1")
        // The primary key is the pair: the same tag twice on one rule is refused.
        shouldThrow<SQLiteConstraintException> { insertTagRow("r1", "t1") }
        shouldThrow<SQLiteConstraintException> { insertOccurrence("o0", "missing", "2026-12-01") }
        shouldThrow<SQLiteConstraintException> { insertOccurrence("o0", "r1", "2026-12-01", "missing") }
        insertOccurrence("o1", "r1", "2026-12-01", transactionId = "x1")
        // The unique pair holds whatever the other columns say, and another date or another rule is fine.
        shouldThrow<SQLiteConstraintException> { insertOccurrence("o2", "r1", "2026-12-01") }
        insertOccurrence("o3", "r1", "2027-01-01")
        insertRule("r2", "a1")
        insertOccurrence("o4", "r2", "2026-12-01")
    }

    @Test
    fun `migrate7To8 leaves the full-text content-sync triggers in place, so later writes are indexed`() {
        support.createAt(7, seed = ::seedV7)

        val db = support.migrateTo(8, Migrations.MIGRATION_7_8)

        // The eight triggers seeded at v7 (migrate5To6 creates them in production) are not dropped by 7 to 8.
        val triggers =
            db
                .query("SELECT name FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'room_fts_content_sync_%'")
                .use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet() }
        triggers shouldBe AuditedTables.ftsSyncTriggers
        triggers.size shouldBe 8
    }

    @Test
    fun `migrate8To9 creates the loan table empty and adds the three link columns, null on every old row`() {
        support.createAt(8, seed = ::seedV8)

        val db = support.migrateTo(9, Migrations.MIGRATION_8_9)

        db.version shouldBe 9
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "loan").toSet() shouldBe metaColumns + loanColumns
        columnsOf(db, "ledger_transaction").toSet() shouldBe metaColumns + transactionColumns + loanLinkColumns
        columnsOf(db, "recurring_rule").toSet() shouldBe metaColumns + recurringRuleColumns + ruleLoanColumn
        db.query("SELECT COUNT(*) FROM loan").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 0
        }
        // Both old transactions and the old rule are still there, with every new column null.
        db
            .query(
                "SELECT COUNT(*), COUNT(loan_id), COUNT(neutralised_by_loan_id) FROM ledger_transaction",
            ).use {
                it.moveToFirst() shouldBe true
                listOf(it.getInt(0), it.getInt(1), it.getInt(2)) shouldBe listOf(2, 0, 0)
            }
        db.query("SELECT COUNT(*), COUNT(loan_id) FROM recurring_rule").use {
            it.moveToFirst() shouldBe true
            listOf(it.getInt(0), it.getInt(1)) shouldBe listOf(1, 0)
        }
        db.query("SELECT title FROM ledger_transaction WHERE id = 'x1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Swiggy order"
        }
        db.query("SELECT name FROM recurring_rule WHERE id = 'r1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Rent"
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated loan columns have the indexes and keys the entities declare`() {
        support.createAt(8, seed = ::seedV8)
        val db = support.migrateTo(9, Migrations.MIGRATION_8_9)

        indexesOf(db, "ledger_transaction") shouldBe
            setOf(
                "index_ledger_transaction_occurred_at",
                "index_ledger_transaction_account_id_occurred_at",
                "index_ledger_transaction_transfer_group_id",
                "index_ledger_transaction_loan_id",
                "index_ledger_transaction_neutralised_by_loan_id",
            )
        indexesOf(db, "recurring_rule") shouldBe
            setOf(
                "index_recurring_rule_account_id",
                "index_recurring_rule_to_account_id",
                "index_recurring_rule_category_id",
                "index_recurring_rule_loan_id",
            )
        indexesOf(db, "loan") shouldBe emptySet()
        foreignKeysOf(db, "ledger_transaction") shouldBe
            setOf(
                Triple("account_id", "account", "id"),
                Triple("loan_id", "loan", "id"),
                Triple("neutralised_by_loan_id", "loan", "id"),
            )
        foreignKeysOf(db, "recurring_rule") shouldBe
            setOf(
                Triple("account_id", "account", "id"),
                Triple("to_account_id", "account", "id"),
                Triple("category_id", "category", "id"),
                Triple("loan_id", "loan", "id"),
            )
        foreignKeysOf(db, "loan") shouldBe emptySet()
    }

    @Test
    fun `the migrated link columns refuse a loan that does not exist and accept one that does`() {
        support.createAt(8, seed = ::seedV8)
        val db = support.migrateTo(9, Migrations.MIGRATION_8_9)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun insertLoan(id: String) =
            db.execSQL(
                "INSERT INTO loan (id, created_at, updated_at, created_by_user_id, created_on_device_id, lender, " +
                    "emi_amount, first_emi_date, emis_before_tracking) VALUES (?, 1, 1, 'u1', 'd1', 'HDFC', 450000, " +
                    "'2026-12-05', 0)",
                arrayOf(id),
            )

        fun insertTransaction(
            id: String,
            loanId: String?,
            neutralisedBy: String?,
        ) = db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, state, source, loan_id, " +
                "neutralised_by_loan_id) VALUES (?, 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', 'VERIFIED', " +
                "'MANUAL', ?, ?)",
            arrayOf(id, loanId, neutralisedBy),
        )

        fun insertRule(
            id: String,
            loanId: String?,
        ) = db.execSQL(
            "INSERT INTO recurring_rule (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "name, kind, type, amount, account_id, frequency, repeat_every, start_date, mode, status, loan_id) " +
                "VALUES (?, 1, 1, 'u1', 'd1', 'EMI', 'EMI', 'EXPENSE', 450000, 'a1', 'MONTHLY', 1, '2026-12-05', " +
                "'AUTO', 'ACTIVE', ?)",
            arrayOf(id, loanId),
        )

        shouldThrow<SQLiteConstraintException> { insertTransaction("t0", "missing", null) }
        shouldThrow<SQLiteConstraintException> { insertTransaction("t0", null, "missing") }
        shouldThrow<SQLiteConstraintException> { insertRule("r0", "missing") }
        insertLoan("l1")
        insertTransaction("t1", "l1", null)
        insertTransaction("t2", null, "l1")
        insertRule("r2", "l1")
        // The loan is referenced: it cannot be removed (rows are tombstoned, never deleted).
        shouldThrow<SQLiteConstraintException> { db.execSQL("DELETE FROM loan WHERE id = 'l1'") }
    }

    @Test
    fun `migrate8To9 leaves the full-text content-sync triggers in place and they still fire on the altered table`() {
        support.createAt(8, seed = ::seedV8)

        val db = support.migrateTo(9, Migrations.MIGRATION_8_9)

        // The eight triggers seeded at v8 are not dropped by 8 to 9, and the title written at v8 is still indexed.
        ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
        matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
        assertTriggersMaintainTheIndex(db)
    }

    @Test
    fun `a v8 file database opens through PftDatabase at the current version and its search still works`() {
        support.createAt(8, seed = ::seedV8)

        // The production path: Room drops its content-sync triggers before the migration and recreates them after.
        val pft =
            PftDatabase.create(ApplicationProvider.getApplicationContext(), name = MigrationTestSupport.NAME)
        try {
            val db = pft.openHelper.writableDatabase

            db.version shouldBe PftDatabase.VERSION
            // Room recreated its eight content-sync triggers, and the audit triggers are reinstalled on open.
            ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
            auditTriggerNames(db) shouldBe AuditTriggers.TRIGGER_NAMES.toSet()
            matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
            db.query("SELECT COUNT(*), COUNT(loan_id), COUNT(neutralised_by_loan_id) FROM ledger_transaction").use {
                it.moveToFirst() shouldBe true
                listOf(it.getInt(0), it.getInt(1), it.getInt(2)) shouldBe listOf(2, 0, 0)
            }
            assertTriggersMaintainTheIndex(db)
        } finally {
            pft.close()
        }
    }

    @Test
    fun `migrate9To10 adds the nullable anchor_day column, null on both old rules, changing nothing else`() {
        var before: List<Map<String, String?>> = emptyList()
        var indexesBefore: Set<String> = emptySet()
        support.createAt(9) {
            seedV9(it)
            before = ruleRowsWithout(it, "anchor_day")
            indexesBefore = indexesOf(it, "recurring_rule")
        }

        val db = support.migrateTo(10, Migrations.MIGRATION_9_10)

        db.version shouldBe 10
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "recurring_rule").toSet() shouldBe
            metaColumns + recurringRuleColumns + ruleLoanColumn + ruleAnchorColumn
        db.query("SELECT COUNT(*), COUNT(anchor_day) FROM recurring_rule").use {
            it.moveToFirst() shouldBe true
            listOf(it.getInt(0), it.getInt(1)) shouldBe listOf(2, 0)
        }
        // Every other column of both old rules is exactly as it was, and no index was added or lost.
        before.map { it["id"] } shouldBe listOf("r1", "r2")
        ruleRowsWithout(db, "anchor_day") shouldBe before
        indexesOf(db, "recurring_rule") shouldBe indexesBefore
        db.query("SELECT COUNT(*) FROM loan").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 1
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `migrate9To10 leaves the full-text content-sync triggers in place and writes no content table`() {
        support.createAt(9, seed = ::seedV9)

        val db = support.migrateTo(10, Migrations.MIGRATION_9_10)

        // The eight triggers seeded at v9 are not dropped by 9 to 10, the old titles are still indexed, and the
        // transactions (the content table) are exactly the two that were seeded.
        ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
        matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
        db.query("SELECT COUNT(*) FROM ledger_transaction").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 2
        }
        assertTriggersMaintainTheIndex(db)
    }

    @Test
    fun `a v9 file database opens through PftDatabase at the current version and its rules keep their due dates`() {
        support.createAt(9, seed = ::seedV9)

        // The production path: Room drops its content-sync triggers before the migration and recreates them after.
        val pft =
            PftDatabase.create(ApplicationProvider.getApplicationContext(), name = MigrationTestSupport.NAME)
        try {
            val db = pft.openHelper.writableDatabase

            db.version shouldBe PftDatabase.VERSION
            ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
            auditTriggerNames(db) shouldBe AuditTriggers.TRIGGER_NAMES.toSet()
            matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
            // The old plain rule (the 1st) and the old EMI rule (the 5th) read back with no anchor, and their dates
            // are the same plain monthly dates as before the column existed.
            val rules = runBlocking { pft.recurringRuleDao().allLive() }.associateBy { it.meta.id }
            val monthly = rules.mapValues { RecurringRuleMapper.toModel(it.value, emptySet()) }
            monthly.mapValues { it.value.anchorDay } shouldBe mapOf("r1" to null, "r2" to null)

            fun datesOf(id: String) =
                OccurrenceEngine.dueDates(
                    monthly.getValue(id).schedule,
                    LocalDate.of(2026, 12, 1),
                    LocalDate.of(2027, 3, 31),
                )
            datesOf("r1") shouldBe listOf(LocalDate.of(2026, 12, 1)) + listOf(1, 2, 3).map { LocalDate.of(2027, it, 1) }
            datesOf("r2") shouldBe listOf(LocalDate.of(2026, 12, 5)) + listOf(1, 2, 3).map { LocalDate.of(2027, it, 5) }
        } finally {
            pft.close()
        }
    }

    @Test
    fun `migrate10To11 creates the goal table empty and adds goal_id, null on every old row`() {
        var before: List<Map<String, String?>> = emptyList()
        support.createAt(10) {
            seedV10(it)
            before = transactionRowsWithout(it, "goal_id")
        }

        val db = support.migrateTo(11, Migrations.MIGRATION_10_11)

        db.version shouldBe 11
        // Room lists the embedded meta columns last; the order is not part of the contract, the set is.
        columnsOf(db, "goal").toSet() shouldBe metaColumns + goalColumns
        columnsOf(db, "ledger_transaction").toSet() shouldBe
            metaColumns + transactionColumns + loanLinkColumns + goalLinkColumn
        db.query("SELECT COUNT(*) FROM goal").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 0
        }
        db.query("SELECT COUNT(*), COUNT(goal_id) FROM ledger_transaction").use {
            it.moveToFirst() shouldBe true
            listOf(it.getInt(0), it.getInt(1)) shouldBe listOf(2, 0)
        }
        // Every other column of both old transactions, the rowid the search index joins on included, is as it was.
        before.map { it["id"] to it["loan_id"] } shouldBe listOf("x1" to null, "x2" to "l1")
        transactionRowsWithout(db, "goal_id") shouldBe before
        db.query("SELECT COUNT(*) FROM recurring_rule").use {
            it.moveToFirst() shouldBe true
            it.getInt(0) shouldBe 2
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the migrated goal table and goal_id have the index and keys the entities declare`() {
        support.createAt(10, seed = ::seedV10)

        val db = support.migrateTo(11, Migrations.MIGRATION_10_11)

        indexesOf(db, "ledger_transaction") shouldBe
            setOf(
                "index_ledger_transaction_occurred_at",
                "index_ledger_transaction_account_id_occurred_at",
                "index_ledger_transaction_transfer_group_id",
                "index_ledger_transaction_loan_id",
                "index_ledger_transaction_neutralised_by_loan_id",
                "index_ledger_transaction_goal_id",
            )
        indexColumns(db, "index_ledger_transaction_goal_id") shouldBe listOf("goal_id")
        uniqueIndexesOf(db, "ledger_transaction") shouldBe emptySet()
        foreignKeysOf(db, "ledger_transaction") shouldBe
            setOf(
                Triple("account_id", "account", "id"),
                Triple("loan_id", "loan", "id"),
                Triple("neutralised_by_loan_id", "loan", "id"),
                Triple("goal_id", "goal", "id"),
            )
        indexesOf(db, "goal") shouldBe emptySet()
        foreignKeysOf(db, "goal") shouldBe emptySet()
    }

    @Test
    fun `the migrated goal_id refuses a goal that does not exist and accepts one that does`() {
        support.createAt(10, seed = ::seedV10)
        val db = support.migrateTo(11, Migrations.MIGRATION_10_11)
        db.execSQL("PRAGMA foreign_keys = ON")

        fun link(goalId: String) =
            db.execSQL("UPDATE ledger_transaction SET goal_id = ? WHERE id = 'x1'", arrayOf(goalId))

        shouldThrow<SQLiteConstraintException> { link("missing") }
        db.execSQL(
            "INSERT INTO goal (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "target_amount, saved_before_tracking) VALUES ('g1', 1, 1, 'u1', 'd1', 'Trip', 100000, 0)",
        )
        link("g1")
        // The goal is referenced: it cannot be removed (rows are tombstoned, never deleted).
        shouldThrow<SQLiteConstraintException> { db.execSQL("DELETE FROM goal WHERE id = 'g1'") }
    }

    @Test
    fun `migrate10To11 leaves the full-text content-sync triggers in place and they fire on the altered table`() {
        support.createAt(10, seed = ::seedV10)

        val db = support.migrateTo(11, Migrations.MIGRATION_10_11)

        // The eight triggers seeded at v10 are not dropped by 10 to 11, and the old titles are still indexed.
        ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
        matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
        assertTriggersMaintainTheIndex(db)
    }

    @Test
    fun `a v10 file database opens through PftDatabase at the current version and its search still works`() {
        support.createAt(10, seed = ::seedV10)

        // The production path: Room drops its content-sync triggers before the migration and recreates them after.
        val pft =
            PftDatabase.create(ApplicationProvider.getApplicationContext(), name = MigrationTestSupport.NAME)
        try {
            val db = pft.openHelper.writableDatabase

            db.version shouldBe PftDatabase.VERSION
            ftsTriggerNames(db) shouldBe AuditedTables.ftsSyncTriggers
            auditTriggerNames(db) shouldBe AuditTriggers.TRIGGER_NAMES.toSet()
            matches(db, "transaction_fts", "\"swi*\"") shouldBe setOf("x1")
            db.query("SELECT COUNT(*), COUNT(goal_id), COUNT(loan_id) FROM ledger_transaction").use {
                it.moveToFirst() shouldBe true
                listOf(it.getInt(0), it.getInt(1), it.getInt(2)) shouldBe listOf(2, 0, 1)
            }
            assertTriggersMaintainTheIndex(db)
        } finally {
            pft.close()
        }
    }

    /** Every `ledger_transaction` row by id, with its rowid, as column name to text, without the column [skip]. */
    private fun transactionRowsWithout(
        db: SupportSQLiteDatabase,
        skip: String,
    ): List<Map<String, String?>> = rowsWithout(db, "SELECT rowid, * FROM ledger_transaction ORDER BY id", skip)

    /** The v10 shape: the v9 rows, with the rent transaction `x2` linked to the loan as an EMI. */
    private fun seedV10(db: SupportSQLiteDatabase) {
        seedV9(db)
        db.execSQL("UPDATE ledger_transaction SET loan_id = 'l1' WHERE id = 'x2'")
    }

    /** A new, an edited and a deleted transaction each reach the index: the sync triggers fired. */
    private fun assertTriggersMaintainTheIndex(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "type, direction, amount, occurred_at, account_id, title, state, source) " +
                "VALUES ('x9', 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', 'Zomato dinner', 'VERIFIED', " +
                "'MANUAL')",
        )
        matches(db, "transaction_fts", "\"zomato*\"") shouldBe setOf("x9")
        db.execSQL("UPDATE ledger_transaction SET title = 'Blinkit order' WHERE id = 'x9'")
        matches(db, "transaction_fts", "\"blinkit*\"") shouldBe setOf("x9")
        indexRows(db, "transaction_fts", "\"zomato*\"") shouldBe 0
        db.execSQL("DELETE FROM ledger_transaction WHERE id = 'x9'")
        indexRows(db, "transaction_fts", "\"blinkit*\"") shouldBe 0
    }

    private fun ftsTriggerNames(db: SupportSQLiteDatabase): Set<String> = triggerNames(db, "room_fts_content_sync_%")

    private fun auditTriggerNames(db: SupportSQLiteDatabase): Set<String> = triggerNames(db, "audit_entry_%")

    private fun triggerNames(
        db: SupportSQLiteDatabase,
        pattern: String,
    ): Set<String> =
        db.query("SELECT name FROM sqlite_master WHERE type = 'trigger' AND name LIKE ?", arrayOf(pattern)).use {
            generateSequence { if (it.moveToNext()) it.getString(0) else null }.toSet()
        }

    /** The v9 shape: the v8 rows plus a loan and its EMI rule `r2` (the plain rule `r1` is the v8 one). */
    private fun seedV9(db: SupportSQLiteDatabase) {
        seedV8(db)
        db.execSQL(
            "INSERT INTO loan (id, created_at, updated_at, created_by_user_id, created_on_device_id, lender, " +
                "emi_amount, first_emi_date, emis_before_tracking) VALUES ('l1', 1, 1, 'u1', 'd1', 'HDFC', 450000, " +
                "'2026-12-05', 0)",
        )
        db.execSQL(
            "INSERT INTO recurring_rule (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "name, kind, type, amount, account_id, frequency, repeat_every, start_date, mode, status, loan_id) " +
                "VALUES ('r2', 1, 1, 'u1', 'd1', 'HDFC', 'EMI', 'EXPENSE', 450000, 'a1', 'MONTHLY', 1, " +
                "'2026-12-05', 'AUTO', 'ACTIVE', 'l1')",
        )
    }

    /** Every `recurring_rule` row by id, each as column name to its text, without the column [skip]. */
    private fun ruleRowsWithout(
        db: SupportSQLiteDatabase,
        skip: String,
    ): List<Map<String, String?>> = rowsWithout(db, "SELECT * FROM recurring_rule ORDER BY id", skip)

    /** The rows of [sql], each as column name to its text, without the column [skip]. */
    private fun rowsWithout(
        db: SupportSQLiteDatabase,
        sql: String,
        skip: String,
    ): List<Map<String, String?>> =
        db.query(sql).use { cursor ->
            val names = cursor.columnNames.filter { it != skip }
            generateSequence { if (cursor.moveToNext()) cursor else null }
                .map { row -> names.associateWith { row.getString(row.getColumnIndexOrThrow(it)) } }
                .toList()
        }

    private fun seedV8(db: SupportSQLiteDatabase) {
        seedV7(db)
        db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, title, state, source) " +
                "VALUES ('x2', 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 1500000, 1, 'a1', 'Rent', 'VERIFIED', 'MANUAL')",
        )
        db.execSQL(
            "INSERT INTO recurring_rule (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "name, kind, type, amount, account_id, frequency, repeat_every, start_date, mode, status) " +
                "VALUES ('r1', 1, 1, 'u1', 'd1', 'Rent', 'RECURRING', 'EXPENSE', 1500000, 'a1', 'MONTHLY', 1, " +
                "'2026-12-01', 'AUTO', 'ACTIVE')",
        )
    }

    private fun seedV7(db: SupportSQLiteDatabase) {
        seedV6(db)
        db.execSQL(
            "INSERT INTO budget (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "period_type, anchor_date, counting_mode, scope_kind, alert_threshold_bps) " +
                "VALUES ('b1', 1, 1, 'u1', 'd1', 'Food', 'MONTHLY', '2026-11-01', 'AUTO', 'OVERALL', 8000)",
        )
    }

    private fun seedV6(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', 0)",
        )
        db.execSQL(
            "INSERT INTO category (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "parent_id, kind, name, colour, sort_order, system_key) " +
                "VALUES ('c1', 1, 1, 'u1', 'd1', NULL, 'EXPENSE', 'Food', 'coral', 0, NULL)",
        )
        db.execSQL(
            "INSERT INTO tag (id, created_at, updated_at, created_by_user_id, created_on_device_id, name) " +
                "VALUES ('t1', 1, 1, 'u1', 'd1', 'Travel')",
        )
        db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, title, state, source) " +
                "VALUES ('x1', 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', 'Swiggy order', 'VERIFIED', 'MANUAL')",
        )
        // The helper builds the v6 database with Room's eight full-text content-sync triggers already in
        // place, so migrate6To7 can prove the 6 to 7 migration does not drop them (no seeding needed here).
    }

    private val budgetColumns =
        setOf(
            "name" to "TEXT",
            "period_type" to "TEXT",
            "anchor_date" to "TEXT",
            "custom_end_date" to "TEXT",
            "counting_mode" to "TEXT",
            "scope_kind" to "TEXT",
            "alert_threshold_bps" to "INTEGER",
        )

    private val recurringRuleColumns =
        setOf(
            "name" to "TEXT",
            "kind" to "TEXT",
            "type" to "TEXT",
            "amount" to "INTEGER",
            "account_id" to "TEXT",
            "to_account_id" to "TEXT",
            "category_id" to "TEXT",
            "frequency" to "TEXT",
            "repeat_every" to "INTEGER",
            "start_date" to "TEXT",
            "end_date" to "TEXT",
            "max_count" to "INTEGER",
            "mode" to "TEXT",
            "status" to "TEXT",
            "status_since" to "TEXT",
        )

    private val loanColumns =
        setOf(
            "lender" to "TEXT",
            "name" to "TEXT",
            "account_fragment" to "TEXT",
            "emi_amount" to "INTEGER",
            "first_emi_date" to "TEXT",
            "tenure_months" to "INTEGER",
            "emis_before_tracking" to "INTEGER",
            "principal" to "INTEGER",
            "interest_rate_bps" to "INTEGER",
            "closed_on" to "TEXT",
        )

    private val loanLinkColumns = setOf("loan_id" to "TEXT", "neutralised_by_loan_id" to "TEXT")

    private val ruleLoanColumn = setOf("loan_id" to "TEXT")

    private val ruleAnchorColumn = setOf("anchor_day" to "INTEGER")

    private val goalLinkColumn = setOf("goal_id" to "TEXT")

    private val goalColumns =
        setOf(
            "name" to "TEXT",
            "target_amount" to "INTEGER",
            "target_date" to "TEXT",
            "saved_before_tracking" to "INTEGER",
        )

    private val occurrenceColumns =
        setOf(
            "rule_id" to "TEXT",
            "due_date" to "TEXT",
            "state" to "TEXT",
            "transaction_id" to "TEXT",
        )

    private val revisionColumns =
        setOf(
            "budget_id" to "TEXT",
            "effective_from" to "TEXT",
            "limit_amount" to "INTEGER",
        )

    private fun seedV5(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', 0)",
        )

        fun transaction(
            id: String,
            title: String?,
            description: String?,
        ) = db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, title, description, " +
                "state, source) VALUES (?, 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', ?, ?, 'VERIFIED', 'MANUAL')",
            arrayOf(id, title, description),
        )
        transaction("x1", "Swiggy order", "lunch at work")
        transaction("x2", "Rent", null)
        db.execSQL(
            "INSERT INTO transaction_line (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "transaction_id, position, amount, note) VALUES ('l1', 1, 1, 'u1', 'd1', 'x1', 1, 500, 'Notebook')",
        )
    }

    private fun seedV4(db: SupportSQLiteDatabase) {
        // Parents before children: the foreign keys are enforced on both engines.
        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', -500)",
        )
        db.execSQL(
            "INSERT INTO category (id, created_at, updated_at, created_by_user_id, created_on_device_id, " +
                "parent_id, kind, name, colour, sort_order, system_key) " +
                "VALUES ('c1', 1, 1, 'u1', 'd1', NULL, 'EXPENSE', 'Food', 'coral', 0, NULL)",
        )
        db.execSQL(
            "INSERT INTO tag (id, created_at, updated_at, created_by_user_id, created_on_device_id, name) " +
                "VALUES ('t1', 1, 1, 'u1', 'd1', 'Travel')",
        )
    }

    private val metaColumns =
        setOf(
            "id" to "TEXT",
            "created_at" to "INTEGER",
            "updated_at" to "INTEGER",
            "created_by_user_id" to "TEXT",
            "created_on_device_id" to "TEXT",
            "deleted_at" to "INTEGER",
            "archived_at" to "INTEGER",
        )

    private val transactionColumns =
        setOf(
            "type" to "TEXT",
            "direction" to "TEXT",
            "amount" to "INTEGER",
            "occurred_at" to "INTEGER",
            "account_id" to "TEXT",
            "title" to "TEXT",
            "description" to "TEXT",
            "state" to "TEXT",
            "source" to "TEXT",
            "bank_ref" to "TEXT",
            "source_message_id" to "TEXT",
            "account_fragment" to "TEXT",
            "transfer_group_id" to "TEXT",
        )

    private val lineColumns =
        setOf(
            "transaction_id" to "TEXT",
            "position" to "INTEGER",
            "amount" to "INTEGER",
            "category_id" to "TEXT",
            "note" to "TEXT",
        )

    /** The names of the indexes declared on [table] (origin `c`: `CREATE INDEX`, not keys). */
    private fun indexesOf(
        db: SupportSQLiteDatabase,
        table: String,
    ): Set<String> =
        db.query("SELECT name FROM pragma_index_list(?) WHERE origin = 'c'", arrayOf(table)).use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet()
        }

    /** The names of the `UNIQUE` indexes declared on [table] with `CREATE UNIQUE INDEX`. */
    private fun uniqueIndexesOf(
        db: SupportSQLiteDatabase,
        table: String,
    ): Set<String> =
        db.query("SELECT name FROM pragma_index_list(?) WHERE origin = 'c' AND \"unique\" = 1", arrayOf(table)).use {
            generateSequence { if (it.moveToNext()) it.getString(0) else null }.toSet()
        }

    /** The columns of [index], in index order. */
    private fun indexColumns(
        db: SupportSQLiteDatabase,
        index: String,
    ): List<String> =
        db.query("SELECT name FROM pragma_index_info(?) ORDER BY seqno", arrayOf(index)).use {
            generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
        }

    /** `(from column, referenced table, referenced column)` of every foreign key of [table]. */
    private fun foreignKeysOf(
        db: SupportSQLiteDatabase,
        table: String,
    ): Set<Triple<String, String, String>> =
        db.query("SELECT \"from\", \"table\", \"to\" FROM pragma_foreign_key_list(?)", arrayOf(table)).use { cursor ->
            generateSequence {
                if (cursor.moveToNext()) Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2)) else null
            }.toSet()
        }

    @Test
    fun `createAt builds an older schema version with the audit row and the seeded rows`() {
        support.createAt(2) {
            it.execSQL(
                "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                    "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', 700)",
            )
        }

        val db = support.migrateTo(2)

        db.version shouldBe 2
        db.query("SELECT name, opening_balance FROM account WHERE id = 'a1'").use {
            it.moveToFirst() shouldBe true
            it.getString(0) shouldBe "Cash"
            it.getLong(1) shouldBe 700L
        }
        support.auditRowCount(db) shouldBe 1
    }

    @Test
    fun `the support rejects a database whose audit trigger was lost in a migration`() {
        support.createV1(installAuditTriggers = false)

        val failure = shouldThrow<AssertionError> { support.migrateTo(1) }

        failure.message.orEmpty().contains(AuditTriggers.NO_UPDATE) shouldBe true
    }

    @Test
    fun `the seeded audit row of a migrated database is still undeletable`() {
        support.createV1()
        val db = support.migrateTo(1)

        shouldThrow<SQLiteConstraintException> {
            db.execSQL("DELETE FROM audit_entry WHERE id = ?", arrayOf(MigrationTestSupport.SEED_AUDIT_ID))
        }
        support.auditRowCount(db) shouldBe 1
    }

    /** `name to type` of every column of [table], in table order. */
    private fun columnsOf(
        db: SupportSQLiteDatabase,
        table: String,
    ): List<Pair<String, String>> =
        db.query("SELECT name, type FROM pragma_table_info(?)", arrayOf(table)).use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) to cursor.getString(1) else null }.toList()
        }
}
