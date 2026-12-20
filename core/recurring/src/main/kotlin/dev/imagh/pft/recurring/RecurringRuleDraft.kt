package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/** The kind of record a missing transfer destination is reported as (never a name). */
private const val ACCOUNT = "account"

/**
 * What the user entered for a new rule, **untrusted until [RecurringService.create] has validated it**.
 *
 * @param name required; trimmed and length-checked. Not unique. For a subscription it is the provider.
 * @param kind recurring or subscription; an EMI draft is refused (see [validated]).
 * @param type EXPENSE, INCOME or TRANSFER.
 * @param amount what each generated transaction is for, positive and at most the ledger's maximum.
 * @param accountId the account the money leaves (expense, transfer) or arrives in (income).
 * @param toAccountId a transfer's destination account; must be null for any other type.
 * @param categoryId the category of the generated item; must be null for a transfer.
 * @param tagIds the tags on the generated item.
 * @param schedule when it falls due; its first date may be at most
 *   [RecurringLimits.MAX_PAST_START_DAYS] days before today (plan §12 Q5).
 * @param mode AUTO or CONFIRM.
 */
data class RecurringRuleDraft(
    val name: String,
    val kind: RuleKind,
    val type: TransactionType,
    val amount: Paise,
    val accountId: AccountId,
    val toAccountId: AccountId?,
    val categoryId: CategoryId?,
    val tagIds: Set<TagId>,
    val schedule: RecurrenceSchedule,
    val mode: RuleMode,
)

/**
 * This draft with the name trimmed and everything checked that does not need the database (pure): what
 * [RecurringService] goes on to check the references of.
 *
 * @throws LedgerError.ManagedByLoan for an EMI draft: an EMI rule is created only by its loan (slice F, FD9),
 *   and this is checked before anything else.
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
 * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the amount.
 * @throws LedgerError.KindMismatch for a subscription that is not an expense.
 * @throws LedgerError.NotFound for a transfer with no destination account.
 * @throws LedgerError.SameAccount for a transfer to its own account.
 * @throws LedgerError.TransferCannotBeItemised for a transfer with a category.
 * @throws LedgerError.InvalidRange for a destination on a non-transfer, an invalid schedule, or a first date
 *   more than [RecurringLimits.MAX_PAST_START_DAYS] days before [today] (366 days ago is fine).
 */
internal fun RecurringRuleDraft.validated(today: LocalDate): RecurringRuleDraft {
    if (kind == RuleKind.EMI) throw LedgerError.ManagedByLoan()
    val checkedName = Validation.requireName(name, LedgerLimits.MAX_NAME_LENGTH)
    Validation.requireAmount(amount)
    requireRuleShape(kind, type, accountId, toAccountId, categoryId)
    requireStartNotTooOld(schedule.validated(), today)
    return copy(name = checkedName)
}

/**
 * Checks that [kind], [type] and the accounts and category agree: a subscription is an expense; a transfer
 * has a destination other than its source and no category; any other type has no destination. Shared by a
 * new rule and an edit.
 */
internal fun requireRuleShape(
    kind: RuleKind,
    type: TransactionType,
    accountId: AccountId,
    toAccountId: AccountId?,
    categoryId: CategoryId?,
) {
    if (kind == RuleKind.SUBSCRIPTION && type != TransactionType.EXPENSE) throw LedgerError.KindMismatch()
    requireTypeShape(type, accountId, toAccountId, categoryId)
}

private fun requireTypeShape(
    type: TransactionType,
    accountId: AccountId,
    toAccountId: AccountId?,
    categoryId: CategoryId?,
) {
    if (type == TransactionType.TRANSFER) {
        requireDestination(accountId, toAccountId)
        if (categoryId != null) throw LedgerError.TransferCannotBeItemised()
    } else if (toAccountId != null) {
        throw LedgerError.InvalidRange()
    }
}

private fun requireDestination(
    accountId: AccountId,
    toAccountId: AccountId?,
) {
    if (toAccountId == null) throw LedgerError.NotFound(ACCOUNT)
    if (toAccountId == accountId) throw LedgerError.SameAccount()
}

/**
 * Refuses a schedule whose first date is more than [RecurringLimits.MAX_PAST_START_DAYS] days before [today]
 * (366 days ago is fine). Shared by a new rule and a new EMI rule (`EmiRuleWriter`).
 *
 * @throws LedgerError.InvalidRange for a first date that is too old.
 */
internal fun requireStartNotTooOld(
    schedule: RecurrenceSchedule,
    today: LocalDate,
) {
    if (schedule.start.isBefore(today.minusDays(RecurringLimits.MAX_PAST_START_DAYS.toLong()))) {
        throw LedgerError.InvalidRange()
    }
}

/** The rule this draft describes, ACTIVE, built on [meta]. [validated] must have been called on it. */
internal fun RecurringRuleDraft.toRule(meta: EntityMeta<RecurringRuleId>): RecurringRule =
    RecurringRule(
        meta = meta,
        name = name,
        kind = kind,
        type = type,
        amount = amount,
        accountId = accountId,
        toAccountId = toAccountId,
        categoryId = categoryId,
        tagIds = tagIds,
        frequency = schedule.frequency,
        repeatEvery = schedule.every,
        startDate = schedule.start,
        endDate = schedule.endDate,
        maxCount = schedule.maxCount,
        mode = mode,
        status = RuleStatus.ACTIVE,
        statusSince = null,
    )
