package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.goals.GoalDetailNavigation
import dev.imagh.pft.app.ui.goals.GoalDetailRoute
import dev.imagh.pft.app.ui.goals.GoalEditNavigation
import dev.imagh.pft.app.ui.goals.GoalEditRoute
import dev.imagh.pft.app.ui.goals.GoalsNavigation
import dev.imagh.pft.app.ui.goals.GoalsRoute
import dev.imagh.pft.app.ui.transactions.Returned
import java.time.Clock

/**
 * The Goals screens (slice G, plan GD12). They are direct children of `MAIN`, beside the loan routes, so More and
 * the transaction detail can push them; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.GOALS]), the goal's **detail** ([Routes.GOAL_DETAIL], G5c) and the **form**
 * ([Routes.GOAL_EDIT]: no id to create, a goal's id to edit). The list's add button opens the form for a new goal and
 * a row opens the detail; the detail's Edit opens the form, and saving pops back to the screen it came from, which
 * reads again on resume.
 *
 * The detail and the form take the goal's `id` (untrusted text, passed through raw and judged by their ViewModels). If
 * the goal is unknown, deleted or malformed they pop after leaving [GOAL_NOT_FOUND] on the entry underneath (the list
 * says "That goal no longer exists"). A goal deleted from the detail pops after leaving its id under [GOAL_DELETED],
 * and the screen underneath (the list, or the transaction detail) offers Undo. A contribution deleted or gone on its
 * own detail comes back to the goal's detail the way it does to a budget's ([TRANSACTION_DELETED],
 * [TRANSACTION_NOT_FOUND]).
 */
internal fun NavGraphBuilder.goalRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.GOALS) { entry ->
        GoalsRoute(
            services,
            clock,
            GoalsNavigation(
                back = { navController.popBackStack() },
                add = { navController.navigate(goalEdit()) },
                open = { navController.navigate(goalDetail(it.value)) },
            ),
            goalReturned(entry),
        )
    }
    goalDetailRoute(navController, services, clock)
    goalEditRoute(navController, services, clock)
}

/**
 * What a goal's detail or form, pushed from the screen on [entry], left there: the Goals list's and the transaction
 * detail's (see [goalRoutes]).
 */
@Composable
internal fun goalReturned(entry: NavBackStackEntry): Returned {
    val notFound by entry.savedStateHandle
        .getStateFlow(GOAL_NOT_FOUND, false)
        .collectAsStateWithLifecycle()
    val deleted by entry.savedStateHandle
        .getStateFlow<String?>(GOAL_DELETED, null)
        .collectAsStateWithLifecycle()
    return Returned(
        notFound = notFound,
        onNotFoundShown = { entry.savedStateHandle[GOAL_NOT_FOUND] = false },
        deleted = deleted,
        onDeletedHandled = { entry.savedStateHandle[GOAL_DELETED] = null },
    )
}

/** The goal detail (G5c): see [goalRoutes]. */
private fun NavGraphBuilder.goalDetailRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.GOAL_DETAIL, arguments = listOf(idArgument())) { entry ->
        val missing by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(TRANSACTION_DELETED, null)
            .collectAsStateWithLifecycle()
        GoalDetailRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            goalId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                GoalDetailNavigation(
                    back = { navController.popBackStack() },
                    edit = { navController.navigate(goalEdit(it.value)) },
                    openTransaction = { navController.navigate(Routes.transactionDetail(it)) },
                    notFound = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(GOAL_NOT_FOUND, true)
                        navController.popBackStack()
                    },
                    deleted = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(GOAL_DELETED, it.value)
                        navController.popBackStack()
                    },
                ),
            returned =
                Returned(
                    notFound = missing,
                    onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
                    deleted = deleted,
                    onDeletedHandled = { entry.savedStateHandle[TRANSACTION_DELETED] = null },
                ),
        )
    }
}

/** The goal form (G5b): see [goalRoutes]. */
private fun NavGraphBuilder.goalEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.GOAL_EDIT, arguments = listOf(idArgument())) { entry ->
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

/** The optional `id` argument of the detail and the form: absent is null. */
private fun idArgument() =
    navArgument(Routes.ARG_ID) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    }

/** The saved-state flag the goal detail or form leaves on the entry underneath when its goal does not exist. */
private const val GOAL_NOT_FOUND = "goal_not_found"

/** The saved-state key under which the detail leaves the id of the goal it just deleted, for the list's Undo. */
private const val GOAL_DELETED = "goal_deleted"
