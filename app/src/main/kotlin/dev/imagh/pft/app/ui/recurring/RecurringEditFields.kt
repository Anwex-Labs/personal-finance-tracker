package dev.imagh.pft.app.ui.recurring

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.Hint
import dev.imagh.pft.app.ui.common.NameField
import dev.imagh.pft.app.ui.common.SegmentedChoice
import dev.imagh.pft.app.ui.common.rememberDateFormatter
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.TAG_ORDER
import dev.imagh.pft.app.ui.transactions.TypeSelector
import dev.imagh.pft.app.ui.transactions.ValueField
import dev.imagh.pft.app.ui.transactions.typeLabel
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode

/** The kinds, in the order the choice lists them: an explicit list, never the enum's order. */
private val KIND_CHOICES: List<RuleKind> = listOf(RuleKind.RECURRING, RuleKind.SUBSCRIPTION)

/** The types a repeating rule can be, in the order the choice lists them. */
private val TYPE_CHOICES: List<TransactionType> =
    listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER)

/** The "When due" choices, in the order the choice lists them: the default, "Ask me first", first. */
private val MODE_CHOICES: List<RuleMode> = listOf(RuleMode.CONFIRM, RuleMode.AUTO)

/** The sheets of the form's picker fields. Saved with the screen, so a rotation keeps the one that is open. */
internal enum class RecurringSheet { NONE, ACCOUNT, TO_ACCOUNT, CATEGORY, TAGS, UNIT, ENDS }

/**
 * What a rule is (plan ED17, create only): a two-way "Repeating" / "Subscription" choice and, for a repeating rule,
 * the type. A subscription is always an expense, so it has no type field.
 */
internal fun LazyListScope.kindFields(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
) {
    item {
        SegmentedChoice(
            caption = stringResource(R.string.recurring_kind_label),
            options = KIND_CHOICES,
            selected = state.kind,
            label = { stringResource(kindLabelRes(it)) },
            onSelect = { actions.onChange(RecurringEditChange.Kind(it)) },
        )
    }
    if (!state.isSubscription) {
        item { TypeSelector(state.type, TYPE_CHOICES) { actions.onChange(RecurringEditChange.Type(it)) } }
    }
}

@StringRes
private fun kindLabelRes(kind: RuleKind): Int =
    when (kind) {
        RuleKind.RECURRING -> R.string.recurring_kind_repeating
        RuleKind.SUBSCRIPTION -> R.string.recurring_subscription
        // Only here so the `when` is exhaustive: the form routes an EMI rule's edit to its loan (slice F, F8)
        // and never shows one, and EMI is not in [KIND_CHOICES].
        RuleKind.EMI -> R.string.recurring_kind_emi
    }

/**
 * What cannot change once a rule exists (plan §12 Q1), as read-only facts in place of the fields that set them: its
 * kind, its type (not for a subscription, which is an expense), how often it repeats and its first due date.
 */
internal fun LazyListScope.factFields(state: RecurringEditUiState) {
    item { Fact(stringResource(R.string.recurring_kind_label), stringResource(kindLabelRes(state.kind))) }
    if (!state.isSubscription) {
        item { Fact(stringResource(R.string.transaction_type_label), stringResource(typeLabel(state.type))) }
    }
    item {
        val every = state.every.text.toIntOrNull() ?: 1
        val words = rememberRecurringTexts().schedule
        Fact(stringResource(R.string.recurring_repeats_label), words.every(state.frequency, every))
    }
    state.startsOn?.let { start ->
        item { Fact(stringResource(R.string.recurring_starts_label), start.format(rememberDateFormatter())) }
    }
    item { Hint(stringResource(R.string.recurring_fixed_note)) }
}

/** One read-only fact: its caption over its value, spoken together as one. */
@Composable
private fun Fact(
    label: String,
    value: String,
) {
    val spacing = PftTheme.spacing
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter, vertical = spacing.sm)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The fields every rule has: name (the provider of a subscription), amount, account, a transfer's destination, the
 * category (not for a transfer) and tags. [open] opens a picker sheet.
 */
internal fun LazyListScope.ruleFields(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
    open: (RecurringSheet) -> Unit,
) {
    item {
        val label = if (state.isSubscription) R.string.recurring_provider_label else R.string.recurring_name_label
        NameField(
            stringResource(label),
            state.name,
            onTextChange = { actions.onChange(RecurringEditChange.Name(it)) },
        )
    }
    item {
        AmountField(
            stringResource(R.string.recurring_amount_label),
            state.amount,
            onTextChange = { actions.onChange(RecurringEditChange.Amount(it)) },
        )
    }
    item {
        val label = if (state.isTransfer) R.string.transaction_from_label else R.string.transaction_account_label
        ValueField(stringResource(label), accountName(state, state.accountId), state.accountError) {
            open(RecurringSheet.ACCOUNT)
        }
    }
    if (state.isTransfer) {
        item {
            ValueField(
                stringResource(R.string.transaction_to_label),
                accountName(state, state.toAccountId),
                state.toAccountError,
            ) { open(RecurringSheet.TO_ACCOUNT) }
        }
    } else {
        item {
            val name = state.categoryId?.let { state.names.categories[it]?.name }.orEmpty()
            ValueField(stringResource(R.string.transaction_category_label), name, state.categoryError) {
                open(RecurringSheet.CATEGORY)
            }
        }
    }
    item {
        val names = state.tagIds.mapNotNull(state.names.tags::get).sortedWith(TAG_ORDER)
        ValueField(stringResource(R.string.transaction_tags_label), names.joinToString(", "), state.tagsError) {
            open(RecurringSheet.TAGS)
        }
    }
}

/** The name of the account [id] (an archived one too, for a rule that keeps it), or nothing before one is chosen. */
@Composable
private fun accountName(
    state: RecurringEditUiState,
    id: AccountId?,
): String = id?.let { state.names.accounts[it] ?: stringResource(R.string.transaction_unknown_account) }.orEmpty()

/** "When due": ask first (the default) or add automatically, with a one-line hint of what the choice does. */
internal fun LazyListScope.modeFields(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
) {
    item {
        SegmentedChoice(
            caption = stringResource(R.string.recurring_mode_label),
            options = MODE_CHOICES,
            selected = state.mode,
            label = { stringResource(modeLabelRes(it)) },
            onSelect = { actions.onChange(RecurringEditChange.Mode(it)) },
        )
        Hint(stringResource(modeHintRes(state.mode)))
    }
}

@StringRes
private fun modeLabelRes(mode: RuleMode): Int =
    when (mode) {
        RuleMode.CONFIRM -> R.string.recurring_mode_confirm
        RuleMode.AUTO -> R.string.recurring_mode_auto
    }

@StringRes
private fun modeHintRes(mode: RuleMode): Int =
    when (mode) {
        RuleMode.CONFIRM -> R.string.recurring_mode_confirm_hint
        RuleMode.AUTO -> R.string.recurring_mode_auto_hint
    }
