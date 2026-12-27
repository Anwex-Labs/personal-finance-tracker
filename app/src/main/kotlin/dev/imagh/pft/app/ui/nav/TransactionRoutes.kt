package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.transactions.DetailGoalNavigation
import dev.imagh.pft.app.ui.transactions.DetailLinkNavigation
import dev.imagh.pft.app.ui.transactions.DetailLoanNavigation
import dev.imagh.pft.app.ui.transactions.DetailReturned
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.TransactionDetailNavigation
import dev.imagh.pft.app.ui.transactions.TransactionDetailRoute
import dev.imagh.pft.app.ui.transactions.TransactionEditNavigation
import dev.imagh.pft.app.ui.transactions.TransactionEditRequest
import dev.imagh.pft.app.ui.transactions.TransactionEditRoute
import dev.imagh.pft.app.ui.transactions.TransactionsNavigation
import dev.imagh.pft.app.ui.transactions.TransactionsRoute
import dev.imagh.pft.app.ui.transactions.routeId
import java.time.Clock

/**
 * The Transactions tab's root (slice C D7). The header's Search action opens the search, the "+" opens a new
 * transaction and a row tap opens that entry's detail
 * (a transfer by its outgoing leg's id; the detail finds both legs). If the detail finds its id unknown, deleted or
 * malformed it pops after leaving a flag on this entry's saved state, and the tab says "That transaction no longer
 * exists". After a delete the detail pops with the deleted id in this entry's saved state ([TRANSACTION_DELETED]),
 * and the tab offers Undo.
 */
internal fun NavGraphBuilder.transactionsTabRoot(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    sharedComposable(Routes.TRANSACTIONS) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(TRANSACTION_DELETED, null)
            .collectAsStateWithLifecycle()
        TransactionsRoute(
            services,
            clock,
            TransactionsNavigation(
                onAdd = { navController.navigate(Routes.transactionEdit()) },
                onOpen = { navController.navigate(Routes.transactionDetail(it.routeId())) },
                onSearch = { navController.navigate(Routes.SEARCH) },
            ),
            Returned(
                notFound = notFound,
                onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
                deleted = deleted,
                onDeletedHandled = { entry.savedStateHandle[TRANSACTION_DELETED] = null },
            ),
        )
    }
}

/**
 * The transaction form, a direct child of `MAIN` so any tab can push it (slice C D7). `id` (none: create) and
 * `type` (a preset for a create) and `split` (open with the items section) are untrusted text, judged by the
 * ViewModel. The form pops on save; if the
 * transaction does not exist it pops too, after leaving a flag on the entry underneath.
 */
internal fun NavGraphBuilder.transactionEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    sharedComposable(
        Routes.TRANSACTION_EDIT,
        // Only a new transaction grows out of the "+"; an edit (an id) has nothing to pair with and slides in.
        container = { it.arguments?.getString(Routes.ARG_ID) == null },
        arguments =
            listOf(Routes.ARG_ID, Routes.ARG_TYPE, Routes.ARG_SPLIT).map { name ->
                navArgument(name) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            },
    ) { entry ->
        TransactionEditRoute(
            services,
            clock,
            TransactionEditRequest(
                id = entry.arguments?.getString(Routes.ARG_ID),
                type = entry.arguments?.getString(Routes.ARG_TYPE),
                split = entry.arguments?.getString(Routes.ARG_SPLIT),
            ),
            TransactionEditNavigation(
                onDone = { navController.popBackStack() },
                onNotFound = {
                    navController.previousBackStackEntry?.savedStateHandle?.set(TRANSACTION_NOT_FOUND, true)
                    navController.popBackStack()
                },
                onBack = { navController.popBackStack() },
            ),
        )
    }
}

/**
 * The transaction detail, a direct child of `MAIN` so any tab can push it and the tab bar is hidden on it (slice C
 * D7). `id` is untrusted text, judged by the ViewModel.
 *
 * - **Edit and split** push the transaction form for that id (split with its items section); the form pops back
 *   here on save, and this screen reads again on resume.
 * - **Not found.** An unknown, deleted or malformed id pops after leaving [TRANSACTION_NOT_FOUND] on the entry
 *   underneath, which says "That transaction no longer exists". The edit form leaves the same flag on this entry
 *   when its transaction vanished; this screen forwards it the same way.
 * - **Delete** pops after leaving the deleted id as [TRANSACTION_DELETED] on the entry underneath, which offers Undo.
 * - **Loans (slice F7a).** The Loan fact pushes that loan's detail; "New loan from this purchase" pushes the loan form
 *   with `convert=<this transaction's id>`. Both come back here, which reads again on resume.
 * - **Goals (slice G6b).** The Goal fact pushes that goal's detail and New goal pushes the empty goal form. A goal
 *   gone or deleted there comes back through [goalReturned], and this screen says so and offers Undo.
 */
internal fun NavGraphBuilder.transactionDetailRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    sharedComposable(
        Routes.TRANSACTION_DETAIL,
        container = { true },
        arguments =
            listOf(
                navArgument(Routes.ARG_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        val missing by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        TransactionDetailRoute(
            services,
            clock,
            entry.arguments?.getString(Routes.ARG_ID),
            TransactionDetailNavigation(
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.transactionEdit(id = it)) },
                onSplit = { navController.navigate(Routes.transactionEdit(id = it, split = true)) },
                onNotFound = {
                    navController.previousBackStackEntry?.savedStateHandle?.set(TRANSACTION_NOT_FOUND, true)
                    navController.popBackStack()
                },
                onDeleted = { id ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(TRANSACTION_DELETED, id)
                    navController.popBackStack()
                },
                links = detailLinkNavigation(navController),
            ),
            DetailReturned(transactionMissing = missing, goal = goalReturned(entry)),
        )
    }
}

/** Where the detail's loan and goal parts go: each pushes the screen it names, and Back returns to the detail. */
private fun detailLinkNavigation(navController: NavController) =
    DetailLinkNavigation(
        loans =
            DetailLoanNavigation(
                onOpenLoan = { navController.navigate(loanDetail(it)) },
                onNewLoan = { navController.navigate(loanEdit(convert = it)) },
            ),
        goals =
            DetailGoalNavigation(
                onOpenGoal = { navController.navigate(goalDetail(it)) },
                onNewGoal = { navController.navigate(goalEdit()) },
            ),
    )

/**
 * The saved-state flag the transaction form and the detail leave on the entry underneath (the Transactions tab, Home
 * or the detail) when their transaction does not exist.
 */
internal const val TRANSACTION_NOT_FOUND = "transaction_not_found"

/**
 * The saved-state value the detail leaves on the entry underneath (the Transactions tab or Home) after a delete: the
 * deleted transaction's id, which that screen offers to undo and then clears. Untrusted text to the receiver.
 */
internal const val TRANSACTION_DELETED = "transaction_deleted"
