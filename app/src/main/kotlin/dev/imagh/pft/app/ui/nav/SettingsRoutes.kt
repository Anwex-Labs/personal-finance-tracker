package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.ui.settings.SettingsRoute

/**
 * Settings (slice H1c, plan HD7), opened from More: a direct child of `MAIN`, as the loan and goal screens are, so the
 * tab bar is hidden on it and Back returns to More. It takes no argument. The Diagnostics screen it will open arrives
 * with its own route; until then Settings draws no Diagnostics row.
 */
internal fun NavGraphBuilder.settingsRoutes(
    navController: NavController,
    services: AppServices,
    lock: AppLock,
) {
    composable(Routes.SETTINGS) {
        SettingsRoute(services, lock, back = { navController.popBackStack() })
    }
}
