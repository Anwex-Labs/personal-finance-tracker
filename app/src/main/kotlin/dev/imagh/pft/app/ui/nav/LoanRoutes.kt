package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.loans.LoanEditNavigation
import dev.imagh.pft.app.ui.loans.LoanEditRoute
import dev.imagh.pft.app.ui.loans.LoansRoute
import java.time.Clock

/**
 * The Loans screens (slice F, plan FD13). They are direct children of `MAIN`, beside the recurring routes, so More
 * can push them now and the transaction detail and the Recurring screen can later; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.LOANS]) and the **form** ([Routes.LOAN_EDIT], F6b: no id to create, a loan's id
 * to edit). The list's add button opens the form for a new loan, and saving (or a loan that does not exist) pops back
 * to the list, which reads again on resume. The form's `id` is untrusted text, passed through raw and judged by its
 * ViewModel. The loan detail (F6c) adds its route and wires the list's rows, which are not tappable until then (a
 * control that does nothing is never drawn). The list takes no argument.
 */
internal fun NavGraphBuilder.loanRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.LOANS) {
        LoansRoute(
            services,
            back = { navController.popBackStack() },
            add = { navController.navigate(Routes.loanEdit()) },
            open = null,
        )
    }
    composable(Routes.LOAN_EDIT, arguments = listOf(idArgument())) { entry ->
        LoanEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            loanId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                LoanEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = { navController.popBackStack() },
                    back = { navController.popBackStack() },
                ),
        )
    }
}

/** The optional `id` argument the loan form takes. */
private fun idArgument() =
    navArgument(Routes.ARG_ID) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    }
