package dev.imagh.pft.app.testing

import android.app.Activity
import android.content.Context
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.Availability
import dev.imagh.pft.app.security.DeviceAuthenticator

/**
 * A [DeviceAuthenticator] for JVM tests, standing in for the platform prompt. A test scripts [deviceAvailability]
 * and [result]; with [result] set to null a prompt is held open until the test calls [finish].
 */
class FakeDeviceAuthenticator : DeviceAuthenticator {
    /** What [availability] answers. */
    var deviceAvailability: Availability = Availability.AVAILABLE

    /** How the next prompt ends at once, or null to hold it open. */
    var result: AuthResult? = AuthResult.SUCCESS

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
        val scripted = result
        if (scripted == null) held = onResult else onResult(scripted)
    }

    /** Ends the held prompt with [outcome]; fails the test if none is held. */
    fun finish(outcome: AuthResult) {
        val callback = checkNotNull(held) { "no prompt is held" }
        held = null
        callback(outcome)
    }
}
