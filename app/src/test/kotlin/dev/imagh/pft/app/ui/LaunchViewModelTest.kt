package dev.imagh.pft.app.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.PreMigrationBackupFailed
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.di.AppStart
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.security.DbKeyUnavailable.Reason
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.app.ui.startup.StartFailure
import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.settings.SettingKeys
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * [LaunchViewModel] decides what the app opens to, against a real Room database: the five launch
 * states. It does its work on an IO dispatcher, so the test thread (Robolectric's main thread) can
 * wait for the state with a plain blocking wait without deadlocking the main looper.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LaunchViewModelTest {
    private val database: PftDatabase = TestDatabase.create()
    private val store = ViewModelStore()

    @After
    fun tearDown() {
        store.clear()
        database.close()
    }

    private fun readyContainer() = AppContainer({ DatabaseStartup.Ready(database) }, attachLock = {})

    private fun launch(container: AppContainer): LaunchViewModel =
        ViewModelProvider(store, LaunchViewModel.factory(container, Dispatchers.IO))[LaunchViewModel::class.java]

    private suspend fun LaunchViewModel.settled(): LaunchState =
        withTimeout(10_000) { state.first { it != LaunchState.Opening } }

    private suspend fun AppContainer.services() = (open() as AppStart.Ready).services

    private suspend fun AppContainer.runs() = (open() as AppStart.Ready).catchUpRuns

    private suspend fun AppContainer.lastRun() = (open() as AppStart.Ready).lastRun

    private suspend fun AppContainer.lock() = (open() as AppStart.Ready).lock

    /** A container whose open counts [entered] down and then waits for [gate]. */
    private fun gatedContainer(
        entered: CountDownLatch,
        gate: CountDownLatch,
    ) = AppContainer(
        {
            entered.countDown()
            gate.await(10, TimeUnit.SECONDS)
            DatabaseStartup.Ready(database)
        },
        attachLock = {},
    )

    private fun startLines() = ShadowLog.getLogsForTag(SafeLog.TAG).map { it.msg }

    private fun assertFailedStart(
        failure: Exception,
        code: StartFailure,
    ) = runSuspending {
        ShadowLog.clear()
        val vm = launch(AppContainer({ throw failure }, attachLock = {}))

        vm.settled() shouldBe LaunchState.StartFailed(code)

        startLines() shouldBe listOf("start_failed code=${code.name}")
    }

    @Test
    fun `it starts in Opening, before the database has answered`() {
        val gate = CountDownLatch(1)
        val vm =
            launch(
                AppContainer(
                    {
                        gate.await(10, TimeUnit.SECONDS)
                        DatabaseStartup.Ready(database)
                    },
                    attachLock = {},
                ),
            )

        try {
            vm.state.value shouldBe LaunchState.Opening
        } finally {
            gate.countDown()
        }
    }

    @Test
    fun `a fresh database is Ready without an identity`() =
        runSuspending {
            val container = readyContainer()
            val vm = launch(container)

            vm.settled() shouldBe
                LaunchState.Ready(container.services(), false, container.runs(), container.lastRun(), container.lock())
        }

    @Test
    fun `an initialised database is Ready with an identity`() =
        runSuspending {
            val container = readyContainer()
            container.services().identity.initialise("Akash", "Pixel")
            val vm = launch(container)

            val state = vm.settled()

            state shouldBe
                LaunchState.Ready(container.services(), true, container.runs(), container.lastRun(), container.lock())
            (state as LaunchState.Ready).services shouldBeSameInstanceAs container.services()
        }

    @Test
    fun `Ready carries the run counter and the latest run the container opened with`() =
        runSuspending {
            val container = readyContainer()
            val vm = launch(container)

            val state = vm.settled() as LaunchState.Ready

            state.catchUpRuns shouldBeSameInstanceAs container.runs()
            state.lastRun shouldBeSameInstanceAs container.lastRun()
        }

    @Test
    fun `a current-device setting that points nowhere fails closed and logs identity_corrupt`() =
        runSuspending {
            val container = readyContainer()
            container.services().settingsRepository.put(
                AppSetting(SettingKeys.CURRENT_DEVICE_ID, "no-such-device", Instant.parse("2026-11-01T10:00:00Z")),
            )
            ShadowLog.clear()
            val vm = launch(container)

            vm.settled() shouldBe LaunchState.IdentityCorrupt

            ShadowLog.getLogs().map { it.msg } shouldBe listOf("identity_corrupt")
        }

    @Test
    fun `an unavailable key is KeyUnavailable with its reason`() =
        runSuspending {
            val vm = launch(AppContainer({ DatabaseStartup.KeyUnavailable(Reason.KEK_MISSING) }, attachLock = {}))

            vm.settled() shouldBe LaunchState.KeyUnavailable(Reason.KEK_MISSING)
        }

    @Test
    fun `a failed pre-migration backup is StartFailed BACKUP_FAILED, logged once by its code`() =
        assertFailedStart(PreMigrationBackupFailed("IOException"), StartFailure.BACKUP_FAILED)

    @Test
    fun `a database SQLCipher cannot read is StartFailed DATABASE_UNOPENABLE, logged once by its code`() =
        assertFailedStart(SQLiteNotADatabaseException("file is not a database"), StartFailure.DATABASE_UNOPENABLE)

    @Test
    fun `any other failure to open is StartFailed START_FAILED, and nothing of it is logged`() {
        assertFailedStart(IllegalStateException("$PATH: paid Ramesh"), StartFailure.START_FAILED)

        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.msg} ${it.throwable?.message}" }
        logged shouldNotContain "Ramesh"
        logged shouldNotContain PATH
    }

    @Test
    fun `an identity that cannot be read is StartFailed START_FAILED`() =
        runSuspending {
            val container = readyContainer()
            container.services()
            database.openHelper.writableDatabase.execSQL("DROP TABLE app_setting")
            ShadowLog.clear()
            val vm = launch(container)

            vm.settled() shouldBe LaunchState.StartFailed(StartFailure.START_FAILED)

            startLines() shouldBe listOf("start_failed code=START_FAILED")
        }

    @Test
    fun `a CancellationException from the open, with the caller still active, is StartFailed START_FAILED`() =
        assertFailedStart(CancellationException("cancelled"), StartFailure.START_FAILED)

    @Test
    fun `a ViewModel cleared mid-open cancels the launch, which stays Opening and logs nothing`() =
        runSuspending {
            val entered = CountDownLatch(1)
            val gate = CountDownLatch(1)
            val container = gatedContainer(entered, gate)
            ShadowLog.clear()
            val vm = launch(container)
            val launched =
                vm.viewModelScope.coroutineContext.job.children
                    .toList()
            // The open has started, so the launch is running and can only be waiting for it.
            entered.await(10, TimeUnit.SECONDS) shouldBe true

            store.clear()
            withTimeout(10_000) { launched.joinAll() }

            launched.single().isCancelled shouldBe true
            vm.state.value shouldBe LaunchState.Opening
            startLines() shouldBe emptyList()
            gate.countDown()
            container.open()
        }

    @Test
    fun `a caller cancelled mid-open gets the cancellation rethrown, and nothing is logged`() =
        runSuspending {
            val gate = CountDownLatch(1)
            val container = gatedContainer(CountDownLatch(1), gate)
            ShadowLog.clear()
            var outcome: Result<LaunchState>? = null
            coroutineScope {
                // UNDISPATCHED: it is already waiting for the open when the next line runs.
                val caller =
                    launch(start = CoroutineStart.UNDISPATCHED) { outcome = runCatching { launchState(container) } }
                caller.cancel()
            }

            outcome?.exceptionOrNull().shouldBeInstanceOf<CancellationException>()
            startLines() shouldBe emptyList()
            gate.countDown()
            container.open()
        }

    @Test
    fun `an Error is not mapped, it propagates`() {
        // Asked of the function the ViewModel launches: thrown inside a ViewModel it would reach the thread's handler.
        val container = AppContainer({ throw AssertionError("not an Exception") }, attachLock = {})
        ShadowLog.clear()

        assertThrows(AssertionError::class.java) { runBlocking { launchState(container) } }

        startLines() shouldBe emptyList()
    }

    @Test
    fun `a failed open is not tried again, even by a second LaunchViewModel`() =
        runSuspending {
            val opens = AtomicInteger()
            val container =
                AppContainer(
                    {
                        opens.incrementAndGet()
                        error("cannot open")
                    },
                    attachLock = {},
                )
            launch(container).settled() shouldBe LaunchState.StartFailed(StartFailure.START_FAILED)
            val other = ViewModelStore()

            val factory = LaunchViewModel.factory(container, Dispatchers.IO)

            val second = ViewModelProvider(other, factory)[LaunchViewModel::class.java]

            second.settled() shouldBe LaunchState.StartFailed(StartFailure.START_FAILED)
            opens.get() shouldBe 1
            other.clear()
        }

    private companion object {
        const val PATH = "/data/user/0/dev.imagh.pft/databases/pft.db"
    }
}
