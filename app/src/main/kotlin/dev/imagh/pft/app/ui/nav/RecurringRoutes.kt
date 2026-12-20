package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.recurring.RecurringDetailNavigation
import dev.imagh.pft.app.ui.recurring.RecurringDetailRoute
import dev.imagh.pft.app.ui.recurring.RecurringEditNavigation
import dev.imagh.pft.app.ui.recurring.RecurringEditRoute
import dev.imagh.pft.app.ui.recurring.RecurringNavigation
import dev.imagh.pft.app.ui.recurring.RecurringRoute
import dev.imagh.pft.app.ui.transactions.Returned
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock

/**
 * The Recurring screens (slice E, plan ED15, ED18). They are direct children of `MAIN`, beside the transaction detail,
 * so both More and Home can push them and the tab bar is hidden on them. This registers the **list**
 * ([Routes.RECURRING]), the rule's **detail** ([Routes.RECURRING_DETAIL]) and the **form** ([Routes.RECURRING_EDIT],
 * with no id to create and a rule's id to edit). The list navigates to them: its add button goes to
 * [Routes.recurringEdit] with no id, a row's tap to [Routes.recurringDetail] and a blocked sheet's "Edit rule" to
 * [Routes.recurringEdit] with the rule's id; the detail's Edit goes to the form and a date that was added to the
 * transaction's detail.
 *
 * The detail and the form take the rule's `id` (untrusted text, judged by their ViewModels). A detail whose rule does
 * not exist pops after leaving [RECURRING_NOT_FOUND] on the list's saved state, and the list says "That rule no longer
 * exists"; a rule deleted from the detail pops after leaving its id under [RECURRING_DELETED], and the list offers
 * Undo.
 *
 * @param catchUpRuns the foreground catch-up's run counter, which the list reloads on (plan ED14).
 */
internal fun NavGraphBuilder.recurringRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
    catchUpRuns: StateFlow<Int>,
) {
    composable(Routes.RECURRING) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(RECURRING_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(RECURRING_DELETED, null)
            .collectAsStateWithLifecycle()
        RecurringRoute(
            services,
            clock,
            catchUpRuns,
            RecurringNavigation(
                back = { navController.popBackStack() },
                add = { navController.navigate(Routes.recurringEdit()) },
                open = { navController.navigate(Routes.recurringDetail(it.value)) },
                editRule = { navController.navigate(ruleEditorRoute(it)) },
            ),
            Returned(
                notFound = notFound,
                onNotFoundShown = { entry.savedStateHandle[RECURRING_NOT_FOUND] = false },
                deleted = deleted,
                onDeletedHandled = { entry.savedStateHandle[RECURRING_DELETED] = null },
            ),
        )
    }
    recurringDetailRoute(navController, services, clock)
    recurringEditRoute(navController, services, clock)
}

/** The rule detail (plan ED18): see [recurringRoutes]. */
private fun NavGraphBuilder.recurringDetailRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.RECURRING_DETAIL, arguments = listOf(idArgument())) { entry ->
        RecurringDetailRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            ruleId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                RecurringDetailNavigation(
                    back = { navController.popBackStack() },
                    edit = { navController.navigate(Routes.recurringEdit(it.value)) },
                    editLoan = { navController.navigate(loanEdit(it.value)) },
                    openTransaction = { navController.navigate(Routes.transactionDetail(it.value)) },
                    notFound = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(RECURRING_NOT_FOUND, true)
                        navController.popBackStack()
                    },
                    deleted = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(RECURRING_DELETED, it.value)
                        navController.popBackStack()
                    },
                ),
        )
    }
}

/** The rule form (plan ED17): see [recurringRoutes]. */
private fun NavGraphBuilder.recurringEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.RECURRING_EDIT, arguments = listOf(idArgument())) { entry ->
        RecurringEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            ruleId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                RecurringEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = { navController.popBackStack() },
                    back = { navController.popBackStack() },
                ),
        )
    }
}

/** The optional `id` argument both rule screens take. */
private fun idArgument() =
    navArgument(Routes.ARG_ID) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    }

/** The saved-state flag the rule detail leaves on the list entry when its rule does not exist. */
private const val RECURRING_NOT_FOUND = "recurring_not_found"

/** The saved-state key under which the detail leaves the id of the rule it just deleted, for the list's Undo. */
private const val RECURRING_DELETED = "recurring_deleted"
