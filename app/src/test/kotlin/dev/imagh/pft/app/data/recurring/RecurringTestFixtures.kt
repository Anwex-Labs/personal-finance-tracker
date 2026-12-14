package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.Instant
import java.time.LocalDate

/**
 * What the recurring repository tests share: the parents a rule points at (accounts, a category, tags and a
 * transaction, made through the real services) and a rule built from them. Every row a test writes is real, so
 * the foreign keys the schema declares are the ones that hold.
 */
internal class RecurringTestFixtures(
    val kit: RoomTestKit,
) {
    val ruleRepository = RoomRecurringRuleRepository(kit.database.recurringRuleDao(), kit.runner)
    val occurrenceRepository = RoomOccurrenceRepository(kit.database.recurringOccurrenceDao())

    suspend fun account(name: String): Account = kit.accounts.create(AccountDraft(name, AccountType.CASH, Paise(0)))

    suspend fun category(name: String): Category =
        kit.categories.create(null, CategoryKind.EXPENSE, CategoryDraft(name, CategoryColour.CORAL, null))

    suspend fun tag(name: String): Tag = kit.tags.create(name)

    /** One real expense, for an occurrence to point at. */
    suspend fun transaction(account: AccountId): LedgerTransaction =
        kit.transactions
            .create(
                TransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Paise(500),
                    occurredAt = Instant.parse("2026-12-01T06:30:00Z"),
                    accountId = account,
                    lines = listOf(LineDraft(amount = Paise(500), categoryId = null)),
                ),
            ).transaction

    /** Stores a rule through the audited writer, as the service does; [build] adjusts the default expense. */
    suspend fun insertRule(
        id: String,
        account: AccountId,
        category: CategoryId? = null,
        tags: Set<TagId> = emptySet(),
        build: (RecurringRule) -> RecurringRule = { it },
    ): RecurringRule =
        kit.writer.create(ruleRepository, RecurringRuleId(id)) { meta -> build(rule(meta, account, category, tags)) }

    fun rule(
        meta: EntityMeta<RecurringRuleId>,
        account: AccountId,
        category: CategoryId? = null,
        tags: Set<TagId> = emptySet(),
    ) = RecurringRule(
        meta = meta,
        name = "Rent",
        kind = RuleKind.RECURRING,
        type = TransactionType.EXPENSE,
        amount = Paise(1_500_000),
        accountId = account,
        toAccountId = null,
        categoryId = category,
        tagIds = tags,
        frequency = Frequency.MONTHLY,
        repeatEvery = 1,
        startDate = LocalDate.of(2026, 12, 1),
        endDate = null,
        maxCount = null,
        mode = RuleMode.AUTO,
        status = RuleStatus.ACTIVE,
        statusSince = null,
    )

    suspend fun count(table: String): Int =
        kit.database.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM $table")
            .use {
                it.moveToFirst()
                it.getInt(0)
            }
}
