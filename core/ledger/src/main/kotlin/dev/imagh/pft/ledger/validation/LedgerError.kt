package dev.imagh.pft.ledger.validation

import dev.imagh.pft.money.Paise

/**
 * Every way a ledger operation can be refused for a reason the user can fix or the UI can explain.
 *
 * Services throw these instead of returning error codes, and the ViewModels map them (an
 * exhaustive `when`) to field errors or messages. Slices add their own cases here as they need
 * them (`AccountInUse`, `DepthExceeded`, ...), so the whole vocabulary stays in one place.
 *
 * **Messages never contain user content** (names, amounts, text): errors reach logs and the
 * diagnostics screen, which must stay free of financial data (CLAUDE.md §3.7). They carry the
 * kind of thing and the limit only.
 */
sealed class LedgerError(
    message: String,
) : RuntimeException(message) {
    /** A required name or title was empty or only whitespace. */
    class BlankName : LedgerError("A name is required")

    /** A name or title is longer than [max] characters (after trimming). */
    class NameTooLong(
        val max: Int,
    ) : LedgerError("A name may be at most $max characters")

    /** An amount was zero or negative; transaction amounts are always positive. */
    class AmountNotPositive : LedgerError("The amount must be greater than zero")

    /** An amount is above the allowed [max]. */
    class AmountTooLarge(
        val max: Paise,
    ) : LedgerError("The amount is above the allowed maximum")

    /** The referenced record (described by [what], such as `account`) does not exist. */
    class NotFound(
        val what: String,
    ) : LedgerError("No such $what")

    /** The referenced record ([what]) has been deleted. */
    class Deleted(
        val what: String,
    ) : LedgerError("This $what has been deleted")

    /** The referenced record ([what]) is archived and cannot be used for new entries. */
    class Archived(
        val what: String,
    ) : LedgerError("This $what is archived")

    /** First-run setup was attempted on a device that already has an identity. */
    class AlreadyInitialised : LedgerError("This device is already set up")

    /** An operation needs the current user and device, and first-run setup has not happened. */
    class NotInitialised : LedgerError("This device is not set up yet")

    /**
     * The stored identity is inconsistent (the current device or its user is missing). The app
     * fails closed rather than treating the device as new and creating a second identity.
     */
    class IdentityCorrupt : LedgerError("The stored identity is inconsistent")

    /** A setting key is not a lower-case identifier of the allowed length, or is reserved. */
    class InvalidSettingKey : LedgerError("Invalid setting key")

    /** A setting value is longer than [max] characters. */
    class SettingValueTooLong(
        val max: Int,
    ) : LedgerError("A setting value may be at most $max characters")

    /** An account's last-digits identifier is not exactly four digits `0-9`. */
    class InvalidMaskedIdentifier : LedgerError("The identifier must be exactly four digits")

    /** A sub-category was put under a category that is itself a sub-category: two levels only. */
    class DepthExceeded : LedgerError("Categories can only be nested two levels")

    /**
     * A category is the wrong kind (expense or income) for where it is used: a sub-category of a
     * different kind than its parent, or a transaction line whose category does not match the
     * transaction's type (an income category on an expense).
     */
    class KindMismatch : LedgerError("Category kind does not match")

    /** A category still has sub-categories, so it cannot be deleted yet. */
    class HasChildren : LedgerError("Delete the sub-categories first")

    /** A reorder named a different set of categories than the ones that are there now. */
    class InvalidOrder : LedgerError("The order does not match the current categories")

    /** A category icon is not a symbol key or an emoji in the allowed form. */
    class InvalidIcon : LedgerError("The icon is not valid")

    /**
     * Another record of the same kind already has this name. [what] is the kind of record (such as
     * `category`), **never the name**: the name is user content and must not reach logs.
     */
    class DuplicateName(
        val what: String,
    ) : LedgerError("A $what with this name already exists")

    /**
     * A live transaction still uses the account, category or tag ([what] is the kind of record, never
     * its name), so it cannot be deleted: archive it instead (L-2). Counts only live
     * transactions (for a category or tag, their live lines), so a deleted transaction never blocks.
     */
    class InUse(
        val what: String,
    ) : LedgerError("This $what is in use by transactions")

    /** The category is a system category (such as Loan EMI), which can be renamed but not archived or deleted. */
    class SystemCategoryProtected : LedgerError("This category cannot be archived or deleted")

    /**
     * A transaction's lines (items) do not add up exactly to its amount, or it has none (the sum
     * invariant, CLAUDE.md §3.8). The message names no amount.
     */
    class BreakdownMismatch : LedgerError("The items do not add up to the amount")

    /** A transaction was given more than [max] lines (items). */
    class TooManyLines(
        val max: Int,
    ) : LedgerError("A transaction may have at most $max items")

    /** The same line id appears more than once in one list of lines. */
    class DuplicateLine : LedgerError("An item appears more than once")

    /**
     * A transfer was sent where only an expense or income is allowed. Thrown by `TransactionService`
     * when: a draft is a transfer (create or edit); an edit targets a stored transfer leg, or would
     * change a transaction between transfer and expense or income (delete and re-create it instead);
     * `markVerified` targets a transfer leg; or `delete` / `restore` targets a transfer row with no group
     * id, whose other leg cannot be found. A transfer is created and edited with `TransferService`.
     */
    class IsTransfer : LedgerError("Transfers are created and edited as transfers")

    /** A transfer was asked to move money from an account to the same account. */
    class SameAccount : LedgerError("A transfer needs two different accounts")

    /**
     * A transfer leg was given a category, or more or fewer than one line. A transfer is not spending,
     * so it has no category and no items (IT §3.3 rule 2).
     */
    class TransferCannotBeItemised : LedgerError("A transfer has no categories or items")

    /**
     * A transaction filter's range runs backwards or is out of bounds: a `from` date after its `to`, an
     * `amountMin` above its `amountMax`, or a date outside years 1 to 9999. The message names no value.
     */
    class InvalidRange : LedgerError("The range is not valid")

    /**
     * A transaction was assigned to budgets it cannot be assigned to (plan BD16): an income, or a budget that
     * counts by scope instead of by assignment. The message names no budget.
     */
    class NotAssignable : LedgerError("This cannot be assigned to a budget")

    /**
     * A due date of a recurring rule was already handled the other way (slice E, ED5): it was confirmed and is
     * now being skipped, or it was skipped and is now being confirmed. Doing the same thing again is a no-op,
     * not this error. The message names no rule and no date.
     */
    class AlreadyHandled : LedgerError("This date has already been handled")

    /**
     * A recurring rule is an EMI, which belongs to its loan (slice F, FD9): it cannot be created, edited, deleted
     * or restored on its own, only through the loan that owns it. Pausing, resuming and cancelling stay allowed.
     * The message names no rule and no loan.
     */
    class ManagedByLoan : LedgerError("This is managed from its loan")

    /**
     * A transaction is tied to a loan and the change would break that tie (slice F, FD4, FD5): it is an EMI or a
     * converted purchase and an edit would make it an income, or a link of the other kind was asked for (an EMI
     * cannot also be converted, nor a converted purchase made an EMI). Unlink it first. The message names no
     * loan and no transaction.
     */
    class LoanLinked : LedgerError("Unlink it from its loan first")

    /**
     * A transaction is a goal contribution and was offered to a loan as the purchase converted into it (slice G,
     * GD5): a converted purchase has left every ledger sum, so it can never count towards a goal. Remove it from
     * the goal first. The message names no goal and no transaction.
     */
    class GoalLinked : LedgerError("Remove it from its goal first")

    /**
     * Something other than an expense was offered to a loan as an EMI or as a converted purchase (slice F, FD5).
     * A transfer leg is [IsTransfer], not this. The message names no transaction.
     */
    class NotLinkable : LedgerError("Only an expense can be linked to a loan")
}
