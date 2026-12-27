package dev.imagh.pft.app.security

import android.app.Activity
import android.content.Context

/**
 * The phone's own "prove it is you" prompt: a strong biometric or the screen-lock credential (plan HD3).
 *
 * An interface for the same reason [KekSource] is one: the platform service is an external boundary that JVM tests
 * (Robolectric included) cannot reach. Implementations never hand the platform's error text on: every outcome is
 * one of the fixed [AuthResult] values.
 */
interface DeviceAuthenticator {
    /** Whether a prompt can be shown at all, that is whether the phone has a secure screen lock to ask for. */
    fun availability(context: Context): Availability

    /**
     * Shows the prompt over [activity] and reports how it ended to [onResult] on the main thread. The caller asks
     * [AppLock.beginAuth] first and passes the outcome to [AppLock.authSucceeded] or [AppLock.authEnded].
     *
     * **Contract:** the lock must hear of each prompt exactly once, or it stays closed with no way to prompt again.
     * So the implementation calls [onResult] exactly once, also when [activity] is destroyed: it cancels the
     * prompt's `CancellationSignal` and reports [AuthResult.CANCELLED] at once, without waiting for the platform,
     * and ignores whatever the platform says about that prompt afterwards. If this call throws, the caller reports
     * [AuthResult.FAILED] itself. [onResult] must reach the process's [AppLock], never anything held by the old
     * activity.
     */
    fun authenticate(
        activity: Activity,
        onResult: (AuthResult) -> Unit,
    )
}

/** Whether the phone can authenticate its user. */
enum class Availability {
    /** A prompt can be shown. */
    AVAILABLE,

    /** No prompt can be shown (no secure screen lock), so the app stays closed. */
    UNAVAILABLE,
}

/** How one authentication prompt ended. A fixed set: the screen maps each to its own fixed message. */
enum class AuthResult {
    /** The user proved who they are. */
    SUCCESS,

    /** The user or the system dismissed the prompt. */
    CANCELLED,

    /** Too many wrong attempts; the platform refuses for now. */
    LOCKED_OUT,

    /** The prompt could not be shown: the phone has no usable credential, or its hardware is unavailable for now. */
    UNAVAILABLE,

    /** Any other error. */
    FAILED,
}
