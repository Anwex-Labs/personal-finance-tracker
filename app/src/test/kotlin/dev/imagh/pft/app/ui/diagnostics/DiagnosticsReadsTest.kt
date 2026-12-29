package dev.imagh.pft.app.ui.diagnostics

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackup
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.diagnostics.cipherVersion
import dev.imagh.pft.app.data.diagnostics.isEncryptedDatabaseFile
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.recurring.ForegroundCatchUp
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.ledger.fakes.TestClock
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * What the diagnostics screen reads (slice H H2b, plan HD9, HD10) over a real in-memory database, a real lock and the
 * test's own app storage. Robolectric's SQLite is plain, so SQLCipher's answer is given by a stand-in open helper
 * here and the encrypted file by bytes of the test's own; the instrumented `EncryptedDatabaseTest` asks the real
 * ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsReadsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val backups = File(context.noBackupFilesDir, PreMigrationBackup.DIR_NAME)
    private val databaseFile = context.getDatabasePath(PftDatabase.NAME)

    @Before
    @After
    fun cleanStorage() {
        backups.deleteRecursively()
        databaseFile.delete()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun reads(
        database: PftDatabase = this.database,
        lock: AppLock = testAppLock(),
        lastRun: StateFlow<CatchUpRun?> = MutableStateFlow(null),
        context: Context = this.context,
        io: CoroutineDispatcher = Dispatchers.IO,
    ) = DiagnosticsReads(AppServices(database, TestClock()), database, context, lock, lastRun, io)

    private fun writeDatabaseFile(bytes: ByteArray) {
        databaseFile.parentFile!!.mkdirs()
        databaseFile.writeBytes(bytes)
    }

    private fun totalChanges(): Int =
        database.openHelper.writableDatabase.query("SELECT total_changes()").use {
            it.moveToFirst()
            it.getInt(0)
        }

    private suspend fun auditRows() = database.diagnosticsDao().counts().auditEntries

    /** A real database whose open helper records the reads and answers SQLCipher's question with [cipher]. */
    private fun watched(
        cipher: String?,
        log: ReadLog = ReadLog(),
    ): PftDatabase =
        PftDatabase.create(context, name = null) { configuration ->
            val real = FrameworkSQLiteOpenHelperFactory().create(configuration)
            object : SupportSQLiteOpenHelper by real {
                override val writableDatabase get() = Watched(real.writableDatabase, cipher, log)
                override val readableDatabase get() = Watched(real.readableDatabase, cipher, log)
            }
        }

    /** Each statement read and each transaction begun ([BEGIN]), with whether a transaction was open, in order. */
    private class ReadLog {
        val events = mutableListOf<Pair<String, Boolean>>()
    }

    private class Watched(
        private val real: SupportSQLiteDatabase,
        private val cipher: String?,
        private val log: ReadLog,
    ) : SupportSQLiteDatabase by real {
        private fun note(sql: String) {
            log.events += sql to real.inTransaction()
        }

        override fun query(query: String): Cursor {
            note(query)
            return if (query == CIPHER_QUERY && cipher != null) answer(cipher) else real.query(query)
        }

        override fun query(query: SupportSQLiteQuery): Cursor {
            note(query.sql)
            return real.query(query)
        }

        override fun query(
            query: SupportSQLiteQuery,
            cancellationSignal: CancellationSignal?,
        ): Cursor {
            note(query.sql)
            return real.query(query, cancellationSignal)
        }

        override fun beginTransaction() {
            note(BEGIN)
            real.beginTransaction()
        }

        override fun beginTransactionNonExclusive() {
            note(BEGIN)
            real.beginTransactionNonExclusive()
        }
    }

    @Test
    fun `the schema version is the one this build expects and the one the open database carries`() =
        runSuspending {
            val state = reads().read()
            state.schemaVersion shouldBe PftDatabase.VERSION
            state.openSchemaVersion shouldBe PftDatabase.VERSION

            database.openHelper.writableDatabase.version = OTHER_VERSION
            val other = reads().read()
            database.openHelper.writableDatabase.version = PftDatabase.VERSION

            other.schemaVersion shouldBe PftDatabase.VERSION
            other.openSchemaVersion shouldBe OTHER_VERSION
        }

    @Test
    fun `a file with SQLite's plain header reads as not encrypted`() =
        runSuspending {
            writeDatabaseFile(PLAIN_HEADER + ByteArray(FILE_BYTES))

            reads().read().encrypted shouldBe false
        }

    @Test
    fun `a file with other header bytes reads as encrypted, the last of the sixteen included`() =
        runSuspending {
            val lastByteDiffers = PLAIN_HEADER.copyOf().also { it[it.lastIndex] = 1 }
            listOf(ByteArray(FILE_BYTES) { (it + 7).toByte() }, lastByteDiffers).forEach { bytes ->
                writeDatabaseFile(bytes)

                reads().read().encrypted shouldBe true
            }
        }

    @Test
    fun `a header that cannot be read is unknown, never encrypted`() =
        runSuspending {
            reads().read().encrypted shouldBe null

            listOf(ByteArray(0), ByteArray(15) { 9 }).forEach { short ->
                writeDatabaseFile(short)
                reads().read().encrypted shouldBe null
            }

            // Something that is there and cannot be read as a file.
            databaseFile.delete()
            databaseFile.mkdirs()
            isEncryptedDatabaseFile(databaseFile) shouldBe null
        }

    @Test
    fun `the package and the files are read on the io dispatcher and the lock on the caller's thread`() =
        runSuspending {
            val executor = Executors.newSingleThreadExecutor()
            try {
                val ioThread = executor.submit<Thread> { Thread.currentThread() }.get()
                val asked = CopyOnWriteArrayList<Pair<String, Thread>>()

                fun note(what: String) {
                    asked += what to Thread.currentThread()
                }
                val watchedContext =
                    object : ContextWrapper(context) {
                        override fun getPackageManager(): PackageManager {
                            note("package")
                            return super.getPackageManager()
                        }

                        override fun getNoBackupFilesDir(): File {
                            note("copies")
                            return super.getNoBackupFilesDir()
                        }

                        override fun getDatabasePath(name: String): File {
                            note("database file")
                            return super.getDatabasePath(name)
                        }
                    }
                var lockThread: Thread? = null
                val lock =
                    AppLock(
                        {
                            lockThread = Thread.currentThread()
                            Availability.AVAILABLE
                        },
                        { 0L },
                        AutoLockTimeout.M1,
                        onForegroundUnlocked = {},
                    )
                val caller = Thread.currentThread()

                reads(lock = lock, context = watchedContext, io = executor.asCoroutineDispatcher()).read()

                asked.map { it.first }.toSortedSet() shouldBe sortedSetOf("copies", "database file", "package")
                asked.filter { it.second !== ioThread }.map { it.first } shouldBe emptyList()
                lockThread shouldBe caller
            } finally {
                executor.shutdown()
            }
        }

    @Test
    fun `plain SQLite reports no cipher version`() =
        runSuspending {
            reads().read().cipherVersion shouldBe null
        }

    @Test
    fun `the cipher version is what the open database answers`() =
        runSuspending {
            val encrypted = watched(cipher = "4.17.0 community")
            try {
                reads(database = encrypted).read().cipherVersion shouldBe "4.17.0 community"
            } finally {
                encrypted.closeWhenIdle()
            }
        }

    @Test
    fun `a missing or blank cipher version is no version`() {
        val real = database.openHelper.readableDatabase

        fun answering(cursor: Cursor) =
            object : SupportSQLiteDatabase by real {
                override fun query(query: String): Cursor = if (query == CIPHER_QUERY) cursor else real.query(query)
            }

        cipherVersion(answering(MatrixCursor(arrayOf("cipher_version")))) shouldBe null
        listOf(null, "", "  ").forEach { blank -> cipherVersion(answering(answer(blank))) shouldBe null }
        cipherVersion(answering(answer("4.17.0 community"))) shouldBe "4.17.0 community"
    }

    @Test
    fun `the SQLite version is the one the open database reports`() =
        runSuspending {
            val reported =
                database.openHelper.readableDatabase.query("SELECT sqlite_version()").use {
                    it.moveToFirst()
                    it.getString(0)
                }

            reads().read().sqliteVersion shouldBe reported
        }

    @Test
    fun `the mismatch count is 0 after service writes and 1 after a write that breaks a sum`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val spent = world.spend(AT, world.item(AMOUNT, world.groceries), world.item(AMOUNT, world.dining))
            world.spend(AT, world.item(AMOUNT))
            reads().read().breakdownMismatches shouldBe 0

            val line =
                database.transactionLineDao().byId(
                    spent.lines
                        .first()
                        .meta.id.value,
                )!!
            database.transactionLineDao().update(line.copy(amount = AMOUNT + 1))

            reads().read().breakdownMismatches shouldBe 1
        }

    @Test
    fun `the counts are those of the open database`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            world.spend(AT, world.item(AMOUNT))

            val counts = reads().read().counts

            counts shouldBe database.diagnosticsDao().counts()
            counts.transactions shouldBe 1
        }

    @Test
    fun `the last run is null before any run and then holds what the run did`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val today = LocalDate.of(2026, 12, 8)
            kit.recurring.create(
                RecurringRuleDraft(
                    name = "Rent",
                    kind = RuleKind.RECURRING,
                    type = TransactionType.EXPENSE,
                    amount = Paise(AMOUNT),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(Frequency.DAILY, 1, today.minusDays(1), null, null),
                    mode = RuleMode.CONFIRM,
                ),
                today,
            )
            val job = SupervisorJob()
            val catchUp =
                ForegroundCatchUp(
                    kit.recurringCatchUp,
                    kit.identity,
                    CoroutineScope(job + Dispatchers.Default),
                    clock = { Clock.fixed(AT, RoomTestKit.ZONE) },
                )
            val diagnostics = reads(lastRun = catchUp.lastRun)
            diagnostics.read().lastRun shouldBe null

            catchUp.start()
            withTimeout(WAIT_MS) { job.children.toList().joinAll() }

            val run = diagnostics.read().lastRun!!
            run shouldBe CatchUpRun(AT, created = 0, pending = 2, blocked = 0, failedRules = 0, took = run.took)
        }

    @Test
    fun `the safety copies are counted and the newest version is the highest number`() =
        runSuspending {
            backups.mkdirs()
            // 10 sorts before 9 as text. A log without its copy, a half-written file and a stray one are not copies.
            listOf(
                "pre-migration-v9.db",
                "pre-migration-v10.db",
                "pre-migration-v10.db-wal",
                "pre-migration-v11.db-wal",
                "pre-migration-v12.db.tmp",
                "notes.txt",
            ).forEach { File(backups, it).writeText("x") }

            val state = reads().read()

            state.safetyCopies shouldBe 2
            state.newestSafetyCopyVersion shouldBe 10
        }

    @Test
    fun `with no safety copy there is no newest version`() =
        runSuspending {
            val state = reads().read()

            state.safetyCopies shouldBe 0
            state.newestSafetyCopyVersion shouldBe null
        }

    @Test
    fun `the database size is the size of the database file, and 0 without one`() =
        runSuspending {
            reads().read().databaseBytes shouldBe 0L

            databaseFile.parentFile!!.mkdirs()
            databaseFile.writeBytes(ByteArray(FILE_BYTES))
            File(databaseFile.path + "-wal").writeBytes(ByteArray(7))

            reads().read().databaseBytes shouldBe FILE_BYTES.toLong()
            File(databaseFile.path + "-wal").delete()
        }

    @Test
    fun `the app version comes from the installed package`() =
        runSuspending {
            val installed = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName)
            installed.versionName = "9.8.7"
            installed.longVersionCode = 42L

            val state = reads().read()

            state.versionName shouldBe "9.8.7"
            state.versionCode shouldBe 42L
        }

    @Test
    fun `a debuggable app is a debug build and any other a release build`() =
        runSuspending {
            val info = context.applicationInfo
            val flags = info.flags
            try {
                info.flags = flags or ApplicationInfo.FLAG_DEBUGGABLE
                reads().read().buildKind shouldBe BuildKind.DEBUG

                info.flags = flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
                reads().read().buildKind shouldBe BuildKind.RELEASE
            } finally {
                info.flags = flags
            }
        }

    @Test
    fun `the lock gives the Lock after choice in force and whether the phone can authenticate`() =
        runSuspending {
            var availability = Availability.AVAILABLE
            val lock = AppLock({ availability }, { 0L }, AutoLockTimeout.M1, onForegroundUnlocked = {})
            val diagnostics = reads(lock = lock)
            diagnostics.read().let { it.lockAfter to it.deviceCredential } shouldBe
                (AutoLockTimeout.M1 to Availability.AVAILABLE)

            lock.setTimeout(AutoLockTimeout.M5)
            availability = Availability.UNAVAILABLE

            diagnostics.read().let { it.lockAfter to it.deviceCredential } shouldBe
                (AutoLockTimeout.M5 to Availability.UNAVAILABLE)
        }

    @Test
    fun `reading writes nothing`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            world.spend(AT, world.item(AMOUNT))
            val audit = auditRows()
            val changes = totalChanges()

            reads().read()

            auditRows() shouldBe audit
            totalChanges() shouldBe changes
        }

    @Test
    fun `the counts, the mismatch count and the SQL versions are read in one transaction`() =
        runSuspending {
            val log = ReadLog()
            val database = watched(cipher = "4.17.0 community", log = log)
            try {
                database.openHelper.writableDatabase
                val diagnostics = reads(database = database)
                log.events.clear()

                diagnostics.read()

                val parts = listOf(CIPHER_QUERY, "sqlite_version()", "FROM account", "t.amount !=")
                val readInside = parts.map { part -> part to log.events.filter { part in it.first }.map { it.second } }
                readInside shouldBe parts.map { it to listOf(true) }
                val positions = parts.map { part -> log.events.indexOfFirst { part in it.first } }
                log.events.subList(positions.min(), positions.max() + 1).count { it.first == BEGIN } shouldBe 0
            } finally {
                database.closeWhenIdle()
            }
        }

    @Test
    fun `what is read carries no name from the data`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            world.spend(AT, world.item(SPENT, world.groceries, world.trip))

            val said = reads().read().toString()

            // The positive control: the text does spell out the values.
            said shouldContain "transactions=1"
            listOf("Akash", "Pixel", "HDFC", "Groceries", "Trip").forEach { said shouldNotContain it }
            // In paise: what was spent, and the bank's opening balance.
            listOf(SPENT, OPENING_BALANCE).forEach { said shouldNotContain it.toString() }
        }

    private companion object {
        val AT: Instant = Instant.parse("2026-12-08T06:30:00Z")
        const val AMOUNT = 10_000L
        const val SPENT = 1_234_567L

        /** [QueryWorld]'s bank account opens with this. */
        const val OPENING_BALANCE = 1_000_000L
        val PLAIN_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        const val OTHER_VERSION = 99
        const val FILE_BYTES = 4096
        const val WAIT_MS = 15_000L
        const val CIPHER_QUERY = "PRAGMA cipher_version"
        const val BEGIN = "BEGIN"

        fun answer(value: String?): Cursor = MatrixCursor(arrayOf("cipher_version")).apply { addRow(arrayOf(value)) }
    }
}
