package dev.imagh.pft.app.security

import android.app.KeyguardManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * [PlatformDeviceAuthenticator.availability] against the real platform, on the `pft35` emulator (plan HD3): with no
 * screen lock the phone cannot authenticate, with a PIN it can. The prompt itself needs a person and is checked by
 * hand in the walk-through.
 *
 * The test sets a PIN and clears it again, so it **skips** on anything but an emulator, and on an emulator that
 * already has a screen lock (which it must not touch). Run `adb shell locksettings clear --old <pin>` first if it
 * was skipped for that reason.
 */
class PlatformDeviceAuthenticatorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val authenticator = PlatformDeviceAuthenticator()

    /** Whether this test set the PIN, so only then may it clear it. */
    private var pinSet = false

    @Before
    fun onlyOnAnEmulatorWithNoScreenLock() {
        assumeTrue("an emulator only: this sets a PIN", Build.HARDWARE in EMULATOR_HARDWARE)
        assumeFalse("the emulator already has a screen lock", keyguard.isDeviceSecure)
    }

    @After
    fun clearOurPin() {
        if (pinSet) shell("locksettings clear --old $PIN")
    }

    @Test
    fun unavailableWithoutAScreenLockAndAvailableWithAPin() {
        assertEquals(Availability.UNAVAILABLE, authenticator.availability(context))

        pinSet = true
        shell("locksettings set-pin $PIN")

        assertEquals(Availability.AVAILABLE, authenticator.availability(context))
    }

    /** Runs a shell command and waits for it to finish, by reading its output to the end. */
    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private companion object {
        /** A throwaway PIN for the emulator, not a secret. */
        const val PIN = "1111"
        val EMULATOR_HARDWARE = setOf("ranchu", "goldfish")
    }
}
