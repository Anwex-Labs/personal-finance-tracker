package dev.imagh.pft.app.security

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import dev.imagh.pft.app.testing.FakeDeviceAuthenticator
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AppLockTest {
    private val owner =
        object : LifecycleOwner {
            override val lifecycle: Lifecycle get() = error("the lock never reads its owner")
        }
    private val device = FakeDeviceAuthenticator()

    /** The monotonic ticker, in milliseconds; tests move it. */
    private var now = 5_000L
    private var foregroundCalls = 0

    private fun unstartedLock(timeout: AutoLockTimeout = AutoLockTimeout.M1) =
        AppLock(
            availability = { device.deviceAvailability },
            elapsedRealtime = { now },
            timeout = timeout,
            onForegroundUnlocked = { foregroundCalls++ },
        )

    /** A lock as the app has it, having received the start that the process lifecycle replays to a new observer. */
    private fun lock(timeout: AutoLockTimeout = AutoLockTimeout.M1) = unstartedLock(timeout).also { it.start() }

    /** A lock whose prompt succeeded while the app was stopped, as behind a credential screen. */
    private fun unlockedWhileStopped(timeout: AutoLockTimeout): AppLock {
        val lock = lock(timeout)
        lock.beginAuth()
        lock.stop()
        lock.authSucceeded()
        return lock
    }

    private fun AppLock.unlock() {
        beginAuth() shouldBe true
        authSucceeded()
    }

    private fun AppLock.stop() = onStop(owner)

    private fun AppLock.start() = onStart(owner)

    /** One trip to the background that lasts [millis] on the ticker. */
    private fun AppLock.away(millis: Long) {
        stop()
        now += millis
        start()
    }

    private fun AppLock.shouldBeIn(expected: LockState) {
        state.value shouldBe expected
    }

    @Test
    fun `a new lock is locked and has not called the foreground callback`() {
        val lock = unstartedLock()

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 0
    }

    @Test
    fun `beginAuth then authSucceeded unlocks and calls the foreground callback once`() {
        val lock = lock()

        lock.beginAuth() shouldBe true
        lock.shouldBeIn(LockState.Authenticating)
        foregroundCalls shouldBe 0
        lock.authSucceeded()

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 1
    }

    @Test
    fun `a cancelled prompt leaves it locked and keeps the result`() {
        val lock = lock()
        lock.beginAuth()

        lock.authEnded(AuthResult.CANCELLED)

        lock.shouldBeIn(LockState.Locked(AuthResult.CANCELLED))
        foregroundCalls shouldBe 0
    }

    @Test
    fun `authEnded never unlocks, and records a success it is given as a failure`() {
        AuthResult.entries.forEach { result ->
            val lock = lock()
            lock.beginAuth()

            lock.authEnded(result)

            val recorded = if (result == AuthResult.SUCCESS) AuthResult.FAILED else result
            lock.shouldBeIn(LockState.Locked(recorded))
        }
        foregroundCalls shouldBe 0
    }

    @Test
    fun `a new prompt after a failed one can still unlock`() {
        val lock = lock()
        lock.beginAuth()
        lock.authEnded(AuthResult.LOCKED_OUT)

        lock.unlock()

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 1
    }

    @Test
    fun `a return just before the timeout stays unlocked and calls the foreground callback again`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()

        lock.away(59_999)

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 2
    }

    @Test
    fun `a return exactly at the timeout locks and does not call the foreground callback`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()

        lock.away(60_000)

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `a return after the timeout locks and does not call the foreground callback`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()

        lock.away(3_600_000)

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `immediately locks after any stop and start, even with no time passed`() {
        val lock = lock(AutoLockTimeout.IMMEDIATELY)
        lock.unlock()

        lock.away(0)

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `the injected ticker alone measures the time away`() {
        val lock = lock(AutoLockTimeout.S30)
        lock.unlock()

        lock.away(0)
        lock.shouldBeIn(LockState.Unlocked)

        lock.away(86_400_000)
        lock.shouldBeIn(LockState.Locked())
    }

    @Test
    fun `a stop and start while authenticating change nothing and success then unlocks`() {
        val lock = lock(AutoLockTimeout.IMMEDIATELY)
        lock.beginAuth()

        lock.away(10_000)

        lock.shouldBeIn(LockState.Authenticating)
        foregroundCalls shouldBe 0
        lock.authSucceeded()
        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 1
        // The stop during the prompt left nothing to judge.
        lock.start()
        lock.shouldBeIn(LockState.Unlocked)
    }

    @Test
    fun `success before the start that follows the credential screen stays unlocked with immediately`() {
        val lock = lock(AutoLockTimeout.IMMEDIATELY)
        lock.beginAuth()
        lock.stop()
        now += 8_000

        lock.authSucceeded()
        now += 50
        lock.start()

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 1
    }

    @Test
    fun `success before any start waits for the start`() {
        val lock = unstartedLock()
        lock.beginAuth()

        lock.authSucceeded()
        foregroundCalls shouldBe 0
        lock.start()

        foregroundCalls shouldBe 1
    }

    @Test
    fun `success while stopped does not call the foreground callback until the start`() {
        val lock = unlockedWhileStopped(AutoLockTimeout.M1)

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 0
        lock.start()

        foregroundCalls shouldBe 1
    }

    @Test
    fun `with immediately, a start just inside the credential round trip stays unlocked`() {
        val lock = unlockedWhileStopped(AutoLockTimeout.IMMEDIATELY)

        now += 29_999
        lock.start()

        lock.shouldBeIn(LockState.Unlocked)
        foregroundCalls shouldBe 1
    }

    @Test
    fun `with immediately, a start the whole credential round trip after a stopped success locks`() {
        val lock = unlockedWhileStopped(AutoLockTimeout.IMMEDIATELY)

        now += 30_000
        lock.start()

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 0
    }

    @Test
    fun `a longer timeout than the credential round trip still applies to a stopped success`() {
        val within = unlockedWhileStopped(AutoLockTimeout.M5)
        now += 299_999
        within.start()
        within.shouldBeIn(LockState.Unlocked)

        val over = unlockedWhileStopped(AutoLockTimeout.M5)
        now += 300_000
        over.start()
        over.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `the credential round trip allowance does not carry over to the next trip`() {
        val lock = unlockedWhileStopped(AutoLockTimeout.IMMEDIATELY)
        lock.start()

        lock.away(0)

        lock.shouldBeIn(LockState.Locked())
    }

    @Test
    fun `a trip is judged once, so a later start with no stop before it does not judge it again`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()
        lock.away(60_000)
        lock.unlock()

        lock.start()

        lock.shouldBeIn(LockState.Unlocked)
    }

    @Test
    fun `the stop time of an earlier trip does not relock after a later authentication`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()
        lock.away(60_000)
        lock.shouldBeIn(LockState.Locked())

        lock.beginAuth()
        lock.stop()
        lock.authSucceeded()
        lock.start()

        lock.shouldBeIn(LockState.Unlocked)
    }

    @Test
    fun `after a second authentication the next long trip locks again`() {
        val lock = lock(AutoLockTimeout.M1)
        lock.unlock()
        lock.away(60_000)
        lock.unlock()

        lock.away(60_000)

        lock.shouldBeIn(LockState.Locked())
    }

    @Test
    fun `a start while authenticating is ignored even if the device then reports no credential`() {
        val lock = lock()
        lock.beginAuth()
        device.deviceAvailability = Availability.UNAVAILABLE

        lock.start()

        lock.shouldBeIn(LockState.Authenticating)
    }

    @Test
    fun `a start with no recorded stop leaves a locked app as it is`() {
        val cold = lock()
        cold.start()
        cold.shouldBeIn(LockState.Locked())

        val cancelled = lock()
        cancelled.beginAuth()
        cancelled.authEnded(AuthResult.CANCELLED)
        cancelled.start()
        cancelled.shouldBeIn(LockState.Locked(AuthResult.CANCELLED))
        foregroundCalls shouldBe 0
    }

    @Test
    fun `no device credential at start is unavailable, and a credential set later locks at the next start`() {
        device.deviceAvailability = Availability.UNAVAILABLE
        val lock = lock()

        lock.start()
        lock.shouldBeIn(LockState.Unavailable)
        lock.away(1)
        lock.shouldBeIn(LockState.Unavailable)

        device.deviceAvailability = Availability.AVAILABLE
        lock.away(1)
        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 0
    }

    @Test
    fun `a credential removed while unlocked is unavailable at the next start and never unlocks by itself`() {
        val lock = lock(AutoLockTimeout.M15)
        lock.unlock()
        device.deviceAvailability = Availability.UNAVAILABLE

        lock.away(1)

        lock.shouldBeIn(LockState.Unavailable)
        foregroundCalls shouldBe 1
        device.deviceAvailability = Availability.AVAILABLE
        lock.away(1)
        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `beginAuth with no credential is refused and reports unavailable`() {
        val lock = lock()
        device.deviceAvailability = Availability.UNAVAILABLE

        lock.beginAuth() shouldBe false

        lock.shouldBeIn(LockState.Unavailable)
    }

    @Test
    fun `beginAuth is refused while authenticating`() {
        val lock = lock()
        lock.beginAuth()

        lock.beginAuth() shouldBe false

        lock.shouldBeIn(LockState.Authenticating)
    }

    @Test
    fun `beginAuth is refused while unlocked`() {
        val lock = lock()
        lock.unlock()

        lock.beginAuth() shouldBe false

        lock.shouldBeIn(LockState.Unlocked)
    }

    @Test
    fun `beginAuth is refused while unavailable, even once a credential exists`() {
        device.deviceAvailability = Availability.UNAVAILABLE
        val lock = lock()
        lock.start()
        device.deviceAvailability = Availability.AVAILABLE

        lock.beginAuth() shouldBe false

        lock.shouldBeIn(LockState.Unavailable)
    }

    @Test
    fun `a success with no prompt showing is ignored`() {
        val fresh = lock()
        fresh.authSucceeded()
        fresh.shouldBeIn(LockState.Locked())

        val cancelled = lock()
        cancelled.beginAuth()
        cancelled.authEnded(AuthResult.CANCELLED)
        cancelled.authSucceeded()
        cancelled.shouldBeIn(LockState.Locked(AuthResult.CANCELLED))

        device.deviceAvailability = Availability.UNAVAILABLE
        val unavailable = lock()
        unavailable.start()
        unavailable.authSucceeded()
        unavailable.shouldBeIn(LockState.Unavailable)
        foregroundCalls shouldBe 0
    }

    @Test
    fun `a second success does not call the foreground callback again`() {
        val lock = lock()
        lock.unlock()

        lock.authSucceeded()

        foregroundCalls shouldBe 1
    }

    @Test
    fun `a success after a relock does not unlock`() {
        val lock = lock(AutoLockTimeout.IMMEDIATELY)
        lock.unlock()
        lock.away(0)

        lock.authSucceeded()

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `an end with no prompt showing is ignored`() {
        val fresh = lock()
        fresh.authEnded(AuthResult.FAILED)
        fresh.shouldBeIn(LockState.Locked())

        val unlocked = lock()
        unlocked.unlock()
        unlocked.authEnded(AuthResult.FAILED)
        unlocked.shouldBeIn(LockState.Unlocked)

        device.deviceAvailability = Availability.UNAVAILABLE
        val unavailable = lock()
        unavailable.start()
        unavailable.authEnded(AuthResult.FAILED)
        unavailable.shouldBeIn(LockState.Unavailable)
    }

    @Test
    fun `a longer timeout set while in the background applies at that return`() {
        val lock = lock(AutoLockTimeout.S30)
        lock.unlock()
        lock.stop()
        now += 60_000

        lock.setTimeout(AutoLockTimeout.M5)
        lock.start()

        lock.shouldBeIn(LockState.Unlocked)
    }

    @Test
    fun `a shorter timeout applies from the next return and does not lock at once`() {
        val lock = lock(AutoLockTimeout.M15)
        lock.unlock()

        lock.setTimeout(AutoLockTimeout.IMMEDIATELY)
        lock.shouldBeIn(LockState.Unlocked)
        lock.away(0)

        lock.shouldBeIn(LockState.Locked())
    }

    // --- lock(): closing on demand, for quick add ---

    @Test
    fun `lock() from unlocked gives locked, to be prompted again`() {
        val lock = lock()
        lock.unlock()

        lock.lock()

        lock.shouldBeIn(LockState.Locked())
    }

    @Test
    fun `lock() before the start that follows a short trip keeps the foreground callback from running`() {
        val lock = lock()
        lock.unlock()
        lock.stop()
        now += 1_000L

        lock.lock()
        lock.start()

        lock.shouldBeIn(LockState.Locked())
        foregroundCalls shouldBe 1
    }

    @Test
    fun `lock() while a prompt is showing means that prompt can no longer unlock`() {
        val lock = lock()
        lock.beginAuth()

        lock.lock()
        lock.shouldBeIn(LockState.Locked(AuthResult.CANCELLED))
        lock.authSucceeded()

        lock.shouldBeIn(LockState.Locked(AuthResult.CANCELLED))
        foregroundCalls shouldBe 0
    }

    @Test
    fun `lock() leaves a locked app and its message as they are`() {
        val lock = lock()
        lock.beginAuth()
        lock.authEnded(AuthResult.LOCKED_OUT)

        lock.lock()

        lock.shouldBeIn(LockState.Locked(AuthResult.LOCKED_OUT))
    }

    @Test
    fun `lock() on a phone with no screen lock is unavailable`() {
        val lock = unstartedLock()
        device.deviceAvailability = Availability.UNAVAILABLE

        lock.lock()

        lock.shouldBeIn(LockState.Unavailable)
    }

    @Test
    fun `lock() after a screen lock is set again gives locked, never unlocked`() {
        device.deviceAvailability = Availability.UNAVAILABLE
        val lock = lock()
        lock.shouldBeIn(LockState.Unavailable)
        device.deviceAvailability = Availability.AVAILABLE

        lock.lock()

        lock.shouldBeIn(LockState.Locked())
    }
}
