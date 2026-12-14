package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.budgets.budgetTexts
import dev.imagh.pft.app.ui.common.DayGroup
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.LocalTabBarClearance
import dev.imagh.pft.app.ui.recurring.ConfirmOccurrenceSheet
import dev.imagh.pft.app.ui.recurring.ConfirmSheetDriver
import dev.imagh.pft.app.ui.recurring.RecurringActions
import dev.imagh.pft.app.ui.recurring.rememberSheetFailure
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.DeletedTransactionUndo
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.RowTexts
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.app.ui.transactions.rowTexts
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.DueItem
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock
import java.time.format.TextStyle
import java.util.Locale

/**
 * Home (plan C4d, CR D9): a plain list that starts with the [GreetingHeader], then the [BalanceCard] with this
 * month's spend (a pager of "This month" and the pinned budgets once there are any, plan D4f), the [QuickActionRow]
 * (exactly Expense, Income and Transfer: Budgets arrives with D4h), the **Upcoming** section (plan E4f, ED15: only
 * when a date waits or falls due within a week, up to three rows and a "See all" to the Recurring screen) and
 * "Recent transactions": the newest five entries in [DayGroup]s whose day headers carry **no** totals (CR D6),
 * with "See all" opening the Transactions tab. With no entries at all the list says so and offers Add (an
 * expense). Home has no title bar and no More button (More is a tab), and the attribution line
 * ("<name> · <phone>") is the More tab's subtitle (plan D8).
 *
 * - **Nothing before the first read.** Until [HomeUiState.loaded] the list is empty, so neither a greeting with
 *   no name, nor a "₹0.00" card, nor "No transactions yet" flashes before the real values are read.
 * - **Money.** Every figure is formatted by `MoneyText` or `PaiseFormat` from `Totals` and the rows' own
 *   amounts; nothing is added up here. The card has no budget meter (slice D).
 * - **Tab bar.** Under the floating tab bar, `LocalTabBarClearance` adds the same space below the last item.
 *
 * Stateless, drawn from [state] alone; [HomeRoute] wires the ViewModel.
 *
 * @param state what to show.
 * @param navigation where the quick actions, a row and "See all" go.
 * @param onOpenDue opens the confirm sheet for a tapped Upcoming row; the caller hosts the sheet.
 * @param actions the caller's extra header actions (only `HeaderIconButton`s, UI-14); the debug build
 *   puts its design-catalogue button here, release passes nothing.
 */
@Composable
internal fun HomeScreen(
    state: HomeUiState,
    navigation: HomeNavigation,
    onOpenDue: (DueItem) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val barClearance = LocalTabBarClearance.current
    val texts = rowTexts()
    val locale = LocalConfiguration.current.locales[0]
    val quickActions = quickActions(navigation.onAdd, navigation.onOpenBudgets)
    LazyColumn(modifier, contentPadding = WindowInsets.safeDrawing.asPaddingValues()) {
        if (state.loaded) {
            item(key = GREETING_KEY) { GreetingHeader(state.greeting, state.userName, actions = actions) }
            item(key = CARD_KEY) { HomeCard(state, locale, navigation) }
            item(key = ACTIONS_KEY) { QuickActionRow(quickActions, Modifier.padding(top = PftTheme.spacing.xl)) }
            if (state.upcoming.shown) {
                item(key = UPCOMING_KEY) { UpcomingSection(state, onOpenDue, navigation.upcoming.onOpenRecurring) }
            }
            item(key = RECENT_KEY) {
                HomeSectionHeader(
                    stringResource(R.string.home_recent_title),
                    seeAll = stringResource(R.string.home_see_all).takeIf { state.recent.isNotEmpty() },
                    onSeeAll = navigation.onSeeAll,
                )
            }
            recentItems(state, texts, navigation)
        }
        // Room below the last item for the floating tab bar (zero, and so no item, wherever it is not drawn).
        if (barClearance > 0.dp) item(key = CLEARANCE_KEY) { Spacer(Modifier.height(barClearance)) }
    }
}

private const val GREETING_KEY = "home-greeting"
private const val CARD_KEY = "home-card"
private const val ACTIONS_KEY = "home-actions"
private const val UPCOMING_KEY = "home-upcoming"
private const val RECENT_KEY = "home-recent"
private const val EMPTY_KEY = "home-recent-empty"
private const val CLEARANCE_KEY = "home-clearance"

/**
 * Home's top card: "This month" alone, or, once the owner has pinned budgets, the [HomeCardPager] with "This month"
 * first and the pinned budgets after it (plan D4f). The budget pages' words are core's figures through
 * [BudgetCardMapper]; nothing is added up here.
 */
@Composable
private fun HomeCard(
    state: HomeUiState,
    locale: Locale,
    navigation: HomeNavigation,
) {
    val month = cardOf(state, locale)
    if (state.budgetCards.isEmpty()) {
        BalanceCard(month)
        return
    }
    val texts = budgetTexts()
    val words = budgetCardWords()
    val pages =
        remember(state.budgetCards, state.today, texts, words) {
            state.budgetCards.map { BudgetCardMapper.toModel(it, state.today, texts, words) }
        }
    HomeCardPager(month, pages, navigation.onOpenBudget)
}

/** The card's model: this month's totals as they are (a magnitude each), titled "Household · <month>". */
@Composable
private fun cardOf(
    state: HomeUiState,
    locale: Locale,
): BalanceCardModel {
    val month = state.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    return BalanceCardModel(
        title = stringResource(R.string.home_card_title, month),
        expense = state.totals.expense,
        income = state.totals.income,
    )
}

/**
 * Exactly Expense (the emphasised one), Income, Transfer and Budgets last; the first three reuse the money words and
 * Budgets the tab's own name (`tab_budgets`) and symbol.
 */
@Composable
private fun quickActions(
    onAdd: (TransactionType) -> Unit,
    onOpenBudgets: () -> Unit,
): List<QuickAction> {
    val expense = stringResource(R.string.money_expense)
    val income = stringResource(R.string.money_income)
    val transfer = stringResource(R.string.money_transfer)
    val budgets = stringResource(R.string.tab_budgets)
    val latest by rememberUpdatedState(onAdd)
    val latestBudgets by rememberUpdatedState(onOpenBudgets)
    return remember(expense, income, transfer, budgets) {
        listOf(
            QuickAction(expense, PftSymbol.ADD, onClick = { latest(TransactionType.EXPENSE) }, primary = true),
            QuickAction(income, PftSymbol.SOUTH_WEST, onClick = { latest(TransactionType.INCOME) }),
            QuickAction(transfer, PftSymbol.TRANSFER, onClick = { latest(TransactionType.TRANSFER) }),
            QuickAction(budgets, PftSymbol.DONUT_SMALL, onClick = { latestBudgets() }),
        )
    }
}

/** The recent entries under day headers without totals, or the empty state with its Add action. */
private fun LazyListScope.recentItems(
    state: HomeUiState,
    texts: RowTexts,
    navigation: HomeNavigation,
) {
    if (state.recent.isEmpty()) {
        item(key = EMPTY_KEY) {
            EmptyState(
                stringResource(R.string.home_recent_empty),
                actionLabel = stringResource(R.string.transactions_add),
                onAction = { navigation.onAdd(TransactionType.EXPENSE) },
            )
        }
    }
    items(state.recent, key = { it.day.toString() }) { day ->
        val rows =
            remember(day, state.names, texts, navigation) {
                day.entries.map { entry ->
                    TransactionRowMapper.toModel(entry, state.names, texts) { navigation.onOpen(entry) }
                }
            }
        DayGroup(day.day, state.today, rows)
    }
}

/**
 * Home wired to its [HomeViewModel]: the only place that touches the ViewModel. `LifecycleResumeEffect` reads
 * again whenever the screen resumes (back from a form, or from another tab), so an entry written elsewhere shows
 * on return; the first resume after the ViewModel is created is covered by its creation read
 * ([HomeViewModel.onResume]).
 *
 * - **Not found.** When the detail was opened for a transaction that no longer exists, the caller sets
 *   [Returned.notFound] and this shows "That transaction no longer exists", then calls [Returned.onNotFoundShown].
 *   The message sits above the floating tab bar.
 * - **Upcoming sheet (E4f).** A tap on an Upcoming row opens the shared [ConfirmOccurrenceSheet] over Home
 *   ([HomeViewModel.sheetDriver]); a failed Confirm or Skip says so inside the open sheet (or in the snackbar when
 *   none is open) with the action's fixed message ([rememberSheetFailure]).
 * - **Undo (C5a).** When the detail deleted a transaction the caller sets [Returned.deleted] to its id and this
 *   offers Undo ([DeletedTransactionUndo]) above the tab bar; Undo restores it through the ViewModel and Home
 *   reads again.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read ("now", the zone and the greeting's hour).
 * @param catchUpRuns the foreground catch-up's run counter: Home reads again when it ticks (plan ED14).
 * @param navigation where the quick actions, a row and "See all" go.
 * @param returned what the detail left for Home: a not-found message and a delete to offer Undo for.
 * @param actions the caller's extra header actions, passed on to [HomeScreen].
 */
@Composable
internal fun HomeRoute(
    services: AppServices,
    clock: () -> Clock,
    catchUpRuns: StateFlow<Int>,
    navigation: HomeNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val factory = remember(services) { HomeViewModel.factory(services, clock, catchUpRuns) }
    val viewModel: HomeViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    val snackbars = remember { SnackbarHostState() }
    val latest by rememberUpdatedState(navigation)
    val stable =
        remember(viewModel) {
            HomeNavigation(
                { latest.onAdd(it) },
                { latest.onOpen(it) },
                { latest.onSeeAll() },
                { latest.onOpenBudget(it) },
                { latest.onOpenBudgets() },
                UpcomingNavigation({ latest.upcoming.onOpenRecurring() }, { latest.upcoming.onEditRule(it) }),
            )
        }
    val sheetActions = remember(viewModel) { sheetActionsOf(viewModel.sheetDriver) { latest } }
    val sheetFailure = rememberSheetFailure(state.failedAction, state.sheet, snackbars, viewModel::failureShown)
    val notFoundText = stringResource(R.string.transactions_not_found)
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(notFoundText)
            returned.onNotFoundShown()
        }
    }
    DeletedTransactionUndo(
        returned = returned,
        notice = state.notice,
        host = snackbars,
        onUndo = viewModel::restore,
        onNoticeShown = viewModel::noticeShown,
    )
    Box(modifier) {
        HomeScreen(state, stable, viewModel.sheetDriver::open, Modifier.fillMaxSize(), actions)
        val above = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        SnackbarHost(snackbars, above.padding(bottom = LocalTabBarClearance.current))
    }
    state.sheet?.let { ConfirmOccurrenceSheet(it, state.today, sheetActions, failure = sheetFailure) }
}

/**
 * What the confirm sheet does on Home: its fields, Confirm and Skip go to the ViewModel's [driver], and a blocked
 * date's "Edit rule" closes the sheet and opens the form. Home opens the sheet from the rows themselves
 * ([HomeNavigation.onOpenDue]), so the "open a waiting date" action the shared set asks for does nothing.
 */
private fun sheetActionsOf(
    driver: ConfirmSheetDriver,
    navigation: () -> HomeNavigation,
): RecurringActions =
    RecurringActions(
        openDue = {},
        changeSheet = driver::change,
        dismissSheet = driver::dismiss,
        confirm = driver::confirm,
        skip = driver::skip,
        editRule = {
            driver.dismiss()
            navigation().upcoming.onEditRule(it)
        },
    )
