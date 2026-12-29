package dev.imagh.pft.app.di

import android.os.Looper
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.DbKeyUnavailable.Reason
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.fakes.TestClock
import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/**
 * [AppContainer] opens the database once, off the caller's thread, without blocking the caller, and
 * fails closed. The test thread is Robolectric's main thread, so "not the test thread" is "not the
 * main thread". Slow and failing opens are driven through the container's `openDatabase` seam.
 *
 * The app lock the container builds is captured through `attachLock` and driven by hand; time away is a test-owned
 * ticker, and "catch-up did not run" is read after joining every coroutine the container's dispatcher was given.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppContainerTest {
    private val databases = CopyOnWriteArrayList<PftDatabase>()

    /** A fresh in-memory database, tracked so [closeDatabases] closes it. */
    private fun newDatabase(): PftDatabase = TestDatabase.create().also { databases += it }

    @After
    fun closeDatabases() = databases.forEach { it.closeWhenIdle() }

    /** Every lock the container attached, in order; the container's default would add it to the process. */
    private val attached = CopyOnWriteArrayList<AppLock>()

    /** The lock's ticker, in milliseconds; tests move it. */
    private var ticker = 1_000L

    /** Stands in for the process lifecycle's owner in the lock's callbacks. */
    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    /** Runs on IO and remembers each coroutine it was handed, so a test can wait for all of them to finish. */
    private class RecordingDispatcher : CoroutineDispatcher() {
        private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            context[Job]?.let(jobs::add)
            Dispatchers.IO.dispatch(context, block)
        }

        suspend fun settle() = withTimeout(10_000) { jobs.toList().joinAll() }
    }

    private fun container(
        baseClock: java.time.Clock = TestClock(),
        io: CoroutineDispatcher = Dispatchers.IO,
        openDatabase: () -> DatabaseStartup,
    ) = AppContainer(
        openDatabase,
        baseClock,
        io,
        attachLock = { attached += it },
        availability = { Availability.AVAILABLE },
        elapsedRealtime = { ticker },
    )

    /** Brings the app to the foreground and passes a prompt. */
    private fun AppLock.unlock() {
        onStart(owner)
        beginAuth() shouldBe true
        authSucceeded()
        state.value shouldBe LockState.Unlocked
    }

    /** Sends the app to the background for [millis] and brings it back; says what the lock then says. */
    private fun AppLock.afterAway(millis: Long): LockState {
        onStop(owner)
        ticker += millis
        onStart(owner)
        return state.value
    }

    /** A database that is set up, with [stored] as the "Lock after" value (nothing stored when null). */
    private suspend fun databaseWithTimeout(stored: String?): PftDatabase {
        val database = newDatabase()
        val kit = RoomTestKit(database)
        kit.initialise()
        if (stored != null) {
            kit.settingsRepository.put(AppSetting("auto_lock_seconds", stored, kit.clock.instant()))
        }
        return database
    }

    /** Waits up to ten seconds, so a regression fails the test instead of hanging the build. */
    private fun CountDownLatch.awaitOrFail() = await(10, TimeUnit.SECONDS) shouldBe true

    @Test
    fun `the database opens off the calling thread`() =
        runSuspending {
            val openedOn = CopyOnWriteArrayList<Thread>()
            val container =
                container {
                    openedOn += Thread.currentThread()
                    DatabaseStartup.Ready(newDatabase())
                }

            val start = container.open()

            start::class shouldBe AppStart.Ready::class
            openedOn.size shouldBe 1
            openedOn.single() shouldNotBe Thread.currentThread()
            openedOn.single() shouldNotBe Looper.getMainLooper().thread
        }

    @Test
    fun `a slow open does not block the caller`() =
        runSuspending {
            val opening = CountDownLatch(1)
            val release = CountDownLatch(1)
            val container =
                container {
                    opening.countDown()
                    release.awaitOrFail()
                    DatabaseStartup.Ready(newDatabase())
                }

            // The caller runs on this very thread: if open() blocked it, yield() would not return
            // until the opener finished (and the opener only finishes when released below).
            val caller = async { container.open() }
            yield()
            opening.awaitOrFail()
            caller.isCompleted shouldBe false

            release.countDown()
            caller.await()::class shouldBe AppStart.Ready::class
        }

    @Test
    fun `concurrent callers open the database once and share the one result`() =
        runSuspending {
            val opens = AtomicInteger()
            val gate = CountDownLatch(1)
            val container =
                container {
                    opens.incrementAndGet()
                    gate.awaitOrFail()
                    DatabaseStartup.Ready(newDatabase())
                }
            val callers = 8
            val started = CountDownLatch(callers)

            val results =
                (1..callers).map {
                    async(Dispatchers.Default) {
                        started.countDown()
                        container.open()
                    }
                }
            started.awaitOrFail()
            gate.countDown()
            val all = results.awaitAll()

            opens.get() shouldBe 1
            val first = all.first() as AppStart.Ready
            all.forEach { (it as AppStart.Ready).services shouldBeSameInstanceAs first.services }
            // A later call, after the open finished, still shares it and still does not reopen.
            (container.open() as AppStart.Ready).services shouldBeSameInstanceAs first.services
            opens.get() shouldBe 1
        }

    @Test
    fun `a caller that gives up does not cancel the open for the others`() =
        runSuspending {
            val opens = AtomicInteger()
            val opening = CountDownLatch(1)
            val release = CountDownLatch(1)
            val container =
                container {
                    opens.incrementAndGet()
                    opening.countDown()
                    release.awaitOrFail()
                    DatabaseStartup.Ready(newDatabase())
                }

            val impatient = launch { container.open() }
            yield()
            opening.awaitOrFail()
            impatient.cancelAndJoin()
            release.countDown()

            container.open()::class shouldBe AppStart.Ready::class
            opens.get() shouldBe 1
        }

    @Test
    fun `a key that cannot be produced fails closed and builds no services`() =
        runSuspending {
            val container = container { DatabaseStartup.KeyUnavailable(Reason.KEK_MISSING) }

            container.open() shouldBe AppStart.KeyUnavailable(Reason.KEK_MISSING)
            container.open() shouldBe AppStart.KeyUnavailable(Reason.KEK_MISSING)
        }

    @Test
    fun `an open that throws propagates to every caller and is never cached as Ready`() =
        runSuspending {
            val opens = AtomicInteger()
            val container =
                container {
                    opens.incrementAndGet()
                    error("backup failed")
                }

            shouldThrow<IllegalStateException> { container.open() }
            shouldThrow<IllegalStateException> { container.open() }
            opens.get() shouldBe 1
        }

    @Test
    fun `services are built on a millisecond clock even when the base clock is finer`() =
        runSuspending {
            val sub = TestClock(Instant.parse("2026-11-01T10:00:00.123456789Z"))
            val container = container(baseClock = sub) { DatabaseStartup.Ready(newDatabase()) }
            val services = (container.open() as AppStart.Ready).services

            val created = services.identity.initialise("Akash", "Pixel")

            services.identity.currentIdentity() shouldBe created
            val times =
                services.database.openHelper.readableDatabase.query("SELECT at FROM audit_entry").use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                }
            times shouldBe List(3) { Instant.parse("2026-11-01T10:00:00.123Z").toEpochMilli() }
        }

    @Test
    fun `a ready open attaches exactly one lock however many callers, and it starts locked`() =
        runSuspending {
            val container = container { DatabaseStartup.Ready(newDatabase()) }
            attached.size shouldBe 0

            val callers = (1..8).map { async(Dispatchers.Default) { container.open() } }
            callers.awaitAll()
            container.open()

            attached.size shouldBe 1
            attached.single().state.value shouldBe LockState.Locked()
        }

    @Test
    fun `the lock is attached before open returns, so the first foreground cannot be missed`() =
        runSuspending {
            val container = container { DatabaseStartup.Ready(newDatabase()) }

            container.open()

            attached.size shouldBe 1
        }

    @Test
    fun `Ready carries the one lock the container attached`() =
        runSuspending {
            val container = container { DatabaseStartup.Ready(newDatabase()) }

            val start = container.open() as AppStart.Ready

            start.lock shouldBeSameInstanceAs attached.single()
        }

    @Test
    fun `no lock is attached when the key cannot be produced`() =
        runSuspending {
            val container = container { DatabaseStartup.KeyUnavailable(Reason.KEK_MISSING) }

            container.open()

            attached.size shouldBe 0
        }

    @Test
    fun `no lock is attached when the open throws`() =
        runSuspending {
            val container = container { error("backup failed") }

            shouldThrow<IllegalStateException> { container.open() }

            attached.size shouldBe 0
        }

    @Test
    fun `a stored Lock after of 300 seconds is read when the container opens`() =
        runSuspending {
            val database = databaseWithTimeout("300")
            container { DatabaseStartup.Ready(database) }.open()
            val lock = attached.single()
            lock.unlock()

            lock.afterAway(299_999) shouldBe LockState.Unlocked
            lock.afterAway(300_000) shouldBe LockState.Locked()
        }

    @Test
    fun `with no stored Lock after the lock uses one minute`() =
        runSuspending {
            val database = databaseWithTimeout(null)
            container { DatabaseStartup.Ready(database) }.open()
            val lock = attached.single()
            lock.unlock()

            lock.afterAway(59_999) shouldBe LockState.Unlocked
            lock.afterAway(60_000) shouldBe LockState.Locked()
        }

    @Test
    fun `a garbled stored Lock after locks on any trip to the background`() =
        runSuspending {
            val database = databaseWithTimeout("3000000")
            container { DatabaseStartup.Ready(database) }.open()
            val lock = attached.single()
            lock.unlock()

            lock.afterAway(0) shouldBe LockState.Locked()
        }

    @Test
    fun `a container given no availability never lets a prompt start`() =
        runSuspending {
            val container = AppContainer({ DatabaseStartup.Ready(newDatabase()) }, attachLock = { attached += it })
            container.open()
            val lock = attached.single()

            lock.beginAuth() shouldBe false

            lock.state.value shouldBe LockState.Unavailable
        }

    @Test
    fun `the lock asks the container's availability at each return`() =
        runSuspending {
            var available = Availability.AVAILABLE
            val container =
                AppContainer(
                    { DatabaseStartup.Ready(newDatabase()) },
                    attachLock = { attached += it },
                    availability = { available },
                )
            container.open()
            val lock = attached.single()
            lock.unlock()

            available = Availability.UNAVAILABLE

            lock.afterAway(0) shouldBe LockState.Unavailable
        }

    @Test
    fun `with no ticker passed, time the phone slept through counts toward Lock after`() =
        runSuspending {
            val container =
                AppContainer(
                    { DatabaseStartup.Ready(newDatabase()) },
                    attachLock = { attached += it },
                    availability = { Availability.AVAILABLE },
                )
            container.open()
            val lock = attached.single()
            lock.unlock()

            lock.onStop(owner)
            ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(60))
            lock.onStart(owner)

            lock.state.value shouldBe LockState.Locked()
        }

    @Test
    fun `lockNow opens nothing`() {
        val opens = AtomicInteger()
        val container =
            container {
                opens.incrementAndGet()
                DatabaseStartup.Ready(newDatabase())
            }

        container.lockNow()

        opens.get() shouldBe 0
        attached.size shouldBe 0
    }

    @Test
    fun `lockNow locks an unlocked app at once`() =
        runSuspending {
            val database = databaseWithTimeout(null)
            val container = container { DatabaseStartup.Ready(database) }
            container.open()
            val lock = attached.single()
            lock.unlock()

            container.lockNow()

            lock.state.value shouldBe LockState.Locked()
        }

    @Test
    fun `catch-up writes nothing while the app is locked and runs once it is unlocked`() =
        runSuspending {
            val database = newDatabase()
            val kit = RoomTestKit(database)
            val world = QueryWorld(kit)
            world.start()
            val today = LocalDate.now()
            val rule =
                kit.recurring.create(
                    RecurringRuleDraft(
                        name = "Rent",
                        kind = RuleKind.RECURRING,
                        type = TransactionType.EXPENSE,
                        amount = Paise(1_500_000),
                        accountId = world.bank.meta.id,
                        toAccountId = null,
                        categoryId = world.groceries.meta.id,
                        tagIds = emptySet(),
                        schedule = RecurrenceSchedule(Frequency.DAILY, 1, today, null, null),
                        mode = RuleMode.CONFIRM,
                    ),
                    today,
                )

            suspend fun rows() = kit.occurrenceRepository.forRule(rule.meta.id).map { it.dueDate to it.state }
            val io = RecordingDispatcher()
            val start = container(io = io) { DatabaseStartup.Ready(database) }.open() as AppStart.Ready
            val lock = attached.single()

            lock.onStart(owner)
            io.settle()
            lock.state.value shouldBe LockState.Locked()
            rows() shouldBe emptyList()
            start.lastRun.value shouldBe null

            lock.beginAuth() shouldBe true
            lock.authSucceeded()
            io.settle()

            rows() shouldBe listOf(today to OccurrenceState.PENDING)
            start.catchUpRuns.value shouldBe 1
            start.lastRun.value
                ?.pending shouldBe 1
        }

    @Test
    fun `the process attach adds the lock on the main thread even when called from another`() =
        runSuspending {
            val lock = AppLock({ Availability.AVAILABLE }, { ticker }, AutoLockTimeout.M1) {}
            val process = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry
            val before = process.observerCount
            try {
                withContext(Dispatchers.Default) { attachToProcessLifecycle(lock) }
                // Posted, not added on the caller's thread: nothing happens until the main looper runs.
                process.observerCount shouldBe before

                shadowOf(Looper.getMainLooper()).idle()

                process.observerCount shouldBe before + 1
            } finally {
                process.removeObserver(lock)
            }
        }
}
