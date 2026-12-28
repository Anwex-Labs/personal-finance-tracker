package dev.imagh.pft.app.ui.settings

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.identity.Identity
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * [SettingsViewModel] over real in-memory Room through the production wiring ([RoomTestKit]) and a real [AppLock]
 * on a fake ticker. The lock has no timeout accessor, so what "Lock after" it holds is read from what it does:
 * how long a trip to the background it takes to lock ([relocksAfter]). The ViewModel runs on the main
 * dispatcher, so nothing it saves resumes until a test idles the looper ([awaitMain]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)

    private var now = 1_000L
    private val lock = AppLock({ Availability.AVAILABLE }, { now }, AutoLockTimeout.M1, onForegroundUnlocked = {})
    private val owner =
        object : LifecycleOwner {
            override val lifecycle get() = error("not used")
        }
    private lateinit var identity: Identity

    @Before
    fun setUp() {
        identity = blocking { kit.initialise() }
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until a test sets [failure]; then every append throws it, so a write rolls back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        @Volatile var failedAppends = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let {
                failedAppends++
                throw it
            }
            real.append(entry)
        }
    }

    /** Whether the lock, unlocked and then away for [millis], comes back locked: its "Lock after" as behaviour. */
    private fun relocksAfter(millis: Long): Boolean {
        lock.onStart(owner)
        if (lock.beginAuth()) lock.authSucceeded()
        lock.state.value shouldBe LockState.Unlocked
        lock.onStop(owner)
        now += millis
        lock.onStart(owner)
        return lock.state.value != LockState.Unlocked
    }

    private fun lockShouldUse(expected: AutoLockTimeout) {
        if (expected.millis > 0) relocksAfter(expected.millis - 1) shouldBe false
        relocksAfter(expected.millis) shouldBe true
    }

    private fun stored(): String? = blocking { kit.settings.get("auto_lock_seconds") }

    private fun trail(): List<AuditEntry> = blocking { kit.trailOf("app_setting", "auto_lock_seconds") }

    private fun seed(value: String) = blocking { kit.settings.set("auto_lock_seconds", value) }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    private fun open(): SettingsViewModel {
        val viewModel = SettingsViewModel(kit.settings, lock)
        awaitMain { viewModel.state.value.lockAfter != null }
        return viewModel
    }

    private fun SettingsViewModel.chooseAndWait(option: AutoLockTimeout) {
        onLockAfterChosen(option)
        awaitMain { !state.value.saving }
    }

    // --- What it shows

    @Test
    fun `nothing is shown until the value is read, and an unset value reads as 1 minute`() {
        val viewModel = SettingsViewModel(kit.settings, lock)

        viewModel.state.value shouldBe SettingsUiState(lockAfter = null)
        awaitMain { viewModel.state.value.lockAfter != null }

        viewModel.state.value shouldBe SettingsUiState(lockAfter = AutoLockTimeout.M1)
    }

    @Test
    fun `a stored value is shown`() {
        seed("300")

        open().state.value.lockAfter shouldBe AutoLockTimeout.M5
    }

    @Test
    fun `a garbled stored value is shown as Immediately`() {
        seed("five minutes")

        open().state.value.lockAfter shouldBe AutoLockTimeout.IMMEDIATELY
    }

    // --- Saving a choice

    @Test
    fun `a choice is saved with one attributed CREATE, shown, and then used by the lock`() {
        val viewModel = open()

        viewModel.chooseAndWait(AutoLockTimeout.M5)

        stored() shouldBe "300"
        val entry = trail().single()
        entry.action shouldBe AuditAction.CREATE
        entry.userId shouldBe identity.user.id
        entry.deviceId shouldBe identity.device.id
        viewModel.state.value shouldBe SettingsUiState(lockAfter = AutoLockTimeout.M5)
        lockShouldUse(AutoLockTimeout.M5)
        logged() shouldBe emptyList()
    }

    @Test
    fun `a later choice is saved too, as an UPDATE`() {
        val viewModel = open()
        viewModel.chooseAndWait(AutoLockTimeout.M5)

        viewModel.chooseAndWait(AutoLockTimeout.IMMEDIATELY)

        stored() shouldBe "0"
        trail().map { it.action } shouldContainExactlyInAnyOrder listOf(AuditAction.CREATE, AuditAction.UPDATE)
        viewModel.state.value.lockAfter shouldBe AutoLockTimeout.IMMEDIATELY
        lockShouldUse(AutoLockTimeout.IMMEDIATELY)
    }

    @Test
    fun `choosing the value already shown writes nothing, even when nothing is stored yet`() {
        val viewModel = open()

        viewModel.onLockAfterChosen(AutoLockTimeout.M1)

        viewModel.state.value.saving shouldBe false
        database.awaitSettled()
        stored() shouldBe null
        trail() shouldBe emptyList()
    }

    @Test
    fun `a choice made before the value is read is ignored`() {
        val viewModel = SettingsViewModel(kit.settings, lock)

        viewModel.onLockAfterChosen(AutoLockTimeout.M15)

        awaitMain { viewModel.state.value.lockAfter != null }
        database.awaitSettled()
        stored() shouldBe null
        viewModel.state.value.lockAfter shouldBe AutoLockTimeout.M1
    }

    @Test
    fun `a second choice while a save is in flight is ignored, so the saved value and the lock agree`() {
        val viewModel = open()

        viewModel.onLockAfterChosen(AutoLockTimeout.M5)
        viewModel.state.value.saving shouldBe true
        viewModel.onLockAfterChosen(AutoLockTimeout.M15)

        awaitMain { !viewModel.state.value.saving }
        database.awaitSettled()
        stored() shouldBe "300"
        trail().map { it.action } shouldBe listOf(AuditAction.CREATE)
        viewModel.state.value.lockAfter shouldBe AutoLockTimeout.M5
        lockShouldUse(AutoLockTimeout.M5)
    }

    @Test
    fun `a save still finishes, value and lock together, when the screen is left mid-save`() {
        val store = ViewModelStore()
        val viewModel =
            ViewModelProvider(
                store,
                SettingsViewModel.factory(kit.settings, lock),
            )[SettingsViewModel::class.java]
        awaitMain { viewModel.state.value.lockAfter != null }

        viewModel.onLockAfterChosen(AutoLockTimeout.M5)
        store.clear()

        database.awaitSettled()
        stored() shouldBe "300"
        lockShouldUse(AutoLockTimeout.M5)
    }

    // --- A failed save

    @Test
    fun `a failed save says so, keeps the old value and the lock's timeout, and logs only the enum`() {
        val viewModel = open()
        audit.failure = IllegalStateException("secret detail 300")
        ShadowLog.clear()

        viewModel.chooseAndWait(AutoLockTimeout.M5)

        audit.failedAppends shouldBe 1
        viewModel.state.value shouldBe SettingsUiState(lockAfter = AutoLockTimeout.M1, saveFailed = true)
        stored() shouldBe null
        trail() shouldBe emptyList()
        lockShouldUse(AutoLockTimeout.M1)
        logged() shouldBe listOf("entity_save_failed kind=SETTING")
    }

    @Test
    fun `after a failure the same choice can be made again, which saves and clears the message`() {
        val viewModel = open()
        audit.failure = IllegalStateException("disk full")
        viewModel.chooseAndWait(AutoLockTimeout.M5)
        audit.failure = null

        viewModel.onLockAfterChosen(AutoLockTimeout.M5)
        viewModel.state.value.saveFailed shouldBe false
        awaitMain { !viewModel.state.value.saving }

        stored() shouldBe "300"
        viewModel.state.value shouldBe SettingsUiState(lockAfter = AutoLockTimeout.M5)
        lockShouldUse(AutoLockTimeout.M5)
    }

    @Test
    fun `after a failure, choosing the value still shown clears the message and writes nothing`() {
        val viewModel = open()
        audit.failure = IllegalStateException("disk full")
        viewModel.chooseAndWait(AutoLockTimeout.M5)
        audit.failure = null

        viewModel.onLockAfterChosen(AutoLockTimeout.M1)

        viewModel.state.value shouldBe SettingsUiState(lockAfter = AutoLockTimeout.M1)
        database.awaitSettled()
        stored() shouldBe null
    }

    @Test
    fun `a cancellation from the write is rethrown, not reported as a failure`() {
        val viewModel = open()
        audit.failure = CancellationException("cancelled")
        ShadowLog.clear()

        viewModel.onLockAfterChosen(AutoLockTimeout.M5)
        awaitMain { audit.failedAppends == 1 }
        database.awaitSettled()

        viewModel.state.value.saveFailed shouldBe false
        logged() shouldBe emptyList()
        stored() shouldBe null
        lockShouldUse(AutoLockTimeout.M1)
    }
}
