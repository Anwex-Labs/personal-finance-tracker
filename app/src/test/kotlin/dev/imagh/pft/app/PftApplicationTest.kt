package dev.imagh.pft.app

import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.security.PlatformDeviceAuthenticator
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldBeTypeOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What [PftApplication] hands out to the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PftApplicationTest {
    private val application = ApplicationProvider.getApplicationContext<PftApplication>()

    @Test
    fun `the application supplies the platform authenticator, one for the process`() {
        application.authenticator.shouldBeTypeOf<PlatformDeviceAuthenticator>()
        application.authenticator shouldBeSameInstanceAs application.authenticator
    }
}
