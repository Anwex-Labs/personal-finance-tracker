package dev.imagh.pft.app.ui.common

import androidx.annotation.StringRes
import dev.imagh.pft.R
import dev.imagh.pft.ledger.validation.LedgerError

/**
 * The [FieldError] to show under a field for this ledger error, or null if the error is not about
 * a field and the form shows it as a form-level message instead (not set up, corrupt identity,
 * unknown record, and so on).
 *
 * The `when` is exhaustive on purpose, with no `else`: a new [LedgerError] case fails compilation
 * here until someone decides whether it belongs to a field.
 */
fun LedgerError.toFieldError(): FieldError? =
    when (this) {
        is LedgerError.BlankName -> FieldError.Required
        is LedgerError.NameTooLong -> FieldError.TooLong(max)
        is LedgerError.InvalidMaskedIdentifier -> FieldError.InvalidLastFour
        is LedgerError.DuplicateName -> FieldError.Duplicate
        is LedgerError.AmountNotPositive,
        is LedgerError.AmountTooLarge,
        is LedgerError.NotFound,
        is LedgerError.Deleted,
        is LedgerError.Archived,
        is LedgerError.AlreadyInitialised,
        is LedgerError.NotInitialised,
        is LedgerError.IdentityCorrupt,
        is LedgerError.InvalidSettingKey,
        is LedgerError.SettingValueTooLong,
        // Category rules that are not about one typed field: the screen shows them as a form-level message.
        is LedgerError.DepthExceeded,
        is LedgerError.KindMismatch,
        is LedgerError.HasChildren,
        is LedgerError.InvalidOrder,
        is LedgerError.InvalidIcon,
        is LedgerError.SystemCategoryProtected,
        // Delete was refused because transactions use it: a list notice, never a field of a form.
        is LedgerError.InUse,
        // Transaction rules about the items as a whole, not one typed field: a form-level message.
        is LedgerError.BreakdownMismatch,
        is LedgerError.TooManyLines,
        // Not about anything the user typed: a doubled item id, or a transfer sent to the plain
        // transaction calls. No field to mark.
        is LedgerError.DuplicateLine,
        is LedgerError.IsTransfer,
        // A transfer's own rules: the same account on both sides, or a category or items on a transfer.
        // The transfer form (C4b) offers neither a category nor items, so these are form-level, not a field.
        is LedgerError.SameAccount,
        is LedgerError.TransferCannotBeItemised,
        // A filter's range runs backwards: the filter sheet (C5b) stops it before it applies, so no field here.
        is LedgerError.InvalidRange,
        // A transaction sent to budgets it cannot take (an income, or a budget that counts by scope): the form
        // hides the field for an income and offers only assignable budgets, so this is a guard and its message
        // is form-level (D4g), never a field of the form and never carrying a budget's name.
        is LedgerError.NotAssignable,
        // A recurring date confirmed after it was skipped, or skipped after it was confirmed (slice E ED5): the
        // recurring screens (E4) show it as a form-level message; no field of any form is at fault.
        is LedgerError.AlreadyHandled,
        // An EMI rule edited, deleted or restored through the recurring screens (slice F, FD9): those screens do not
        // offer it (F8 sends the user to the loan), so this is a guard with a form-level message, never a field.
        is LedgerError.ManagedByLoan,
        // An EMI or converted purchase linked the other way (slice F, FD4, FD5): the transaction detail offers Link and
        // Convert to an unlinked expense only, so this is a stale screen; its form-level text is [formMessageRes]'s.
        // (The edit form no longer offers Income for a linked expense, so it cannot reach this by editing.)
        is LedgerError.LoanLinked,
        // An income offered to a loan as an EMI or a converted purchase: the detail offers the loan actions on an
        // expense only, so this is a stale screen, never a field; its text is [formMessageRes]'s.
        is LedgerError.NotLinkable,
        // A goal contribution offered to a loan as a converted purchase (slice G, GD5): a stale screen, never a
        // field; its text is [formMessageRes]'s.
        is LedgerError.GoalLinked,
        -> null
    }

/**
 * The fixed, form-level message for the three answers a stale screen gets from the loan links (slices F7a, G6b):
 * "Unlink it from its loan first" ([LedgerError.LoanLinked]), "Only an expense can be linked to a loan"
 * ([LedgerError.NotLinkable]) and "Remove it from its goal first" ([LedgerError.GoalLinked]); null for every other
 * error (they have a field, or a message of their own). The texts are fixed: they carry no name, no amount and none
 * of the error's text.
 */
@StringRes
internal fun LedgerError.formMessageRes(): Int? =
    when (this) {
        is LedgerError.LoanLinked -> R.string.error_loan_linked
        is LedgerError.NotLinkable -> R.string.error_not_linkable
        is LedgerError.GoalLinked -> R.string.error_goal_linked
        else -> null
    }
