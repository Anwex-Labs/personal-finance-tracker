package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.fakes.LedgerTestKit
import dev.imagh.pft.ledger.identity.Identity
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.fakes.InMemoryOccurrenceRepository
import dev.imagh.pft.recurring.fakes.InMemoryRecurringRuleRepository
import dev.imagh.pft.recurring.loan.EmiRuleWriter
import dev.imagh.pft.recurring.loan.LoanScheduleService
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate

/**
 * The wiring every recurring service test starts from: the ledger kit's fakes, the recurring fakes, a set-up
 * identity and shorthand writers. Build one with [ready].
 */
internal class RecurringFixture private constructor() {
    val kit = LedgerTestKit()
    val ruleRepository = InMemoryRecurringRuleRepository(kit.store)
    val occurrenceRepository = InMemoryOccurrenceRepository(kit.store)
    val templateCheck = RecurringTemplateCheck(kit.accountRepository, kit.categoryRepository, kit.tagRepository)
    val service = serviceWith(ruleRepository)

    /** Writes a loan's EMI rule (slice F, plan FD10). */
    val emiRules =
        EmiRuleWriter(
            kit.writer,
            RecurringStores(ruleRepository, occurrenceRepository),
            templateCheck,
            kit.categoryRepository,
            kit.ids,
        )

    /** A loan and its EMI schedule, created, closed, deleted and restored together (slice F, plan FD11). */
    val loanSchedules = LoanScheduleService(kit.store, kit.loans, kit.loanLinks, service, emiRules)
    val catchUp = catchUpWith(occurrenceRepository)
    val trail get() = kit.store.auditLog.entries

    /** The set-up identity. */
    lateinit var me: Identity
        private set

    /** A bank account, a second one, and one expense and one income category, all live. */
    lateinit var account: Account
        private set
    lateinit var other: Account
        private set
    lateinit var expenseCategory: Category
        private set
    lateinit var incomeCategory: Category
        private set

    /** A service over the same fakes but the given rule repository and writer (to inject a failing store or log). */
    fun serviceWith(
        rules: RecurringRuleRepository,
        writer: AuditedWriter = kit.writer,
    ) = RecurringService(kit.store, writer, RecurringStores(rules, occurrenceRepository), templateCheck, kit.ids)

    /** A catch-up over the same fakes but the given occurrence repository (to inject a failing or stale store). */
    fun catchUpWith(occurrences: OccurrenceRepository) =
        RecurringCatchUp(
            kit.store,
            kit.writer,
            RecurringStores(ruleRepository, occurrences),
            kit.transactions,
            kit.transfers,
            kit.loanLinks,
        )

    /** The rule with its status set straight in the store: a starting state without going through the service. */
    suspend fun withStatus(
        rule: RecurringRule,
        status: RuleStatus,
        since: LocalDate?,
    ): RecurringRule = kit.writer.update(ruleRepository, rule.meta.id) { it.copy(status = status, statusSince = since) }

    /** A monthly schedule starting on [start]. */
    fun monthly(start: LocalDate = day(2026, 12, 1)) = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null)

    /** A draft over the fixture's real records; every argument can be overridden. */
    @Suppress("LongParameterList")
    fun draft(
        name: String = "Rent",
        kind: RuleKind = RuleKind.RECURRING,
        type: TransactionType = TransactionType.EXPENSE,
        amount: Long = 1_000_00,
        accountId: String = account.meta.id.value,
        toAccountId: String? = null,
        categoryId: String? = defaultCategoryFor(type),
        tagIds: Set<String> = emptySet(),
        schedule: RecurrenceSchedule = monthly(),
        mode: RuleMode = RuleMode.CONFIRM,
    ) = aDraft(name, kind, type, amount, accountId, toAccountId, categoryId, tagIds, schedule, mode)

    private fun defaultCategoryFor(type: TransactionType): String? =
        when (type) {
            TransactionType.EXPENSE -> expenseCategory.meta.id.value
            TransactionType.INCOME -> incomeCategory.meta.id.value
            TransactionType.TRANSFER -> null
        }

    /** Creates a rule through the service for the draft [draft] on [today]. */
    suspend fun create(
        draft: RecurringRuleDraft = draft(),
        today: LocalDate = TODAY,
    ): RecurringRule = service.create(draft, today)

    suspend fun newAccount(name: String = "Savings"): Account =
        kit.accounts.create(AccountDraft(name, AccountType.BANK, Paise(0)))

    suspend fun newCategory(
        name: String = "Bills",
        kind: CategoryKind = CategoryKind.EXPENSE,
    ): Category = kit.categories.create(null, kind, CategoryDraft(name, CategoryColour.CORAL))

    suspend fun newTag(name: String = "Home"): Tag = kit.tags.create(name)

    /** The stored rows themselves (tombstones included), not the service's view. */
    fun stored() = ruleRepository.all()

    fun storedOccurrences() = occurrenceRepository.all()

    companion object {
        /** Today in every test that does not say otherwise. */
        val TODAY: LocalDate = day(2026, 12, 7)

        suspend fun ready(): RecurringFixture {
            val f = RecurringFixture()
            f.me = f.kit.initialise()
            f.account = f.newAccount("HDFC")
            f.other = f.newAccount("Cash")
            f.expenseCategory = f.newCategory("Bills", CategoryKind.EXPENSE)
            f.incomeCategory = f.newCategory("Salary", CategoryKind.INCOME)
            return f
        }
    }
}

/**
 * Runs [block], which must be refused with an [E], and checks the refusal changed nothing: no rule or occurrence
 * row written (tombstones and all) and no audit entry appended. Returns the error.
 */
internal suspend inline fun <reified E : Throwable> RecurringFixture.shouldRefuse(block: () -> Any?): E {
    val rules = stored()
    val occurrences = storedOccurrences()
    val trailSize = trail.size
    val error = shouldThrow<E> { block() }
    stored() shouldBe rules
    storedOccurrences() shouldBe occurrences
    trail shouldHaveSize trailSize
    return error
}
