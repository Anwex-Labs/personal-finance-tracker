package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.FactLine
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.Hint
import dev.imagh.pft.app.ui.common.NameField
import dev.imagh.pft.app.ui.common.message
import dev.imagh.pft.app.ui.common.rememberDateFormatter
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * The fields of the loan itself, in the order the form draws them: lender, name, EMI amount, first EMI on, tenure,
 * EMIs already paid, amount borrowed, interest rate and the loan account's last four digits. While
 * [LoanEditUiState.editing] the first EMI date and the EMIs already paid are read-only facts (plan §12 Q4) with the
 * note that says why, in place of the fields that set them. Each field shows its own error and never alters what was
 * typed.
 *
 * **The loan account digits are sensitive** (like an account's last four): the form logs nothing, and the whole
 * activity is `FLAG_SECURE`. They get the number keyboard and no autofill (Compose offers none unless a field asks for
 * it), exactly as the account form's field.
 */
internal fun LazyListScope.loanFields(
    state: LoanEditUiState,
    actions: LoanEditActions,
) {
    item {
        NameField(
            stringResource(R.string.loan_lender_label),
            state.lender,
            onTextChange = { actions.onChange(LoanEditChange.Lender(it)) },
        )
    }
    item {
        NameField(
            stringResource(R.string.loan_name_label),
            state.name,
            onTextChange = { actions.onChange(LoanEditChange.Name(it)) },
        )
    }
    item {
        AmountField(
            stringResource(R.string.loan_emi_label),
            state.emiAmount,
            onTextChange = { actions.onChange(LoanEditChange.EmiAmount(it)) },
        )
    }
    firstEmiField(state, actions)
    item {
        NumberField(
            stringResource(R.string.loan_tenure_label),
            state.tenure,
            onTextChange = { actions.onChange(LoanEditChange.Tenure(it)) },
        )
    }
    emisPaidField(state, actions)
    item {
        AmountField(
            stringResource(R.string.loan_principal_label),
            state.principal,
            onTextChange = { actions.onChange(LoanEditChange.Principal(it)) },
        )
    }
    item {
        NumberField(
            stringResource(R.string.loan_rate_label),
            state.rate,
            onTextChange = { actions.onChange(LoanEditChange.Rate(it)) },
            keyboardType = KeyboardType.Decimal,
            suffix = stringResource(R.string.loan_rate_suffix),
            hint = stringResource(R.string.loan_rate_hint),
        )
    }
    item {
        NumberField(
            stringResource(R.string.loan_fragment_label),
            state.fragment,
            onTextChange = { actions.onChange(LoanEditChange.Fragment(it)) },
            imeAction = ImeAction.Done,
        )
    }
}

/** "First EMI on": a date field for a new loan, a read-only fact for an edited one. */
private fun LazyListScope.firstEmiField(
    state: LoanEditUiState,
    actions: LoanEditActions,
) {
    val first = state.firstEmiOn ?: return
    item {
        val label = stringResource(R.string.loan_first_emi_label)
        if (state.editing) {
            FactLine(label, first.format(rememberDateFormatter()))
        } else {
            DateField(label, first, onDateChange = { actions.onChange(LoanEditChange.FirstEmi(it)) })
        }
    }
}

/** "EMIs already paid": a number field for a new loan, a read-only fact (and the note that says why) for an edit. */
private fun LazyListScope.emisPaidField(
    state: LoanEditUiState,
    actions: LoanEditActions,
) {
    item {
        val label = stringResource(R.string.loan_emis_paid_label)
        if (state.editing) {
            FactLine(label, state.emisPaid.text)
        } else {
            NumberField(
                label,
                state.emisPaid,
                onTextChange = { actions.onChange(LoanEditChange.EmisPaid(it)) },
                hint = stringResource(R.string.loan_emis_paid_hint),
            )
        }
    }
    if (state.editing) item { Hint(stringResource(R.string.loan_fixed_note)) }
}

/**
 * A single-line number field with a number keyboard (the tenure, the EMIs already paid, the rate and the account's
 * last four digits): like every form field it never alters what is typed, and a wrong value is reported afterwards
 * under it. [hint] is the supporting text while there is no error; [keyboardType] is `Decimal` for a rate.
 */
@Composable
private fun NumberField(
    label: String,
    state: FieldState,
    onTextChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Number,
    imeAction: ImeAction = ImeAction.Next,
    suffix: String? = null,
    hint: String? = null,
) {
    val spacing = PftTheme.spacing
    val supporting = state.error?.message() ?: hint
    OutlinedTextField(
        value = state.text,
        onValueChange = onTextChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.sm),
        label = { Text(label) },
        suffix = suffix?.let { { Text(it) } },
        isError = state.error != null,
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
    )
}
