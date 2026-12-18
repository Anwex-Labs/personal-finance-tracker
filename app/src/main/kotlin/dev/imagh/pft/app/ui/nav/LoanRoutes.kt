package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.loans.LoansRoute

/**
 * The Loans screens (slice F, plan FD13). They are direct children of `MAIN`, beside the recurring routes, so More
 * can push them now and the transaction detail and the Recurring screen can later; the tab bar is hidden on them.
 *
 * This registers the **list** ([Routes.LOANS]) only, which F6a gives a screen for. The loan form (F6b) and the loan
 * detail (F6c) add their routes, and wire the list's add button and its rows' taps, with the screens themselves: until
 * then the list is passed no `add` and no `open`, so it draws no add button and its rows are not tappable (a control
 * that does nothing is never drawn). It takes no argument.
 */
internal fun NavGraphBuilder.loanRoutes(
    navController: NavController,
    services: AppServices,
) {
    composable(Routes.LOANS) {
        LoansRoute(services, back = { navController.popBackStack() }, add = null, open = null)
    }
}
