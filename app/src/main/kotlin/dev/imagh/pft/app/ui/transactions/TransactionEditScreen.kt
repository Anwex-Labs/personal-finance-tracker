package dev.imagh.pft.app.ui.transactions

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.EditFormScaffold
import dev.imagh.pft.app.ui.common.NameField
import dev.imagh.pft.app.ui.nav.SharedElements
import dev.imagh.pft.app.ui.nav.sharedContainer
import dev.imagh.pft.ledger.transaction.TransactionType
import java.time.Clock

/**
 * The transaction add and edit form drawn from [state] alone, on the shared `EditFormScaffold` (slice C D8):
 * the type, the amount, the account (a transfer's source) and its destination, the date, the title, the item's
 * category and tags, a note and a bank reference, with Save in the bottom bar and Back in the header.
 *
 * - **Amount (slice C C6).** The amount is typed on the [AmountKeypad], not the soft keyboard: the field
 *   ([KeypadAmountField]) is read-only, tapping it opens the keypad above Save, and the keypad closes when another
 *   field takes the focus or Back is pressed (Back closes the keypad first, and leaves the form only the next time).
 *   The items' amounts (a split form) are ordinary text fields.
 * - **Type.** Expense, income and transfer as segmented buttons when [TransactionEditUiState.typeOptions] has a
 *   choice to make; none when it has not (editing a transfer). A transfer shows no category and no bank
 *   reference; it shows both accounts.
 * - **Pickers.** The account, destination, category and tags each open their shared sheet; the sheet's own
 *   rules apply (only active accounts, only categories of the kind, an archived tag already chosen stays
 *   visible). Each field is one button for a screen reader that says its label and its value together.
 * - **Each field shows its own error** from [state]. When switching expense and income took the category away,
 *   a polite live-region line says so; after an unexpected failure a fixed "Couldn't save. Try again." line shows.
 * - **Items (slice C D9).** With [TransactionEditActions.onItems] wired, the plain form offers "Split into items";
 *   a split form ([TransactionEditUiState.itemised]) draws the items section ([itemsSection]) in place of the
 *   category and tags fields, and Save is disabled until its items add up to the amount.
 * - **Nothing is drawn before the form has loaded** and nothing once the transaction was not found; Save is
 *   disabled in both and while saving.
 *
 * It holds no state of its own beyond which sheet is open, and knows no ViewModel, so tests and goldens render
 * it from fake data; [TransactionEditRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what each field and Save do.
 * @param onBack called when Back is tapped.
 * @param sharedKey the shared-element key the form's container is paired with (the add button it grows from), or
 *   null for none; see `sharedContainer`.
 * @param accountNamesOnly true for the account pickers to list names alone (quick add).
 */
@Composable
internal fun TransactionEditScreen(
    state: TransactionEditUiState,
    actions: TransactionEditActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: String? = null,
    accountNamesOnly: Boolean = false,
) {
    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    var sheetItem by rememberSaveable { mutableIntStateOf(0) }
    var keypadOpen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Back closes the keypad before it leaves the form.
    BackHandler(enabled = keypadOpen) { focusManager.clearFocus() }
    EditFormScaffold(
        title = stringResource(titleRes(state)),
        onPrimary = actions.save,
        modifier = modifier.sharedContainer(sharedKey),
        aboveAction = {
            if (keypadOpen) {
                AmountKeypad(onKey = { key ->
                    actions.onTextChange(EditField.AMOUNT, keypadPress(state.amount.text, key))
                })
            }
        },
        // Save is also disabled while a split form's items do not add up to its amount (the Remaining line says why).
        saving = state.saving || !state.loaded || state.notFound || state.itemsUnbalanced,
        onBack = onBack,
    ) {
        if (!state.loaded || state.notFound) return@EditFormScaffold
        val types = state.selectableTypes
        if (types.size > 1) item { TypeSelector(state.type, types, actions.onTypeChange) }
        item {
            KeypadAmountField(
                stringResource(R.string.transaction_amount_label),
                state.amount,
                onFocusChange = { keypadOpen = it },
            )
        }
        accountItems(state) { sheet = it }
        item { DateField(stringResource(R.string.transaction_date_label), state.date, actions.onDateChange) }
        item {
            NameField(
                stringResource(R.string.transaction_title_label),
                state.title,
                onTextChange = { actions.onTextChange(EditField.TITLE, it) },
            )
        }
        itemFields(state, actions) { opened, key ->
            sheet = opened
            sheetItem = key
        }
        if (state.budgetRefused) item { Notice(stringResource(R.string.transaction_budgets_refused), error = true) }
        if (state.saveFailed) item { Notice(stringResource(R.string.form_save_failed), error = true) }
    }
    Sheets(state, actions, sheet, accountNamesOnly) { sheet = Sheet.NONE }
    actions.onItems?.let { ItemSheets(state, sheet, sheetItem, it) { sheet = Sheet.NONE } }
}

@StringRes
private fun titleRes(state: TransactionEditUiState): Int =
    when {
        !state.editing -> R.string.transaction_new_title
        state.type == TransactionType.TRANSFER -> R.string.transaction_edit_transfer_title
        else -> R.string.transaction_edit_title
    }

/** The account field, and a transfer's destination. */
private fun LazyListScope.accountItems(
    state: TransactionEditUiState,
    open: (Sheet) -> Unit,
) {
    val transfer = state.type == TransactionType.TRANSFER
    item {
        val label = if (transfer) R.string.transaction_from_label else R.string.transaction_account_label
        AccountField(stringResource(label), state.accountId, state, state.accountError) { open(Sheet.ACCOUNT) }
    }
    if (transfer) {
        item {
            val label = stringResource(R.string.transaction_to_label)
            AccountField(label, state.toAccountId, state, state.toAccountError) { open(Sheet.TO_ACCOUNT) }
        }
    }
}

/**
 * The category and tags (of the one item, or one island per item when the form is split), the note and the bank
 * reference (not for a transfer). A transfer has neither category nor items. [open] opens a picker sheet; the
 * number is the item it is for (0 for the form's own fields).
 */
private fun LazyListScope.itemFields(
    state: TransactionEditUiState,
    actions: TransactionEditActions,
    open: (Sheet, Int) -> Unit,
) {
    val transfer = state.type == TransactionType.TRANSFER
    val onItems = actions.onItems
    if (!transfer && state.itemised) {
        onItems?.let { itemsSection(state, it, open) }
    } else if (!transfer) {
        item {
            val name = state.categoryId?.let { state.names.categories[it]?.name }.orEmpty()
            ValueField(stringResource(R.string.transaction_category_label), name) { open(Sheet.CATEGORY, 0) }
        }
    }
    if (!transfer && state.categoryCleared) item { Notice(stringResource(R.string.transaction_category_cleared)) }
    if (!state.itemised) {
        item {
            val names = state.tagIds.mapNotNull(state.names.tags::get).sortedWith(TAG_ORDER)
            ValueField(stringResource(R.string.transaction_tags_label), names.joinToString(", ")) {
                open(Sheet.TAGS, 0)
            }
        }
    }
    if (state.budgetsShown) {
        item {
            val names = state.budgetIds.mapNotNull(state.names.budgets::get).sortedWith(TAG_ORDER)
            ValueField(stringResource(R.string.transaction_budgets_label), names.joinToString(", ")) {
                open(Sheet.BUDGETS, 0)
            }
        }
    }
    if (!transfer && onItems != null && !state.itemised) {
        item { SplitAction { onItems(ItemsChange.Split) } }
    }
    item {
        PlainField(stringResource(R.string.transaction_note_label), state.description, singleLine = false) {
            actions.onTextChange(EditField.DESCRIPTION, it)
        }
    }
    if (!transfer) {
        item {
            PlainField(
                stringResource(R.string.transaction_bank_ref_label),
                state.bankRef,
                singleLine = true,
                imeAction = ImeAction.Done,
            ) { actions.onTextChange(EditField.BANK_REF, it) }
        }
    }
}

/** Tag names in the order the chips and the field show them: ignoring case, then exactly (a total order). */
internal val TAG_ORDER: Comparator<String> = String.CASE_INSENSITIVE_ORDER.thenBy { it }

/**
 * The transaction form wired to its [TransactionEditViewModel]: the only place that touches the ViewModel. When
 * the transaction is saved it calls [TransactionEditNavigation.onDone] once; when the one asked for does not exist
 * (or cannot be edited here) it calls [TransactionEditNavigation.onNotFound] once. The caller navigates away in
 * both cases.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for "now" and the zone, read when the form opens.
 * @param request what the route opened the form with (untrusted text).
 * @param navigation where the form goes when it is done, not found or left.
 * @param accountNamesOnly true for the account pickers to leave out type, issuer and masked digits (quick add).
 */
@Composable
internal fun TransactionEditRoute(
    services: AppServices,
    clock: () -> Clock,
    request: TransactionEditRequest,
    navigation: TransactionEditNavigation,
    modifier: Modifier = Modifier,
    accountNamesOnly: Boolean = false,
) {
    val factory = remember(services, request) { TransactionEditViewModel.factory(services, clock, request) }
    val viewModel: TransactionEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(navigation)
    LaunchedEffect(state.saved) { if (state.saved) latest.onDone() }
    LaunchedEffect(state.notFound) { if (state.notFound) latest.onNotFound() }
    val actions =
        remember(viewModel) {
            TransactionEditActions(
                onTypeChange = viewModel::onTypeChange,
                onTextChange = viewModel::onTextChange,
                onDateChange = viewModel::onDateChange,
                picks =
                    TransactionPickActions(
                        viewModel::onAccountPick,
                        viewModel::onToAccountPick,
                        viewModel::onCategoryPick,
                        viewModel::onTagsDone,
                        viewModel::onBudgetsDone,
                    ),
                save = viewModel::submit,
                onItems = viewModel::onItemsChange,
            )
        }
    TransactionEditScreen(
        state,
        actions,
        onBack = { latest.onBack() },
        modifier = modifier,
        sharedKey = SharedElements.ADD.takeIf { request.id == null },
        accountNamesOnly = accountNamesOnly,
    )
}
