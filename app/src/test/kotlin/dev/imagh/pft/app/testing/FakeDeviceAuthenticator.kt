package dev.imagh.pft.app.testing

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.DeviceAuthenticator

/**
 * A [DeviceAuthenticator] for JVM tests, standing in for the platform prompt. A test scripts [deviceAvailability],
 * [result] and [failure]; with [result] set to null a prompt is held open until the test calls [finish].
 *
 * Like the platform one, it keeps the interface's contract for a held prompt whose activity is destroyed: it reports
 * [AuthResult.CANCELLED].
 */
class FakeDeviceAuthenticator : DeviceAuthenticator {
    /** What [availability] answers. */
    var deviceAvailability: Availability = Availability.AVAILABLE

    /** How the next prompt ends at once, or null to hold it open. */
    var result: AuthResult? = AuthResult.SUCCESS

    /** Thrown by [authenticate] instead of showing a prompt, for a platform call that fails. */
    var failure: RuntimeException? = null

    /** How many prompts were asked for. */
    var prompts: Int = 0
        private set

    private var held: ((AuthResult) -> Unit)? = null

    override fun availability(context: Context): Availability = deviceAvailability

    override fun authenticate(
        activity: Activity,
        onResult: (AuthResult) -> Unit,
    ) {
        prompts++
        failure?.let { throw it }
        val scripted = result
        if (scripted != null) {
            onResult(scripted)
            return
        }
        held = onResult
        activity.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityDestroyed(activity: Activity) {
                    activity.unregisterActivityLifecycleCallbacks(this)
                    if (held === onResult) finish(AuthResult.CANCELLED)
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
            },
        )
    }

    /** Ends the held prompt with [outcome]; fails the test if none is held. */
    fun finish(outcome: AuthResult) {
        val callback = checkNotNull(held) { "no prompt is held" }
        held = null
        callback(outcome)
    }
}
