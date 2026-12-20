package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.CatchUpResult
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.RecurringIds
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.day
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** A 12-month loan whose first EMI was on 8 Sep 2026 with none paid before: three EMIs are due by [TODAY]. */
private suspend fun RecurringFixture.emiLoan(mode: RuleMode): Pair<Loan, RecurringRule> {
    seedCategories()
    val loan =
        loanSchedules.create(
            aLoanDraft(firstEmiDate = day(2026, 9, 8), tenureMonths = 12, emisBeforeTracking = 0),
            aSchedule(mode),
            null,
            TODAY,
        )
    return loan to checkNotNull(loanSchedules.scheduleOf(loan.meta.id))
}

/**
 * A 24-month loan whose first EMI was on 31 Oct 2025 with 4 paid before tracking: the rule starts on 28 Feb 2026
 * (the 31st clamped) and is anchored on the 31st, so it falls due on 31 Mar and 30 Apr, the loan's own days.
 */
private suspend fun RecurringFixture.clampedEmiLoan(mode: RuleMode): Pair<Loan, RecurringRule> {
    seedCategories()
    val loan =
        loanSchedules.create(
            aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
            aSchedule(mode),
            null,
            MAY_1,
        )
    return loan to checkNotNull(loanSchedules.scheduleOf(loan.meta.id))
}

private val MAY_1: LocalDate = day(2026, 5, 1)

/** The three due dates of [clampedEmiLoan] by [MAY_1]: 28 Feb, then the loan's 31 Mar and 30 Apr. */
private val CLAMPED_DUE: List<LocalDate> = listOf(day(2026, 2, 28), day(2026, 3, 31), day(2026, 4, 30))

private val CREATED_THREE = CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 0)
private val BLOCKED_THREE = CatchUpResult(created = 0, pending = 0, blocked = 3, failedRules = 0)
private val PENDING_THREE = CatchUpResult(created = 0, pending = 3, blocked = 0, failedRules = 0)

/** How many audit entries the trail holds for transactions and their lines. */
private fun RecurringFixture.ledgerEntryCount() =
    trail.count { it.entityType == "ledger_transaction" || it.entityType == "transaction_line" }

private fun RecurringFixture.emisOf(loan: Loan) =
    kit.transactionRepository
        .all()
        .filter { it.loanId == loan.meta.id }
        .sortedBy { it.occurredAt }

/** What the audit trail says about one transaction and its lines, oldest first: entity, action, source. */
private data class Trail(
    val entity: String,
    val action: AuditAction,
    val source: AuditSource,
)

private suspend fun RecurringFixture.trailOf(id: TransactionId): List<Pair<Trail, AuditEntry>> {
    val lines =
        kit.transactions
            .get(id)!!
            .lines
            .map { it.meta.id.value }
    return trail
        .filter {
            (it.entityType == "ledger_transaction" && it.entityId == id.value) ||
                (it.entityType == "transaction_line" && it.entityId in lines)
        }.map { Trail(it.entityType, it.action, it.source) to it }
}

/**
 * Catch-up and confirm link the EMIs of a loan's rule (slice F, plan FD12): the link is written in the date's own
 * transaction, so a date is a linked EMI or nothing. Real ledger services over the in-memory kit, whose runner
 * rolls the outermost block back with its audit rows.
 */
class RecurringCatchUpEmiTest :
    FunSpec({
        context("an automatic EMI rule") {
            test("three months back become three unverified EMIs of the loan, audited as the engine throughout") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.AUTO)

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CREATED_THREE

                val emis = f.emisOf(loan)
                emis.map { it.occurredAt } shouldContainExactly
                    DUE.map { it.atStartOfDay(KOLKATA).toInstant() }
                emis.forEach { emi ->
                    emi.loanId shouldBe loan.meta.id
                    emi.state shouldBe TxnState.UNVERIFIED
                    emi.source shouldBe TxnSource.RECURRING
                    emi.amount shouldBe Paise(45_000_00)
                    f.trailOf(emi.meta.id).map { it.first } shouldContainExactly
                        listOf(
                            Trail("ledger_transaction", AuditAction.CREATE, AuditSource.RECURRING),
                            Trail("transaction_line", AuditAction.CREATE, AuditSource.RECURRING),
                            Trail("ledger_transaction", AuditAction.UPDATE, AuditSource.RECURRING),
                        )
                    f
                        .trailOf(emi.meta.id)
                        .last()
                        .second.changes shouldBe
                        mapOf("loan_id" to FieldChange(null, loan.meta.id.value))
                }
                f.storedOccurrences().map { it.state }.toSet() shouldBe setOf(OccurrenceState.CREATED)
                f.storedOccurrences().sortedBy { it.dueDate }.map { it.transactionId } shouldContainExactly
                    DUE.map { RecurringIds.transaction(rule.meta.id, it) }
                f.kit.loanOverview
                    .detail(loan.meta.id)!!
                    .progress.paidCount shouldBe 3
            }

            test("a second run writes nothing") {
                val f = RecurringFixture.ready()
                f.emiLoan(RuleMode.AUTO)
                f.catchUp.catchUp(TODAY, KOLKATA)

                f.shouldWriteNothing {
                    f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)
                }
            }

            test("a clamped start is caught up on the loan's own days: 28 Feb, 31 Mar, 30 Apr") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.clampedEmiLoan(RuleMode.AUTO)

                f.catchUp.catchUp(MAY_1, KOLKATA) shouldBe CREATED_THREE

                val emis = f.emisOf(loan)
                emis.map { it.occurredAt } shouldContainExactly
                    CLAMPED_DUE.map { it.atStartOfDay(KOLKATA).toInstant() }
                emis.forEach {
                    it.loanId shouldBe loan.meta.id
                    it.state shouldBe TxnState.UNVERIFIED
                }
                val occurrences = f.storedOccurrences().filter { it.ruleId == rule.meta.id }.sortedBy { it.dueDate }
                occurrences.map { it.dueDate } shouldContainExactly CLAMPED_DUE
                occurrences.map { it.state }.toSet() shouldBe setOf(OccurrenceState.CREATED)
                occurrences.map { it.transactionId } shouldContainExactly
                    CLAMPED_DUE.map { RecurringIds.transaction(rule.meta.id, it) }
                f.trail.count { it.entityType == "recurring_occurrence" && it.action == AuditAction.CREATE } shouldBe 3
            }

            test("a second run on the clamped start's dates writes nothing") {
                val f = RecurringFixture.ready()
                f.clampedEmiLoan(RuleMode.AUTO)
                f.catchUp.catchUp(MAY_1, KOLKATA)

                f.shouldWriteNothing {
                    f.catchUp.catchUp(MAY_1, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)
                }
            }

            test("a loan deleted through the loan service leaves the dates waiting, with nothing half written") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.AUTO)
                f.kit.loans.delete(loan.meta.id)
                val ledgerEntries = f.ledgerEntryCount()

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe BLOCKED_THREE

                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
                f.ledgerEntryCount() shouldBe ledgerEntries
                f.trail.none { it.entityType == "ledger_transaction" && "loan_id" in it.changes } shouldBe true
                f.storedOccurrences().filter { it.ruleId == rule.meta.id }.forEach {
                    it.state shouldBe OccurrenceState.PENDING
                    it.transactionId shouldBe null
                }
                f.storedOccurrences() shouldHaveSize 3
            }
        }

        context("a confirm-first EMI rule") {
            test("waits as pending, then a confirm writes a verified EMI of the loan, audited as the user") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.CONFIRM)

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe PENDING_THREE
                f.emisOf(loan).shouldBeEmpty()

                val done = f.catchUp.confirm(rule.meta.id, day(2026, 10, 8), ConfirmAdjust(), TODAY, KOLKATA)

                done.state shouldBe OccurrenceState.CREATED
                val emi = f.emisOf(loan).single()
                emi.meta.id shouldBe done.transactionId
                emi.state shouldBe TxnState.VERIFIED
                emi.loanId shouldBe loan.meta.id
                f.trailOf(emi.meta.id).map { it.first } shouldContainExactly
                    listOf(
                        Trail("ledger_transaction", AuditAction.CREATE, AuditSource.MANUAL),
                        Trail("transaction_line", AuditAction.CREATE, AuditSource.MANUAL),
                        Trail("ledger_transaction", AuditAction.UPDATE, AuditSource.MANUAL),
                    )
                f.kit.loanOverview
                    .detail(loan.meta.id)!!
                    .progress.paidCount shouldBe 1
            }

            test("on a clamped start the 28th of March is no due date and the 31st is") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.clampedEmiLoan(RuleMode.CONFIRM)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.catchUp.confirm(rule.meta.id, day(2026, 3, 28), ConfirmAdjust(), MAY_1, KOLKATA)
                }
                f.emisOf(loan).shouldBeEmpty()
                f.storedOccurrences().none { it.dueDate == day(2026, 3, 28) } shouldBe true

                val done = f.catchUp.confirm(rule.meta.id, day(2026, 3, 31), ConfirmAdjust(), MAY_1, KOLKATA)

                val emi = f.emisOf(loan).single()
                emi.meta.id shouldBe done.transactionId
                emi.loanId shouldBe loan.meta.id
                emi.state shouldBe TxnState.VERIFIED
                emi.occurredAt shouldBe day(2026, 3, 31).atStartOfDay(KOLKATA).toInstant()
            }

            test("an adjusted amount and day are still linked") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.CONFIRM)

                f.catchUp.confirm(
                    rule.meta.id,
                    day(2026, 11, 8),
                    ConfirmAdjust(amount = Paise(44_000_00), occurredOn = day(2026, 11, 10)),
                    TODAY,
                    KOLKATA,
                )

                val emi = f.emisOf(loan).single()
                emi.amount shouldBe Paise(44_000_00)
                emi.occurredAt shouldBe day(2026, 11, 10).atStartOfDay(KOLKATA).toInstant()
            }

            test("a second confirm of the same date writes nothing") {
                val f = RecurringFixture.ready()
                val (_, rule) = f.emiLoan(RuleMode.CONFIRM)
                f.catchUp.confirm(rule.meta.id, day(2026, 10, 8), ConfirmAdjust(), TODAY, KOLKATA)

                f.shouldWriteNothing {
                    f.catchUp.confirm(rule.meta.id, day(2026, 10, 8), ConfirmAdjust(), TODAY, KOLKATA)
                }
            }

            test("a loan deleted directly through the loan service refuses the confirm and writes nothing") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.CONFIRM)
                f.catchUp.catchUp(TODAY, KOLKATA)
                f.kit.loans.delete(loan.meta.id)

                val error =
                    f.shouldRefuseAll<LedgerError.Deleted> {
                        f.catchUp.confirm(rule.meta.id, day(2026, 10, 8), ConfirmAdjust(), TODAY, KOLKATA)
                    }

                error.what shouldBe "loan"
                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
                f.storedOccurrences().map { it.state }.toSet() shouldBe setOf(OccurrenceState.PENDING)
            }

            test("a confirm with no row yet is refused the same way, with no occurrence written") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.CONFIRM)
                f.kit.loans.delete(loan.meta.id)

                f.shouldRefuseAll<LedgerError.Deleted> {
                    f.catchUp.confirm(rule.meta.id, day(2026, 10, 8), ConfirmAdjust(), TODAY, KOLKATA)
                }

                f.storedOccurrences().shouldBeEmpty()
            }
        }

        context("a closed loan") {
            // LoanLinks lets a closed loan be linked (a last EMI recorded late), so catch-up and confirm still link.
            test("catch-up writes and links the dates the rule owed up to the day the loan was closed") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.AUTO)
                f.loanSchedules.close(loan.meta.id, day(2026, 10, 20))

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe
                    CatchUpResult(created = 2, pending = 0, blocked = 0, failedRules = 0)

                f.kit.loanRepository
                    .all()
                    .single()
                    .isClosed shouldBe true
                f.emisOf(loan).map { it.occurredAt } shouldContainExactly
                    DUE.take(2).map { it.atStartOfDay(KOLKATA).toInstant() }
                f.emisOf(loan).forEach { it.loanId shouldBe loan.meta.id }
                f
                    .storedOccurrences()
                    .filter { it.ruleId == rule.meta.id }
                    .map { it.state }
                    .toSet() shouldBe
                    setOf(OccurrenceState.CREATED)
            }

            test("confirming a waiting date after the loan was closed links the EMI") {
                val f = RecurringFixture.ready()
                val (loan, rule) = f.emiLoan(RuleMode.CONFIRM)
                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe PENDING_THREE
                f.loanSchedules.close(loan.meta.id, TODAY)

                f.catchUp.confirm(rule.meta.id, DUE[1], ConfirmAdjust(), TODAY, KOLKATA)

                val emi = f.emisOf(loan).single()
                emi.loanId shouldBe loan.meta.id
                emi.state shouldBe TxnState.VERIFIED
            }
        }

        context("a rule that is not an EMI rule") {
            test("creates unlinked transactions and writes no loan_id audit entry") {
                val f = RecurringFixture.ready()
                f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 9, 8))))

                f.catchUp.catchUp(TODAY, KOLKATA).created shouldBe 3

                val all = f.kit.transactionRepository.all()
                all shouldHaveSize 3
                all.forEach { it.loanId shouldBe null }
                f.trail
                    .filter { it.entityType == "ledger_transaction" }
                    .map { it.action }
                    .toSet() shouldBe
                    setOf(AuditAction.CREATE)
            }
        }
    })

/** The three due dates of [emiLoan] by [TODAY]. */
private val DUE: List<LocalDate> = listOf(day(2026, 9, 8), day(2026, 10, 8), day(2026, 11, 8))
