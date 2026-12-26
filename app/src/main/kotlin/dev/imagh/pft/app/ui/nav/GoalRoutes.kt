package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.goals.GoalEditNavigation
import dev.imagh.pft.app.ui.goals.GoalEditRoute
import dev.imagh.pft.app.ui.goals.GoalsNavigation
import dev.imagh.pft.app.ui.goals.GoalsRoute
import java.time.Clock

/**
 * The Goals screens (slice G, plan GD12). They are direct children of `MAIN`, beside the loan routes, so More can
 * push them now and the transaction detail can later; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.GOALS]) and the **form** ([Routes.GOAL_EDIT]: no id to create, a goal's id to
 * edit). The list's add button opens the form for a new goal; saving pops back to the list, which reads again on
 * resume. A goal's detail has no route yet, so nothing opens the form for an existing goal yet.
 *
 * The form takes the goal's `id` (untrusted text, passed through raw and judged by its ViewModel). If the goal is
 * unknown, deleted or malformed the form pops after leaving [GOAL_NOT_FOUND] on the list entry's saved state, and
 * the list says "That goal no longer exists".
 */
internal fun NavGraphBuilder.goalRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.GOALS) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(GOAL_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        GoalsRoute(
            services,
            clock,
            GoalsNavigation(
                back = { navController.popBackStack() },
                add = { navController.navigate(goalEdit()) },
            ),
            notFound = notFound,
            onNotFoundShown = { entry.savedStateHandle[GOAL_NOT_FOUND] = false },
        )
    }
    goalEditRoute(navController, services, clock)
}

/** The goal form (G5b): see [goalRoutes]. */
private fun NavGraphBuilder.goalEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(
        Routes.GOAL_EDIT,
        arguments =
            listOf(
                navArgument(Routes.ARG_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        GoalEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            goalId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                GoalEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(GOAL_NOT_FOUND, true)
                        navController.popBackStack()
                    },
                    back = { navController.popBackStack() },
                ),
        )
    }
}

/** The saved-state flag the goal form leaves on the list entry when its goal does not exist. */
private const val GOAL_NOT_FOUND = "goal_not_found"
