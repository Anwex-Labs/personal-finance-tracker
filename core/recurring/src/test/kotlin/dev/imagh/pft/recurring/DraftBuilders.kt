package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/** A draft with the pieces a test cares about; the rest is a valid monthly "Rent" expense starting on 1 Nov 2026. */
@Suppress("LongParameterList")
internal fun aDraft(
    name: String = "Rent",
    kind: RuleKind = RuleKind.RECURRING,
    type: TransactionType = TransactionType.EXPENSE,
    amount: Long = 1_000_00,
    accountId: String = "a1",
    toAccountId: String? = null,
    categoryId: String? = "c1",
    tagIds: Set<String> = emptySet(),
    schedule: RecurrenceSchedule = RecurrenceSchedule(Frequency.MONTHLY, 1, day(2026, 11, 1), null, null),
    mode: RuleMode = RuleMode.CONFIRM,
): RecurringRuleDraft =
    RecurringRuleDraft(
        name,
        kind,
        type,
        Paise(amount),
        AccountId(accountId),
        toAccountId?.let { AccountId(it) },
        categoryId?.let { CategoryId(it) },
        tagIds.map { TagId(it) }.toSet(),
        schedule,
        mode,
    )

/** An edit that changes nothing about [of] except what is passed. */
@Suppress("LongParameterList")
internal fun anEdit(
    of: RecurringRule,
    name: String = of.name,
    amount: Long = of.amount.value,
    accountId: AccountId = of.accountId,
    toAccountId: AccountId? = of.toAccountId,
    categoryId: CategoryId? = of.categoryId,
    tagIds: Set<TagId> = of.tagIds,
    endDate: LocalDate? = of.endDate,
    maxCount: Int? = of.maxCount,
    mode: RuleMode = of.mode,
): RecurringRuleEdit =
    RecurringRuleEdit(name, Paise(amount), accountId, toAccountId, categoryId, tagIds, endDate, maxCount, mode)
