package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * What the user changed on an existing rule, **untrusted until [RecurringService.edit] has validated it**.
 * It has no kind, type, frequency, "every", first date or anchor day: those are fixed at creation, because
 * changing them would rewrite which past dates were due (plan §12 Q1). The end date and count stay editable.
 *
 * @param name the new name, trimmed and checked like a new rule's.
 * @param amount what each generated transaction is for from now on, positive.
 * @param accountId the account the money leaves or arrives in.
 * @param toAccountId a transfer's destination; must be null for any other type and set for a transfer.
 * @param categoryId the category of the generated item; must be null for a transfer.
 * @param tagIds the tags on the generated item.
 * @param endDate the last day a date may fall on, or null; at most one of this and [maxCount].
 * @param maxCount how many dates there are in all, or null.
 * @param mode AUTO or CONFIRM.
 */
data class RecurringRuleEdit(
    val name: String,
    val amount: Paise,
    val accountId: AccountId,
    val toAccountId: AccountId?,
    val categoryId: CategoryId?,
    val tagIds: Set<TagId>,
    val endDate: LocalDate?,
    val maxCount: Int?,
    val mode: RuleMode,
)

/**
 * This edit with the name trimmed and everything checked that does not need the database, judged against
 * [rule] (its kind, type and start). The first date is **not** held to the 366-day limit: that is for a new
 * rule.
 *
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] / [LedgerError.AmountNotPositive] /
 *   [LedgerError.AmountTooLarge] as for [RecurringRuleDraft].
 * @throws LedgerError.NotFound / [LedgerError.SameAccount] / [LedgerError.TransferCannotBeItemised] for a
 *   transfer's destination and category, and [LedgerError.InvalidRange] for a destination on a non-transfer.
 * @throws LedgerError.InvalidRange for an end date before the start, both an end date and a count, or a count
 *   outside its range.
 */
internal fun RecurringRuleEdit.validated(rule: RecurringRule): RecurringRuleEdit {
    val checkedName = Validation.requireName(name, LedgerLimits.MAX_NAME_LENGTH)
    Validation.requireAmount(amount)
    requireRuleShape(rule.kind, rule.type, accountId, toAccountId, categoryId)
    rule.schedule.copy(endDate = endDate, maxCount = maxCount).validated()
    return copy(name = checkedName)
}

/** This rule with [edit] applied; [edit] must already be validated for it. Nothing outside the edit changes. */
internal fun RecurringRule.applying(edit: RecurringRuleEdit): RecurringRule =
    copy(
        name = edit.name,
        amount = edit.amount,
        accountId = edit.accountId,
        toAccountId = edit.toAccountId,
        categoryId = edit.categoryId,
        tagIds = edit.tagIds,
        endDate = edit.endDate,
        maxCount = edit.maxCount,
        mode = edit.mode,
    )
