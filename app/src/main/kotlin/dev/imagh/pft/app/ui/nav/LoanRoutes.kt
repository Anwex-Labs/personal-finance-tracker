package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.loans.LoanDetailNavigation
import dev.imagh.pft.app.ui.loans.LoanDetailRoute
import dev.imagh.pft.app.ui.loans.LoanEditNavigation
import dev.imagh.pft.app.ui.loans.LoanEditRoute
import dev.imagh.pft.app.ui.loans.LoansRoute
import dev.imagh.pft.app.ui.transactions.Returned
import java.time.Clock

/**
 * The Loans screens (slice F, plan FD13). They are direct children of `MAIN`, beside the recurring routes, so More
 * can push them now and the transaction detail and the Recurring screen can later; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.LOANS]), the loan's **detail** ([Routes.LOAN_DETAIL], F6c) and the **form**
 * ([Routes.LOAN_EDIT], F6b: no id to create, a loan's id to edit, and with `schedule=1` an existing loan opened only to
 * give it an EMI schedule). The list's add button opens the form for a new loan, and a row's tap opens the detail; the
 * detail's Edit opens the form, its "Set up EMI schedule" opens the form in schedule mode, and saving (or a loan that
 * does not exist) pops back, so the detail, which reads again on resume, shows the change.
 *
 * The detail and the form take the loan's `id` (untrusted text, passed through raw and judged by their ViewModels). A
 * detail whose loan does not exist pops after leaving [LOAN_NOT_FOUND] on the list's saved state, and the list says
 * "That loan no longer exists"; a loan deleted from the detail pops after leaving its id under [LOAN_DELETED], and the
 * list offers Undo. The schedule flag is untrusted too: only the text `1` turns schedule mode on.
 */
internal fun NavGraphBuilder.loanRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.LOANS) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(LOAN_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(LOAN_DELETED, null)
            .collectAsStateWithLifecycle()
        LoansRoute(
            services,
            back = { navController.popBackStack() },
            add = { navController.navigate(loanEdit()) },
            open = { navController.navigate(loanDetail(it.value)) },
            returned =
                Returned(
                    notFound = notFound,
                    onNotFoundShown = { entry.savedStateHandle[LOAN_NOT_FOUND] = false },
                    deleted = deleted,
                    onDeletedHandled = { entry.savedStateHandle[LOAN_DELETED] = null },
                ),
        )
    }
    loanDetailRoute(navController, services, clock)
    loanEditRoute(navController, services, clock)
}

/** The loan detail (F6c): see [loanRoutes]. */
private fun NavGraphBuilder.loanDetailRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.LOAN_DETAIL, arguments = listOf(stringArgument(Routes.ARG_ID))) { entry ->
        LoanDetailRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            loanId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                LoanDetailNavigation(
                    back = { navController.popBackStack() },
                    edit = { navController.navigate(loanEdit(it.value)) },
                    setUpSchedule = { navController.navigate(loanEdit(it.value, schedule = true)) },
                    openTransaction = { navController.navigate(Routes.transactionDetail(it.value)) },
                    notFound = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(LOAN_NOT_FOUND, true)
                        navController.popBackStack()
                    },
                    deleted = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(LOAN_DELETED, it.value)
                        navController.popBackStack()
                    },
                ),
        )
    }
}

/** The loan form (F6b, schedule mode F6c): see [loanRoutes]. */
private fun NavGraphBuilder.loanEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(
        Routes.LOAN_EDIT,
        arguments =
            listOf(
                stringArgument(Routes.ARG_ID),
                stringArgument(Routes.ARG_SCHEDULE),
                stringArgument(Routes.ARG_CONVERT),
            ),
    ) { entry ->
        LoanEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            loanId = entry.arguments?.getString(Routes.ARG_ID),
            scheduleMode = entry.arguments?.getString(Routes.ARG_SCHEDULE) == SCHEDULE_ON,
            // Untrusted too: the ViewModel accepts only a transaction id it can convert.
            convert = entry.arguments?.getString(Routes.ARG_CONVERT),
            navigation =
                LoanEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = { navController.popBackStack() },
                    back = { navController.popBackStack() },
                ),
        )
    }
}

/** An optional text argument (`id`, `schedule`, `convert`): absent is null. */
private fun stringArgument(name: String) =
    navArgument(name) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    }

/** The saved-state flag the loan detail leaves on the list entry when its loan does not exist. */
private const val LOAN_NOT_FOUND = "loan_not_found"

/** The saved-state key under which the detail leaves the id of the loan it just deleted, for the list's Undo. */
private const val LOAN_DELETED = "loan_deleted"
