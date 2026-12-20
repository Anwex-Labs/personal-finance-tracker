package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.Instant
import java.time.LocalDate

/** A date by year, month and day, short enough for tables of cases. */
internal fun day(
    year: Int,
    month: Int,
    day: Int,
): LocalDate = LocalDate.of(year, month, day)

/** Shared meta for models built without a service. */
internal fun ruleMeta(id: String = "r1") =
    EntityMeta(RecurringRuleId(id), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1"))

/**
 * A rule with the pieces a test cares about; the rest is a valid monthly "Rent" expense. Built straight through
 * the constructor, so a test can hand it parts that disagree.
 */
@Suppress("LongParameterList")
internal fun aRule(
    name: String = "Rent",
    kind: RuleKind = RuleKind.RECURRING,
    type: TransactionType = TransactionType.EXPENSE,
    accountId: String = "a1",
    toAccountId: String? = null,
    categoryId: String? = "c1",
    tagIds: Set<String> = emptySet(),
    frequency: Frequency = Frequency.MONTHLY,
    repeatEvery: Int = 1,
    startDate: LocalDate = day(2026, 11, 1),
    endDate: LocalDate? = null,
    maxCount: Int? = null,
    mode: RuleMode = RuleMode.CONFIRM,
    status: RuleStatus = RuleStatus.ACTIVE,
    statusSince: LocalDate? = null,
    loanId: String? = null,
    anchorDay: Int? = null,
): RecurringRule =
    RecurringRule(
        meta = ruleMeta(),
        name = name,
        kind = kind,
        type = type,
        amount = Paise(1_000_00),
        accountId = AccountId(accountId),
        toAccountId = toAccountId?.let { AccountId(it) },
        categoryId = categoryId?.let { CategoryId(it) },
        tagIds = tagIds.map { TagId(it) }.toSet(),
        frequency = frequency,
        repeatEvery = repeatEvery,
        startDate = startDate,
        endDate = endDate,
        maxCount = maxCount,
        mode = mode,
        status = status,
        statusSince = statusSince,
        loanId = loanId?.let { LoanId(it) },
        anchorDay = anchorDay,
    )

/** An occurrence with the pieces a test cares about; built straight through the constructor. */
internal fun anOccurrence(
    id: String = "o1",
    ruleId: String = "r1",
    dueDate: LocalDate = day(2026, 11, 1),
    state: OccurrenceState = OccurrenceState.PENDING,
    transactionId: String? = null,
): Occurrence =
    Occurrence(
        meta = EntityMeta(OccurrenceId(id), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1")),
        ruleId = RecurringRuleId(ruleId),
        dueDate = dueDate,
        state = state,
        transactionId = transactionId?.let { TransactionId(it) },
    )
