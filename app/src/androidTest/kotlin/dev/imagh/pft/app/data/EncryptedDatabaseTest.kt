// An instrumented test on the owner's emulator, never shipped: it prints its own timing (a duration,
// no data) straight to logcat. Production code logs only through SafeLog (detekt ForbiddenImport).
@file:Suppress("ForbiddenImport")

package dev.imagh.pft.app.data

import android.database.sqlite.SQLiteException
import android.system.Os
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import dev.imagh.pft.app.data.diagnostics.cipherVersion
import dev.imagh.pft.app.data.diagnostics.isEncryptedDatabaseFile
import dev.imagh.pft.app.security.AndroidKeystoreKek
import dev.imagh.pft.app.security.DbKeyManager
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * The encrypted app database on the `pft35` emulator (PRD SEC-1): [DatabaseFactory] over the real
 * SQLCipher native library, a real Keystore KEK and [PftDatabase]. This is what proves the
 * Room 2.7.1 and sqlcipher-android 4.17.0 pairing, the audit triggers on an encrypted file, and that
 * a database reopens with the managed key through a fresh manager and a fresh [PftDatabase]. It also
 * pins what the bundled library is made of (SQLite floor, crypto provider), so a downgrade fails here:
 * the dependency scan cannot see inside a native library.
 *
 * The tests run inside the app's process, so they use their own database name, Keystore alias and a
 * subdirectory of `noBackupFilesDir`, and never touch the app's real `pft.db` or key.
 */
class EncryptedDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "encrypted-database-test.db"
    private val databaseFile = context.getDatabasePath(name)
    private val dir = File(context.noBackupFilesDir, "encrypted-database-test")
    private val keyFile = File(dir, DbKeyManager.KEY_FILE_NAME)
    private val backupDir = File(dir, "backups")
    private val kek = AndroidKeystoreKek(alias = TEST_ALIAS)
    private val opened = mutableListOf<PftDatabase>()

    private fun keys() = DbKeyManager(keyFile, databaseFile, kek) { DbKeyManager.fsyncDirectory(it) }

    private fun backup(
        databaseFile: File = this.databaseFile,
        versionFile: File = File(dir, "schema_version"),
    ) = PreMigrationBackup(databaseFile, backupDir, versionFile, PftDatabase.VERSION)

    /** A fresh manager, backup and database every call, as after an app restart. */
    private fun open(): PftDatabase =
        DatabaseFactory(context, name, keys(), backup()) { DatabaseFactory.sqlCipherOpenHelperFactory(it) }
            .open()
            .also { opened += it }

    private fun keyCopy(): ByteArray = keys().useKey { it.copyOf() }

    private fun SupportSQLiteDatabase.putSetting(
        key: String,
        value: String,
    ) = execSQL(
        "INSERT OR REPLACE INTO app_setting (`key`, value, updated_at) VALUES (?, ?, ?)",
        arrayOf<Any>(key, value, 1L),
    )

    private fun SupportSQLiteDatabase.setting(key: String): String? =
        query("SELECT value FROM app_setting WHERE `key` = ?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    /** Every trigger a fresh database has: the audit triggers and Room's full-text sync triggers, sorted. */
    private fun allTriggers() = (AuditTriggers.TRIGGER_NAMES + FtsSyncTriggers.NAMES).sorted()

    private fun SupportSQLiteDatabase.triggerNames(): List<String> =
        query("SELECT name FROM sqlite_master WHERE type = 'trigger'").use { c ->
            generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
        }

    private fun settingDirectly(
        file: File,
        key: String,
    ): String? =
        openDirectly(file, keyCopy()).use { db ->
            db.rawQuery("SELECT value FROM app_setting WHERE `key` = ?", arrayOf(key)).use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }

    private fun SupportSQLiteDatabase.firstString(sql: String): String =
        query(sql).use {
            it.moveToFirst()
            it.getString(0)
        }

    private fun header(file: File): ByteArray =
        ByteArray(16).also { file.inputStream().use { input -> input.read(it) } }

    /**
     * [block] fails with exactly this type, unwrapped: the launch screen's `StartFailure.of` reads the thrown type
     * to report a damaged or wrongly keyed file (PFT-H2a).
     */
    private fun assertNotADatabase(block: () -> Unit) {
        val thrown = assertThrows(SQLiteException::class.java) { block() }
        assertEquals(SQLiteNotADatabaseException::class.java, thrown.javaClass)
    }

    private fun cleanUp() {
        opened.forEach { if (it.isOpen) it.close() }
        opened.clear()
        context.deleteDatabase(name)
        dir.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(TEST_ALIAS)
    }

    @Before
    fun loadNativeLibraryAndClean() {
        System.loadLibrary("sqlcipher")
        cleanUp()
    }

    @After
    fun after() = cleanUp()

    @Test
    fun theFileOnDiskIsEncrypted() {
        val started = System.nanoTime()
        val db = open()
        val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
        Log.i(TAG, "first open (key creation, key derivation, schema creation) took $millis ms")
        db.openHelper.writableDatabase.putSetting("k", PLAINTEXT_MARKER)
        db.close()

        assertFalse("the file must not start with the SQLite header", header(databaseFile).contentEquals(SQLITE_HEADER))
        assertFalse(
            "the value must not be readable in the file",
            databaseFile.readBytes().containsRun(PLAINTEXT_MARKER.toByteArray()),
        )
    }

    /**
     * SQLite before 3.51.3 can corrupt a WAL database when two connections write or checkpoint at once
     * (https://www.sqlite.org/wal.html). The floor also excludes the 3.50.7 and 3.44.6 backports.
     */
    @Test
    fun theBundledSqliteHasTheWalResetFix() {
        val version = open().openHelper.writableDatabase.firstString("SELECT sqlite_version()")
        val (major, minor, patch) = version.split('.').map(String::toInt)

        assertTrue(
            "SQLite $version is older than the WAL-reset fix",
            major * MAJOR_STEP + minor * MINOR_STEP + patch >= WAL_RESET_FIX_VERSION,
        )
    }

    /** A change of crypto provider changes what protects the file and what an open costs. */
    @Test
    fun theCryptoProviderIsLibTomCrypt() {
        val provider = open().openHelper.writableDatabase.firstString("PRAGMA cipher_provider")

        assertEquals("libtomcrypt", provider)
    }

    /** The diagnostics read's two answers (PFT-H2b), which the JVM tests cannot get from SQLCipher itself. */
    @Test
    fun theDiagnosticsReadsFindTheRealFileEncryptedAndNameTheCipher() {
        val version = cipherVersion(open().openHelper.readableDatabase)

        assertEquals(true, isEncryptedDatabaseFile(databaseFile))
        assertTrue("no SQLCipher version on the encrypted file: $version", version?.startsWith("4.") == true)
    }

    /** Why "encrypted" is read from the file: SQLCipher names its version on a plaintext file too. */
    @Test
    fun aPlaintextFileOpenedThroughSqlCipherHasACipherVersionAndReadsNotEncrypted() {
        val plain = File(databaseFile.parentFile, "encrypted-database-test-plain.db")
        try {
            SQLiteDatabase.openOrCreateDatabase(plain, ByteArray(0), null, null).use { db ->
                db.execSQL("CREATE TABLE t (x)")

                val version = cipherVersion(db)

                assertTrue("no SQLCipher version on a plaintext file: $version", version?.startsWith("4.") == true)
            }

            assertEquals(false, isEncryptedDatabaseFile(plain))
            assertArrayEquals(SQLITE_HEADER, header(plain))
        } finally {
            SQLiteDatabase.deleteDatabase(plain)
        }
    }

    @Test
    fun theDatabaseRunsInWriteAheadLogMode() {
        val journalMode =
            open().openHelper.writableDatabase.query("PRAGMA journal_mode").use {
                it.moveToFirst()
                it.getString(0)
            }

        assertEquals("wal", journalMode.lowercase())
    }

    @Test
    fun aWrongKeyFailsToOpenAndLeavesTheFileUntouched() {
        open().apply { openHelper.writableDatabase.putSetting("k", "v") }.close()
        val before = databaseFile.readBytes()
        val wrong = keyCopy().also { it[0] = (it[0].toInt() xor 1).toByte() }

        assertNotADatabase { openDirectly(databaseFile, wrong) }

        assertArrayEquals(before, databaseFile.readBytes())
    }

    @Test
    fun anAllZeroKeyDoesNotOpenIt() {
        open().apply { openHelper.writableDatabase.putSetting("k", "v") }.close()
        val before = databaseFile.readBytes()

        assertNotADatabase { openDirectly(databaseFile, ByteArray(32)) }

        assertArrayEquals(before, databaseFile.readBytes())
    }

    @Test
    fun theManagedKeyReopensItThroughAFreshManagerAndAFreshDatabase() {
        val first = open()
        first.openHelper.writableDatabase.putSetting("k", "value-1")
        first.close()

        val second = open()

        assertTrue(second !== first)
        assertEquals("value-1", second.openHelper.writableDatabase.setting("k"))
    }

    @Test
    fun theManagedKeyAlsoOpensItDirectlyWithSqlCipher() {
        open().apply { openHelper.writableDatabase.putSetting("k", "value-2") }.close()

        assertEquals("value-2", settingDirectly(databaseFile, "k"))
    }

    @Test
    fun laterConnectionsAreKeyedToo() {
        // SQLCipher keeps the key array it was given and re-keys every connection it opens later, so
        // concurrent readers (which open extra connections in WAL mode) prove the array is still intact.
        val db = open()
        db.openHelper.writableDatabase.putSetting("k", "v")
        val pool = Executors.newFixedThreadPool(8)
        try {
            val reads =
                (1..8).map {
                    pool.submit(
                        Callable {
                            repeat(25) { assertEquals("v", db.openHelper.readableDatabase.setting("k")) }
                        },
                    )
                }
            reads.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun theAuditTriggersAreInstalledAndEnforcedOnTheEncryptedDatabase() {
        val db = open().openHelper.writableDatabase
        db.execSQL(
            "INSERT INTO audit_entry (id, entity_type, entity_id, action, changes_json, user_id, device_id, " +
                "source, at) VALUES ('a1', 'user_profile', 'u1', 'CREATE', '{}', 'u1', 'd1', 'MANUAL', 1000)",
        )

        assertEquals(allTriggers(), db.triggerNames().sorted())
        assertThrows(SQLiteException::class.java) { db.execSQL("UPDATE audit_entry SET action = 'DELETE'") }
        assertThrows(SQLiteException::class.java) { db.execSQL("DELETE FROM audit_entry") }
    }

    @Test
    fun foreignKeysAreEnforcedOnTheEncryptedDatabase() {
        // The [Verify] item of plan §4 for `category.parent_id`: Room switches foreign keys on for the
        // SQLCipher engine too, not only for the framework SQLite the Robolectric test runs on.
        val db = open().openHelper.writableDatabase

        fun insert(
            id: String,
            parent: String?,
        ) = db.execSQL(
            "INSERT INTO category (id, created_at, updated_at, created_by_user_id, created_on_device_id, parent_id, " +
                "kind, name, colour, sort_order) VALUES (?, 1, 1, 'u1', 'd1', ?, 'EXPENSE', ?, 'slate', 0)",
            arrayOf(id, parent, id),
        )

        insert("parent", null)
        insert("child", "parent")

        assertThrows(SQLiteException::class.java) { insert("orphan", "no-such-parent") }
    }

    @Test
    fun theLoanLinkColumnsAreEnforcedOnTheEncryptedDatabase() {
        // Slice F (v9): `ledger_transaction.loan_id` and `neutralised_by_loan_id` refer to `loan(id)`; the SQLCipher
        // engine must refuse a link to a loan that does not exist, as the framework SQLite does in the unit tests.
        val db = open().openHelper.writableDatabase
        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', 0)",
        )
        db.execSQL(
            "INSERT INTO loan (id, created_at, updated_at, created_by_user_id, created_on_device_id, lender, " +
                "emi_amount, first_emi_date, emis_before_tracking) VALUES ('l1', 1, 1, 'u1', 'd1', 'HDFC', 450000, " +
                "'2026-12-05', 0)",
        )

        fun insert(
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

        insert("t1", "l1", null)
        insert("t2", null, "l1")
        assertThrows(SQLiteException::class.java) { insert("t3", "no-such-loan", null) }
        assertThrows(SQLiteException::class.java) { insert("t4", null, "no-such-loan") }
    }

    @Test
    fun theGoalLinkColumnIsEnforcedOnTheEncryptedDatabase() {
        // Slice G (v11): `ledger_transaction.goal_id` refers to `goal(id)`.
        val db = open().openHelper.writableDatabase
        db.execSQL(
            "INSERT INTO account (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "type, currency, opening_balance) VALUES ('a1', 1, 1, 'u1', 'd1', 'Cash', 'CASH', 'INR', 0)",
        )
        db.execSQL(
            "INSERT INTO goal (id, created_at, updated_at, created_by_user_id, created_on_device_id, name, " +
                "target_amount, saved_before_tracking) VALUES ('g1', 1, 1, 'u1', 'd1', 'Trip', 100000, 0)",
        )

        fun insert(
            id: String,
            goalId: String,
        ) = db.execSQL(
            "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                "created_on_device_id, type, direction, amount, occurred_at, account_id, state, source, goal_id) " +
                "VALUES (?, 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, 'a1', 'VERIFIED', 'MANUAL', ?)",
            arrayOf(id, goalId),
        )

        insert("t1", "g1")
        assertThrows(SQLiteException::class.java) { insert("t2", "no-such-goal") }
    }

    @Test
    fun aLostTriggerIsRepairedWhenTheEncryptedDatabaseIsReopened() {
        val first = open()
        first.openHelper.writableDatabase.execSQL("DROP TRIGGER ${AuditTriggers.NO_UPDATE}")
        first.close()

        val names = open().openHelper.writableDatabase.triggerNames()

        assertEquals(allTriggers(), names.sorted())
    }

    @Test
    fun aDamagedDatabaseFailsToOpenAndIsNeverDeleted() {
        // SQLCipher's default error handler would delete a corrupt plain SQLite file; with a codec it must not.
        open().apply { openHelper.writableDatabase.putSetting("k", "v") }.close()
        val damaged = databaseFile.readBytes().also { for (i in 0 until 16) it[i] = (it[i].toInt() xor 0x5A).toByte() }
        databaseFile.writeBytes(damaged)

        assertNotADatabase { open() }

        assertTrue(databaseFile.exists())
        assertArrayEquals(damaged, databaseFile.readBytes())
        assertTrue(keyFile.exists())
    }

    @Test
    fun aBackupOfTheEncryptedDatabaseIsEncryptedPrivateAndRestorableWithItsLog() {
        val live = open().openHelper.writableDatabase
        // Keep committed rows in the write-ahead log, as after an unclean stop with the database closed.
        live.query("PRAGMA wal_autocheckpoint = 0").close()
        live.putSetting("k", "only-in-the-log")
        val wal = File(databaseFile.path + "-wal")
        assertTrue("the row must still be in the log for this test to mean anything", wal.length() > 0)
        val image = File(databaseFile.parentFile, "encrypted-database-test-image.db")
        val restored = File(databaseFile.parentFile, "encrypted-database-test-restored.db")
        try {
            databaseFile.copyTo(image, overwrite = true)
            wal.copyTo(File(image.path + "-wal"), overwrite = true)

            // No version was ever recorded for the image, so it is backed up as v0 (unknown).
            val copy = backup(image, versionFile = File(dir, "image_schema_version")).backUpIfOlder()!!

            assertEquals("pre-migration-v0.db", copy.name)
            assertFalse(header(copy).contentEquals(SQLITE_HEADER))
            assertEquals(MODE_0600, Os.stat(copy.path).st_mode and MODE_BITS)
            assertEquals(MODE_0700, Os.stat(backupDir.path).st_mode and MODE_BITS)
            copy.copyTo(restored, overwrite = true)
            File(backupDir, copy.name + "-wal").copyTo(File(restored.path + "-wal"), overwrite = true)
            assertEquals("only-in-the-log", settingDirectly(restored, "k"))
        } finally {
            SQLiteDatabase.deleteDatabase(image)
            SQLiteDatabase.deleteDatabase(restored)
        }
    }

    private fun openDirectly(
        file: File,
        key: ByteArray,
    ): SQLiteDatabase = SQLiteDatabase.openDatabase(file.path, key, null, SQLiteDatabase.OPEN_READWRITE, null, null)

    private fun ByteArray.containsRun(needle: ByteArray): Boolean =
        (0..size - needle.size).any { start ->
            needle.indices.all {
                this[
                    start +
                        it,
                ] ==
                    needle[it]
            }
        }

    private companion object {
        /** SQLite's own version numbering: major * 1_000_000 + minor * 1_000 + patch. */
        const val MAJOR_STEP = 1_000_000
        const val MINOR_STEP = 1_000
        const val WAL_RESET_FIX_VERSION = 3_051_003
        const val TAG = "EncryptedDatabaseTest"
        const val NANOS_PER_MILLI = 1_000_000
        const val MODE_BITS = 0b111_111_111
        const val MODE_0600 = 0b110_000_000
        const val MODE_0700 = 0b111_000_000
        const val TEST_ALIAS = "pft_test_encrypted_db_kek"
        const val PLAINTEXT_MARKER = "PLAINTEXT-MARKER-should-not-appear-in-the-file"
        val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
