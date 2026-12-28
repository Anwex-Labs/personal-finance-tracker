package dev.imagh.pft.app.security

import android.app.Activity
import android.app.Application
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import dev.imagh.pft.R

/** What the app lock accepts: a strong biometric, or the screen lock's PIN, pattern or password. */
private const val ALLOWED = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

/**
 * The phone's own [BiometricPrompt] (plan HD3), allowing a strong biometric or the screen-lock credential. With a
 * device credential allowed the prompt has no negative button.
 *
 * The platform's error text is never read: each error code becomes one of the fixed [AuthResult] values, and nothing
 * here is logged.
 */
class PlatformDeviceAuthenticator : DeviceAuthenticator {
    /** Available only when the platform says a prompt for [ALLOWED] would work; every other answer is not. */
    override fun availability(context: Context): Availability {
        val answer = context.getSystemService(BiometricManager::class.java)?.canAuthenticate(ALLOWED)
        return if (answer == BiometricManager.BIOMETRIC_SUCCESS) Availability.AVAILABLE else Availability.UNAVAILABLE
    }

    /**
     * Shows the prompt. [onResult] is called once, on the main thread; see [PendingPrompt] for the activity being
     * destroyed. If showing it throws, nothing is ever reported here and the caller reports it (the interface's
     * contract).
     */
    override fun authenticate(
        activity: Activity,
        onResult: (AuthResult) -> Unit,
    ) {
        val pending = PendingPrompt(activity, onResult)
        var shown = false
        try {
            BiometricPrompt
                .Builder(activity)
                .setTitle(activity.getString(R.string.lock_prompt_title))
                .setAllowedAuthenticators(ALLOWED)
                .build()
                .authenticate(pending.cancellation, activity.mainExecutor, pending.callback)
            shown = true
        } finally {
            if (!shown) pending.abandon()
        }
    }
}

/**
 * One prompt that has not ended yet: it turns whatever ends it into exactly one call of [onResult].
 *
 * The platform's [callback] reports a success or an error. If [activity] is destroyed first (a rotation, or the system
 * reclaiming it), [cancellation] is cancelled and [AuthResult.CANCELLED] is reported at once, without waiting for the
 * platform to say so, so the lock can never be left waiting for a prompt that has gone. Everything after the first
 * outcome is ignored. A rejected attempt (a finger not recognised) is not an outcome: the prompt stays.
 *
 * Main thread only, where the platform's callbacks and the activity's lifecycle both arrive.
 */
internal class PendingPrompt(
    private val activity: Activity,
    private val onResult: (AuthResult) -> Unit,
) {
    /** Cancels the platform's prompt. */
    val cancellation = CancellationSignal()

    private var settled = false

    private val destroyWatch =
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(activity: Activity) {
                cancellation.cancel()
                report(AuthResult.CANCELLED)
            }

            override fun onActivityCreated(
                activity: Activity,
                savedInstanceState: Bundle?,
            ) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityResumed(activity: Activity) = Unit

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(
                activity: Activity,
                outState: Bundle,
            ) = Unit
        }

    /** What the platform's prompt is given. */
    val callback =
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) =
                report(AuthResult.SUCCESS)

            override fun onAuthenticationError(
                errorCode: Int,
                errString: CharSequence?,
            ) = report(resultOf(errorCode))
        }

    init {
        activity.registerActivityLifecycleCallbacks(destroyWatch)
    }

    /** Drops the prompt without a report, for one that could not be shown. */
    fun abandon() {
        settled = true
        activity.unregisterActivityLifecycleCallbacks(destroyWatch)
    }

    private fun report(result: AuthResult) {
        if (settled) return
        abandon()
        onResult(result)
    }

    private fun resultOf(errorCode: Int): AuthResult =
        when (errorCode) {
            BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
            BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT,
            -> AuthResult.CANCELLED

            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
            -> AuthResult.LOCKED_OUT

            BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE,
            BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
            BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
            BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
            -> AuthResult.UNAVAILABLE

            else -> AuthResult.FAILED
        }
}
