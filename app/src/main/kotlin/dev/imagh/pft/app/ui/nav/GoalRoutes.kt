package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.goals.GoalsRoute
import java.time.Clock

/**
 * The Goals screens (slice G, plan GD12). They are direct children of `MAIN`, beside the loan routes, so More can
 * push them now and the transaction detail can later; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.GOALS]) only; it takes no argument. A goal's detail and form have no route yet.
 */
internal fun NavGraphBuilder.goalRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.GOALS) {
        GoalsRoute(services, clock, back = { navController.popBackStack() })
    }
}
