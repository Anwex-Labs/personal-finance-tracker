package dev.imagh.pft.app.security

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The round trip back from a credential screen: how long after a prompt that succeeded while the app was stopped its
 * start may take before the success is no longer trusted. Without it "Immediately" would relock on every unlock; with
 * no limit, a success the app never returned from would stay unlocked for good. Not a setting: it bounds the
 * platform's own hand-back, not a choice of the user's.
 */
private const val CREDENTIAL_RETURN_GRACE_MILLIS = 30_000L

/**
 * The app lock (plan HD2): whether the app's content may be shown, and the rules that change that. It is a **gate for
 * the UI, not encryption**: the database is protected by SQLCipher and the Keystore whether this is locked or not.
 *
 * Meant to be one per process, observing the process lifecycle, so that recreating an activity never relocks.
 * [LockState.Unlocked] is reached only by [authSucceeded] while a prompt started by [beginAuth] is showing; every
 * other call either leaves the app closed or keeps an unlock that already happened. [lock] closes it on demand.
 *
 * - A new lock is [LockState.Locked].
 * - A return from the background after at least the "Lock after" time locks again; a shorter one stays unlocked.
 * - While a prompt is showing, lifecycle events change nothing: the screen-lock credential screen may be another
 *   activity that stops this app (on API 30+ the platform may show it in a SystemUI dialog instead; which of the two
 *   happens is not yet verified on a device), and would otherwise relock it in a loop.
 * - A success that arrives while the app is stopped is trusted for a limited time: the start that follows must come
 *   within the longer of the "Lock after" time and the round trip back from a credential screen.
 * - With no secure screen lock on the phone the app is [LockState.Unavailable] and stays closed (fail closed).
 *
 * All calls but [setTimeout] belong on the main thread, where the lifecycle and the prompt's callbacks arrive;
 * [setTimeout] is safe from any thread. Nothing here is logged.
 *
 * @param availability whether the phone can authenticate now; asked at every return and before every prompt.
 * @param elapsedRealtime a monotonic millisecond ticker that keeps counting in deep sleep
 *   (`SystemClock.elapsedRealtime` on a phone). Never the wall clock: changing the date must not skip the lock.
 * @param timeout the stored "Lock after" choice when the lock is built.
 * @param onForegroundUnlocked called each time the app is both in the foreground and unlocked: at a successful prompt
 *   when the app is started, otherwise at the start that follows, and at each return that stays unlocked. Never while
 *   the app is stopped.
 */
class AppLock(
    private val availability: () -> Availability,
    private val elapsedRealtime: () -> Long,
    timeout: AutoLockTimeout,
    private val onForegroundUnlocked: () -> Unit,
) : DefaultLifecycleObserver {
    @Volatile private var timeout: AutoLockTimeout = timeout

    /**
     * A time the app has been unlocked but not in the foreground, waiting for the next start to judge it.
     *
     * @property since the ticker when it began.
     * @property credentialReturn true when it began with a success while stopped, not with a trip to the background.
     */
    private data class Away(
        val since: Long,
        val credentialReturn: Boolean,
    )

    private var away: Away? = null

    /** Whether the latest lifecycle event was a start, so the app is in the foreground. */
    private var started = false

    private val current = MutableStateFlow<LockState>(LockState.Locked())

    /** What the lock says now; the gate composes the app's content only while it is [LockState.Unlocked]. */
    val state: StateFlow<LockState> = current.asStateFlow()

    /** The "Lock after" choice in force, as [setTimeout] last left it. */
    val lockAfter: AutoLockTimeout get() = timeout

    /** Whether the phone can authenticate now: the same question the lock asks before a prompt. */
    fun currentAvailability(): Availability = availability()

    /** Uses [option] from the next return on. Call it only once the choice has been saved. */
    fun setTimeout(option: AutoLockTimeout) {
        timeout = option
    }

    /**
     * A prompt is about to be shown. Returns true, moving to [LockState.Authenticating], only from
     * [LockState.Locked] on a phone that can authenticate; the caller shows the prompt only then. A locked app on a
     * phone that cannot becomes [LockState.Unavailable].
     */
    fun beginAuth(): Boolean {
        if (current.value !is LockState.Locked) return false
        val possible = availability() == Availability.AVAILABLE
        current.value = if (possible) LockState.Authenticating else LockState.Unavailable
        return possible
    }

    /**
     * The prompt proved the user: unlocks. Ignored unless a prompt is showing. If the app is stopped, the foreground
     * callback waits for the next start, and that start is judged against the time of this success.
     */
    fun authSucceeded() {
        if (current.value != LockState.Authenticating) return
        current.value = LockState.Unlocked
        if (started) {
            onForegroundUnlocked()
        } else {
            away = Away(elapsedRealtime(), credentialReturn = true)
        }
    }

    /**
     * The prompt ended without proving the user: locked, keeping [result] for the screen's message. Ignored unless a
     * prompt is showing. It never unlocks, whatever [result] it is given; [AuthResult.SUCCESS], which belongs to
     * [authSucceeded], is recorded as [AuthResult.FAILED]. Nothing retries by itself.
     *
     * **Contract of the caller:** after [beginAuth] returns true, report exactly once, through this or
     * [authSucceeded], or the lock stays [LockState.Authenticating] and no new prompt can start. That includes a
     * [DeviceAuthenticator.authenticate] that throws (report [AuthResult.FAILED]) and the activity that owns the
     * prompt being destroyed (cancel the prompt's `CancellationSignal`, report [AuthResult.CANCELLED] at once, and
     * ignore what the platform says about that prompt afterwards). Report to the process's lock, never to anything
     * the old activity holds.
     */
    fun authEnded(result: AuthResult) {
        if (current.value != LockState.Authenticating) return
        current.value = LockState.Locked(if (result == AuthResult.SUCCESS) AuthResult.FAILED else result)
    }

    /**
     * Closes the app now, for a screen that runs beside it while it stays closed (quick add, plan HD17). It only ever
     * closes: an unlock ends, so the next start runs no foreground callback; a prompt that is showing is given up
     * ([LockState.Locked] with [AuthResult.CANCELLED], so nothing prompts again by itself, and its late success is
     * ignored); a locked app keeps its message. One caveat: the prompt itself is not cancelled here, so if a second
     * prompt is started before the first one reports (Unlock tapped again), the first one's success unlocks. That
     * still takes a real authentication. It also asks whether the phone can authenticate, so afterwards [state] is
     * [LockState.Unavailable] exactly when the phone has no secure screen lock.
     */
    fun lock() {
        current.value =
            if (availability() == Availability.UNAVAILABLE) {
                LockState.Unavailable
            } else {
                when (val now = current.value) {
                    is LockState.Locked -> now
                    LockState.Authenticating -> LockState.Locked(AuthResult.CANCELLED)
                    LockState.Unlocked, LockState.Unavailable -> LockState.Locked()
                }
            }
    }

    /** The app left the foreground: notes when, if it was unlocked. */
    override fun onStop(owner: LifecycleOwner) {
        started = false
        if (current.value == LockState.Unlocked) away = Away(elapsedRealtime(), credentialReturn = false)
    }

    /** The app came to the foreground: judges the time away and asks again whether the phone can authenticate. */
    override fun onStart(owner: LifecycleOwner) {
        started = true
        if (current.value == LockState.Authenticating) return
        // Consumed here, so a trip is judged once and its allowance never carries over.
        val judged = away
        away = null
        when {
            availability() == Availability.UNAVAILABLE -> current.value = LockState.Unavailable
            current.value == LockState.Unavailable -> current.value = LockState.Locked()
            current.value == LockState.Unlocked -> resume(judged)
        }
    }

    /** A start while unlocked. [judged] is null when there was no time away to judge. */
    private fun resume(judged: Away?) {
        if (judged != null && elapsedRealtime() - judged.since >= limitFor(judged)) {
            current.value = LockState.Locked()
        } else {
            onForegroundUnlocked()
        }
    }

    private fun limitFor(judged: Away): Long =
        if (judged.credentialReturn) maxOf(timeout.millis, CREDENTIAL_RETURN_GRACE_MILLIS) else timeout.millis
}
