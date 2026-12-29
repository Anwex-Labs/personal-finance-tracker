package dev.imagh.pft.app.ui.diagnostics

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.fakes.TestClock
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * [DiagnosticsViewModel] (slice H H2c, plan HD9) over the real [DiagnosticsReads] and in-memory Room, and over a
 * read of the test's own where the order or the outcome of a read has to be chosen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val store = ViewModelStore()

    @After
    fun close() {
        store.clear()
        database.closeWhenIdle()
    }

    /** A read that hands out [answers] in turn, one per call. */
    private class Answers(
        private vararg val answers: suspend () -> DiagnosticsSnapshot,
    ) {
        var calls = 0
            private set

        suspend fun read(): DiagnosticsSnapshot = answers[calls++]()
    }

    private fun snapshot(safetyCopies: Int) = HEALTHY_SNAPSHOT.copy(safetyCopies = safetyCopies)

    private fun shown(safetyCopies: Int) = DiagnosticsUiState.Shown(DiagnosticsMapper.groups(snapshot(safetyCopies)))

    private fun DiagnosticsViewModel.accounts(): Int? {
        val groups = (state.value as? DiagnosticsUiState.Shown)?.groups.orEmpty()
        val row = groups.flatMap { it.rows }.singleOrNull { it.label == R.string.diagnostics_accounts }
        return (row?.value as? DiagnosticsValue.Count)?.count
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `it reads when it is made, and Refresh reads again`() {
        runBlocking { kit.initialise() }
        val reads =
            DiagnosticsReads(
                AppServices(database, TestClock()),
                database,
                context,
                testAppLock(),
                MutableStateFlow(null),
            )
        val viewModel =
            ViewModelProvider(store, DiagnosticsViewModel.factory(reads))[DiagnosticsViewModel::class.java]
        awaitMain { viewModel.accounts() != null }
        viewModel.accounts() shouldBe 0
        runBlocking { kit.accounts.create(AccountDraft("Salary", AccountType.BANK, Paise.ZERO)) }

        viewModel.refresh()

        awaitMain { viewModel.accounts() == 1 }
    }

    @Test
    fun `it is Loading until the first read is done`() {
        val gate = CompletableDeferred<DiagnosticsSnapshot>()
        val viewModel = DiagnosticsViewModel { gate.await() }
        idle()
        viewModel.state.value shouldBe DiagnosticsUiState.Loading

        gate.complete(snapshot(1))
        idle()

        viewModel.state.value shouldBe shown(1)
    }

    @Test
    fun `the read starts on the main thread and is published there, even when it comes back from another`() {
        val readOnMain = mutableListOf<Boolean>()
        val publishedOnMain = mutableListOf<Boolean>()
        val gate = CompletableDeferred<Unit>()
        val viewModel =
            DiagnosticsViewModel {
                readOnMain += Looper.getMainLooper().isCurrentThread
                withContext(Dispatchers.Default) { gate.await() }
                snapshot(1)
            }
        val collector = CoroutineScope(Dispatchers.Unconfined)
        collector.launch { viewModel.state.collect { publishedOnMain += Looper.getMainLooper().isCurrentThread } }

        gate.complete(Unit)
        awaitMain { viewModel.state.value == shown(1) }
        collector.cancel()

        readOnMain shouldBe listOf(true)
        publishedOnMain shouldBe listOf(true, true)
    }

    // --- A read that fails

    @Test
    fun `a read that throws shows the failed state and logs nothing about it`() {
        ShadowLog.clear()
        val viewModel = DiagnosticsViewModel { error("HDFC Salary at /data/pft.db") }
        idle()

        viewModel.state.value shouldBe DiagnosticsUiState.Failed
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG } shouldBe emptyList()
        ShadowLog.getLogs().filter { "HDFC" in "${it.msg} ${it.throwable?.message}" } shouldBe emptyList()
    }

    @Test
    fun `Refresh after a failure reads again`() {
        val answers = Answers({ error("unreadable") }, { snapshot(2) })
        val viewModel = DiagnosticsViewModel(answers::read)
        idle()

        viewModel.refresh()
        idle()

        viewModel.state.value shouldBe shown(2)
    }

    @Test
    fun `a Refresh that fails replaces what was shown`() {
        val answers = Answers({ snapshot(1) }, { error("unreadable") })
        val viewModel = DiagnosticsViewModel(answers::read)
        idle()
        viewModel.state.value shouldBe shown(1)

        viewModel.refresh()
        idle()

        viewModel.state.value shouldBe DiagnosticsUiState.Failed
    }

    // --- A Refresh while a read is running. NonCancellable stands for a read that ends after it was given up.

    private fun lateRead(end: () -> DiagnosticsSnapshot) {
        val gate = CompletableDeferred<Unit>()
        var ended = false
        val answers =
            Answers(
                {
                    withContext(NonCancellable) { gate.await() }
                    ended = true
                    end()
                },
                { snapshot(2) },
            )
        val viewModel = DiagnosticsViewModel(answers::read)
        viewModel.refresh()
        idle()
        viewModel.state.value shouldBe shown(2)

        gate.complete(Unit)
        awaitMain { ended }

        answers.calls shouldBe 2
        viewModel.state.value shouldBe shown(2)
    }

    @Test
    fun `an older read that succeeds after a newer one is not shown`() = lateRead { snapshot(1) }

    @Test
    fun `an older read that fails after a newer one is not shown`() = lateRead { error("unreadable") }

    @Test
    fun `an older read that ends first is not shown either`() {
        val older = CompletableDeferred<DiagnosticsSnapshot>()
        val newer = CompletableDeferred<DiagnosticsSnapshot>()
        val answers = Answers({ withContext(NonCancellable) { older.await() } }, { newer.await() })
        val viewModel = DiagnosticsViewModel(answers::read)
        viewModel.refresh()

        older.complete(snapshot(1))
        idle()
        viewModel.state.value shouldBe DiagnosticsUiState.Loading
        newer.complete(snapshot(2))
        idle()

        viewModel.state.value shouldBe shown(2)
    }

    // --- What is not a failed read

    @Test
    fun `a cancellation is passed on, not shown as a failure`() {
        shouldThrow<CancellationException> {
            runBlocking { diagnosticsState { throw CancellationException("left") } }
        }
    }

    @Test
    fun `an Error is not caught`() {
        shouldThrow<AssertionError> {
            runBlocking { diagnosticsState { throw AssertionError("broken") } }
        }
    }
}
