package dev.imagh.pft.app.security

import android.app.Activity
import android.app.Application
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager
import org.robolectric.shadows.ShadowLog

/**
 * The JVM half of [PlatformDeviceAuthenticator]: what it does with the platform's answers. The prompt itself cannot
 * be shown here (the instrumented `PlatformDeviceAuthenticatorTest` covers availability on a device, and the prompt
 * is checked by hand), so these tests drive [PendingPrompt] the way the platform and the activity would.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlatformPromptTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val controller = Robolectric.buildActivity(Activity::class.java).setup()

    /** Every outcome reported, in order. */
    private val reported = mutableListOf<AuthResult>()

    private fun prompt() = PendingPrompt(controller.get()) { reported += it }

    private fun PendingPrompt.error(code: Int) = callback.onAuthenticationError(code, ERROR_TEXT)

    private fun PendingPrompt.success() = callback.onAuthenticationSucceeded(null)

    @Test
    fun `a success is reported as SUCCESS`() {
        prompt().success()

        reported shouldBe listOf(AuthResult.SUCCESS)
    }

    @Test
    fun `each platform error code becomes its fixed result and the platform's text goes nowhere`() {
        val expected =
            mapOf(
                BiometricPrompt.BIOMETRIC_ERROR_CANCELED to AuthResult.CANCELLED,
                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED to AuthResult.CANCELLED,
                BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT to AuthResult.CANCELLED,
                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT to AuthResult.LOCKED_OUT,
                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT to AuthResult.LOCKED_OUT,
                BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE to AuthResult.UNAVAILABLE,
                BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT to AuthResult.UNAVAILABLE,
                BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS to AuthResult.UNAVAILABLE,
                BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL to AuthResult.UNAVAILABLE,
                BiometricPrompt.BIOMETRIC_ERROR_UNABLE_TO_PROCESS to AuthResult.FAILED,
                BiometricPrompt.BIOMETRIC_ERROR_NO_SPACE to AuthResult.FAILED,
                BiometricPrompt.BIOMETRIC_ERROR_VENDOR to AuthResult.FAILED,
                UNKNOWN_CODE to AuthResult.FAILED,
            )
        ShadowLog.clear()

        val actual =
            expected.keys.associateWith { code ->
                reported.clear()
                prompt().error(code)
                reported.single()
            }

        actual shouldBe expected
        ShadowLog.getLogs().filter { ERROR_TEXT in it.msg.orEmpty() }.shouldBeEmpty()
    }

    @Test
    fun `a rejected attempt reports nothing, because the prompt is still showing`() {
        val pending = prompt()

        pending.callback.onAuthenticationFailed()
        reported.shouldBeEmpty()

        pending.success()
        reported shouldBe listOf(AuthResult.SUCCESS)
    }

    @Test
    fun `only the first outcome of a prompt is reported`() {
        val pending = prompt()

        pending.error(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT)
        pending.success()
        pending.error(BiometricPrompt.BIOMETRIC_ERROR_CANCELED)

        reported shouldBe listOf(AuthResult.LOCKED_OUT)
    }

    @Test
    fun `destroying the activity cancels the prompt and reports CANCELLED once`() {
        val pending = prompt()
        controller.pause().stop()
        pending.cancellation.isCanceled shouldBe false
        reported.shouldBeEmpty()

        controller.destroy()
        // What the platform then says about the cancelled prompt must not be a second report.
        pending.error(BiometricPrompt.BIOMETRIC_ERROR_CANCELED)

        pending.cancellation.isCanceled shouldBe true
        reported shouldBe listOf(AuthResult.CANCELLED)
    }

    @Test
    fun `destroying the activity after an outcome reports nothing more`() {
        val pending = prompt()
        pending.success()

        controller.pause().stop().destroy()

        pending.cancellation.isCanceled shouldBe false
        reported shouldBe listOf(AuthResult.SUCCESS)
    }

    @Test
    fun `a prompt abandoned because it could not be shown never reports`() {
        val pending = prompt()

        pending.abandon()
        pending.success()
        controller.pause().stop().destroy()

        reported.shouldBeEmpty()
    }

    @Test
    fun `availability follows whether the phone can authenticate`() {
        val manager = Shadow.extract<ShadowBiometricManager>(context.getSystemService(BiometricManager::class.java))
        val authenticator = PlatformDeviceAuthenticator()

        manager.setCanAuthenticate(false)
        authenticator.availability(context) shouldBe Availability.UNAVAILABLE

        manager.setCanAuthenticate(true)
        authenticator.availability(context) shouldBe Availability.AVAILABLE
    }

    private companion object {
        const val ERROR_TEXT = "platform-error-text-5c1e"
        const val UNKNOWN_CODE = 999
    }
}
