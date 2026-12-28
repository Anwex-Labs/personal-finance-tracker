package dev.imagh.pft.app.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.imagh.pft.app.data.DatabaseStartup
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.ui.PftRoot

/**
 * The whole app over [database], through [PftRoot] and its lock gate, on a phone whose prompt grants at once. For
 * flow tests that are about what is behind the lock. The container registers no lifecycle observer, so the recurring
 * catch-up never starts.
 */
@Composable
fun UnlockedPftRoot(database: PftDatabase) {
    val authenticator = remember { FakeDeviceAuthenticator() }
    val container =
        remember {
            AppContainer(
                { DatabaseStartup.Ready(database) },
                attachLock = {},
                availability = { authenticator.deviceAvailability },
            )
        }
    PftRoot(container, authenticator)
}
