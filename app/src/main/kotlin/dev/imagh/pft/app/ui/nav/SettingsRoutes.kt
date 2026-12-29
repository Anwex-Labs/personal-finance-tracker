package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.ui.diagnostics.DiagnosticsRoute
import dev.imagh.pft.app.ui.settings.SettingsRoute
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock

/**
 * Settings (slice H1c, plan HD7), opened from More, and the diagnostics screen it opens (slice H2c, plan HD9): both
 * direct children of `MAIN`, as the loan and goal screens are, so the tab bar is hidden on them. Back goes from
 * diagnostics to Settings and from Settings to More. Neither takes an argument. Each visit to diagnostics is a new
 * destination, so it reads again.
 *
 * @param lock the process's app lock: Settings hands it a saved choice, and diagnostics asks it for its values.
 * @param lastRun how the latest foreground catch-up ended, for diagnostics.
 * @param clock gives the clock whose zone diagnostics writes the check's time in.
 */
internal fun NavGraphBuilder.settingsRoutes(
    navController: NavController,
    services: AppServices,
    lock: AppLock,
    lastRun: StateFlow<CatchUpRun?>,
    clock: () -> Clock,
) {
    composable(Routes.SETTINGS) {
        SettingsRoute(
            services,
            lock,
            back = { navController.popBackStack() },
            onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
        )
    }
    composable(Routes.DIAGNOSTICS) {
        DiagnosticsRoute(services, lock, lastRun, clock, back = { navController.popBackStack() })
    }
}
