package dev.imagh.pft.app.ui.nav

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.home.HomeNavigation
import dev.imagh.pft.app.ui.home.HomeRoute
import dev.imagh.pft.app.ui.home.UpcomingNavigation
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.routeId
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock

/**
 * Home, the Home tab's root (slice C D7, CR D9). A quick action opens the transaction form as a new entry of its
 * type, a recent row opens that transaction's detail (the same screen and id as on the Transactions tab), "See all"
 * selects the Transactions tab, and a budget page (after "This month", once budgets are pinned) opens that budget's
 * detail, a destination of the Budgets tab's graph (plan D4f). If the transaction detail finds its id unknown,
 * deleted or malformed it pops after leaving a flag on this entry's saved state, and Home says "That transaction no
 * longer exists". After a delete the detail pops with the deleted id in this entry's saved state
 * ([TRANSACTION_DELETED]), and Home offers Undo.
 *
 * @param catchUpRuns the foreground catch-up's run counter, which Home's Upcoming section reloads on (plan ED14).
 * @param actions the header actions the debug build adds (its design-catalogue button); release passes none.
 */
internal fun NavGraphBuilder.homeTabRoot(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
    catchUpRuns: StateFlow<Int>,
    actions: @Composable RowScope.() -> Unit,
) {
    sharedComposable(Routes.HOME) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(TRANSACTION_DELETED, null)
            .collectAsStateWithLifecycle()
        HomeRoute(
            services,
            clock,
            catchUpRuns,
            HomeNavigation(
                onAdd = { navController.navigate(Routes.transactionEdit(type = it)) },
                onOpen = { navController.navigate(Routes.transactionDetail(it.routeId())) },
                onSeeAll = { navController.showThisMonthOnTransactions() },
                onOpenBudget = { navController.navigate(Routes.budgetDetail(it.value)) },
                onOpenBudgets = { navController.selectTab(Tab.BUDGETS) },
                upcoming =
                    UpcomingNavigation(
                        onOpenRecurring = { navController.navigate(Routes.RECURRING) },
                        onEditRule = { navController.navigate(Routes.recurringEdit(it.value)) },
                    ),
            ),
            Returned(
                notFound = notFound,
                onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
                deleted = deleted,
                onDeletedHandled = { entry.savedStateHandle[TRANSACTION_DELETED] = null },
            ),
            actions = actions,
        )
    }
}

/**
 * Selects the Transactions tab on this month. The tab keeps the month it was left on (its saved stack, [selectTab]),
 * and "See all" promises this month's list, so a stack saved by an earlier visit is dropped first and the tab starts
 * fresh. Nothing is lost by it: the tab's stack holds only its root screen, because the bar (the only way to leave a
 * tab) is hidden on every screen pushed over it.
 */
internal fun NavController.showThisMonthOnTransactions() {
    clearBackStack(Tab.TRANSACTIONS.graph)
    selectTab(Tab.TRANSACTIONS)
}
