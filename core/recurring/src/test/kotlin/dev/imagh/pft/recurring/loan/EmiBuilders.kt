package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleMode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import java.time.LocalDate

/**
 * A 240-month home loan, 36 EMIs of which were paid before tracking, whose first EMI was on 5 Jan 2023: its
 * schedule starts on 5 Jan 2026 and has 204 EMIs (plan F5a). Every argument can be overridden.
 */
@Suppress("LongParameterList")
internal fun aLoanDraft(
    lender: String = "HDFC Bank",
    name: String? = null,
    emiAmount: Long = 45_000_00,
    firstEmiDate: LocalDate = LocalDate.of(2023, 1, 5),
    tenureMonths: Int? = 240,
    emisBeforeTracking: Int = 36,
) = LoanDraft(
    lender = lender,
    name = name,
    emiAmount = Paise(emiAmount),
    firstEmiDate = firstEmiDate,
    tenureMonths = tenureMonths,
    emisBeforeTracking = emisBeforeTracking,
)

/** The schedule a form would send: the fixture's account, "ask me first". */
internal fun RecurringFixture.aSchedule(mode: RuleMode = RuleMode.CONFIRM) = EmiSchedule(account.meta.id, mode)

/** Creates the default categories (the Loan EMI one among them), as first-run setup does. */
internal suspend fun RecurringFixture.seedCategories() = kit.categories.seedDefaults()

/** A loan made through the real loan service. */
internal suspend fun RecurringFixture.aLoan(draft: LoanDraft = aLoanDraft()): Loan = kit.loans.create(draft)

/** The stored rules of [loan] (tombstones included), not any service's view of them; sorted by id. */
internal fun RecurringFixture.rulesOf(loanId: LoanId): List<RecurringRule> =
    stored().filter { it.loanId == loanId }.sortedBy { it.meta.id.value }

/** Every row a loan call can write, and the audit trail, as one value to compare before and after. */
internal data class World(
    val loans: List<Loan>,
    val rules: List<RecurringRule>,
    val occurrences: List<Occurrence>,
    val transactions: List<LedgerTransaction>,
    val trail: List<AuditEntry>,
)

internal fun RecurringFixture.world() =
    World(kit.loanRepository.all(), stored(), storedOccurrences(), kit.transactionRepository.all(), trail.toList())

/**
 * Runs [block], which must be refused with an [E], and checks the refusal changed **nothing anywhere**: no loan,
 * rule, occurrence or transaction row written (tombstones and all) and no audit entry appended. Returns the error.
 */
internal suspend inline fun <reified E : Throwable> RecurringFixture.shouldRefuseAll(block: () -> Any?): E {
    val before = world()
    val error = shouldThrow<E> { block() }
    world() shouldBe before
    return error
}

/** Runs [block], which must succeed as a no-op: it writes no row and no audit entry anywhere. */
internal suspend inline fun RecurringFixture.shouldWriteNothing(block: () -> Any?) {
    val before = world()
    block()
    world() shouldBe before
}
