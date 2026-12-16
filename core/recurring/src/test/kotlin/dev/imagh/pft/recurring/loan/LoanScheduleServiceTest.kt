package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.day
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Instant

private suspend fun seeded(): RecurringFixture = RecurringFixture.ready().also { it.seedCategories() }

/** A live expense (or [type]) of [amount] in the fixture's account: a purchase a loan can be converted from. */
private suspend fun RecurringFixture.purchase(
    type: TransactionType = TransactionType.EXPENSE,
    amount: Long = 30_000_00,
): LedgerTransaction =
    kit.transactions
        .create(
            TransactionDraft(
                type = type,
                amount = Paise(amount),
                occurredAt = Instant.parse("2026-12-01T06:30:00Z"),
                accountId = account.meta.id,
                lines = listOf(LineDraft(amount = Paise(amount), categoryId = null)),
            ),
        ).transaction

private fun editOf(
    loan: Loan,
    emiAmount: Paise = loan.emiAmount,
    tenureMonths: Int? = loan.tenureMonths,
) = LoanEdit(
    lender = loan.lender,
    name = loan.name,
    accountFragment = loan.accountFragment,
    emiAmount = emiAmount,
    tenureMonths = tenureMonths,
    principal = loan.principal,
    interestRateBps = loan.interestRateBps,
)

/**
 * The app's one entry for creating, editing and reading a loan with its EMI schedule (slice F, plan FD11): the
 * loan and its rule are written together or not at all. Real ledger and recurring services over the in-memory kit
 * (whose runner rolls the outermost transaction back whole); every claim is on stored rows and audit entries, and
 * every refusal leaves **no row and no audit entry anywhere**.
 */
class LoanScheduleServiceTest :
    FunSpec({
        context("create") {
            test("a loan with a schedule writes the loan and its EMI rule, each audited") {
                val f = seeded()

                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(RuleMode.AUTO), null, TODAY)

                val rule = f.rulesOf(loan.meta.id).single()
                rule.kind shouldBe RuleKind.EMI
                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 204
                rule.mode shouldBe RuleMode.AUTO
                f.kit.loanRepository.all() shouldBe listOf(loan)
                f.trail.shouldHaveAudited("loan", loan.meta.id.value, AuditAction.CREATE, userId = f.me.user.id)
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                )
            }

            test("a loan with no schedule writes the loan only") {
                val f = seeded()

                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)

                f.kit.loanRepository.all() shouldBe listOf(loan)
                f.stored().shouldBeEmpty()
                f.loanSchedules.scheduleOf(loan.meta.id) shouldBe null
            }

            test("a rule that is refused leaves no loan and no audit entry: a first EMI too long ago") {
                val f = seeded()
                val draft = aLoanDraft(firstEmiDate = TODAY.minusDays(367), tenureMonths = 12, emisBeforeTracking = 0)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.create(
                        draft,
                        f.aSchedule(),
                        null,
                        TODAY,
                    )
                }
            }

            test("a rule that is refused leaves no loan and no audit entry: an archived account") {
                val f = seeded()
                f.kit.accounts.archive(f.other.meta.id)

                f.shouldRefuseAll<LedgerError.Archived> {
                    f.loanSchedules.create(aLoanDraft(), EmiSchedule(f.other.meta.id, RuleMode.AUTO), null, TODAY)
                }
            }

            test("with no Loan EMI category the call fails closed and leaves no loan") {
                val f = RecurringFixture.ready()

                f.shouldRefuseAll<IllegalStateException> {
                    f.loanSchedules.create(
                        aLoanDraft(),
                        f.aSchedule(),
                        null,
                        TODAY,
                    )
                }
            }

            test("a loan that is refused writes no rule either") {
                val f = seeded()

                f.shouldRefuseAll<LedgerError.BlankName> {
                    f.loanSchedules.create(aLoanDraft(lender = "  "), f.aSchedule(), null, TODAY)
                }
            }

            test("a converted purchase is marked in the same transaction") {
                val f = seeded()
                val purchase = f.purchase()

                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), purchase.meta.id, TODAY)

                f.kit.transactions
                    .get(purchase.meta.id)!!
                    .transaction.neutralisedByLoanId shouldBe loan.meta.id
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    purchase.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("neutralised_by_loan_id" to FieldChange(null, loan.meta.id.value)),
                )
                f.rulesOf(loan.meta.id) shouldHaveSize 1
            }

            test("a conversion that is refused leaves no loan and no rule: an income cannot be converted") {
                val f = seeded()
                val salary = f.purchase(TransactionType.INCOME)

                f.shouldRefuseAll<LedgerError.NotLinkable> {
                    f.loanSchedules.create(aLoanDraft(), f.aSchedule(), salary.meta.id, TODAY)
                }
            }

            test("a conversion that is refused leaves no loan and no rule: an unknown purchase") {
                val f = seeded()

                f.shouldRefuseAll<LedgerError.NotFound> {
                    f.loanSchedules.create(aLoanDraft(), f.aSchedule(), TransactionId("ghost"), TODAY)
                }
            }

            test("a purchase can be converted into a loan with no schedule") {
                val f = seeded()
                val purchase = f.purchase()

                val loan = f.loanSchedules.create(aLoanDraft(), null, purchase.meta.id, TODAY)

                f.kit.transactions
                    .get(purchase.meta.id)!!
                    .transaction.neutralisedByLoanId shouldBe loan.meta.id
                f.stored().shouldBeEmpty()
            }
        }

        context("addSchedule") {
            test("gives a loan with no schedule its EMI rule, audited") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), TODAY)

                f.rulesOf(loan.meta.id) shouldBe listOf(rule)
                rule.mode shouldBe RuleMode.AUTO
                f.loanSchedules.scheduleOf(loan.meta.id) shouldBe rule
                f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.CREATE)
            }

            test("a loan that already has a live schedule is an invalid range and nothing changes") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), TODAY)
                }
            }

            test("a closed loan cannot be given a schedule: reopen it first") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                f.loanSchedules.close(loan.meta.id, TODAY)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), TODAY)
                }
            }

            test("an unknown loan and a deleted loan are not found") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                f.loanSchedules.delete(loan.meta.id)

                f.shouldRefuseAll<LedgerError.NotFound> {
                    f.loanSchedules.addSchedule(
                        LoanId("ghost"),
                        f.aSchedule(),
                        TODAY,
                    )
                }
                f.shouldRefuseAll<LedgerError.NotFound> {
                    f.loanSchedules.addSchedule(
                        loan.meta.id,
                        f.aSchedule(),
                        TODAY,
                    )
                }
            }

            test("a refused schedule (archived account) writes nothing") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                f.kit.accounts.archive(f.other.meta.id)

                f.shouldRefuseAll<LedgerError.Archived> {
                    f.loanSchedules.addSchedule(loan.meta.id, EmiSchedule(f.other.meta.id, RuleMode.AUTO), TODAY)
                }
            }
        }

        context("edit") {
            test("changing the EMI amount and tenure updates the loan and its rule together") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val rule = f.rulesOf(loan.meta.id).single()

                val edited =
                    f.loanSchedules.edit(
                        loan.meta.id,
                        editOf(loan, Paise(50_000_00), tenureMonths = 120),
                        f.aSchedule(),
                    )

                edited.emiAmount shouldBe Paise(50_000_00)
                val synced = f.rulesOf(loan.meta.id).single()
                synced.amount shouldBe Paise(50_000_00)
                synced.maxCount shouldBe 84
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "amount" to FieldChange("4500000", "5000000"),
                            "max_count" to FieldChange("204", "84"),
                        ),
                )
            }

            test("a new account and mode go to the rule") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(RuleMode.CONFIRM), null, TODAY)

                f.loanSchedules.edit(loan.meta.id, editOf(loan), EmiSchedule(f.other.meta.id, RuleMode.AUTO))

                val rule = f.rulesOf(loan.meta.id).single()
                rule.accountId shouldBe f.other.meta.id
                rule.mode shouldBe RuleMode.AUTO
            }

            test("with no schedule given the rule still follows the loan and keeps its account and mode") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(RuleMode.AUTO), null, TODAY)

                f.loanSchedules.edit(loan.meta.id, editOf(loan, Paise(50_000_00)), null)

                val rule = f.rulesOf(loan.meta.id).single()
                rule.amount shouldBe Paise(50_000_00)
                rule.accountId shouldBe f.account.meta.id
                rule.mode shouldBe RuleMode.AUTO
            }

            test("a loan with no schedule is edited and no rule appears") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)

                val edited = f.loanSchedules.edit(loan.meta.id, editOf(loan, Paise(50_000_00)), f.aSchedule())

                edited.emiAmount shouldBe Paise(50_000_00)
                f.stored().shouldBeEmpty()
            }

            test("an edit that changes nothing writes nothing") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)

                f.shouldWriteNothing { f.loanSchedules.edit(loan.meta.id, editOf(loan), f.aSchedule()) }
            }

            test("a schedule that is refused rolls the loan edit back too") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                f.kit.accounts.archive(f.other.meta.id)

                f.shouldRefuseAll<LedgerError.Archived> {
                    f.loanSchedules.edit(
                        loan.meta.id,
                        editOf(loan, Paise(50_000_00)),
                        EmiSchedule(f.other.meta.id, RuleMode.AUTO),
                    )
                }
            }

            test("a refused loan edit writes nothing") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.edit(loan.meta.id, editOf(loan, tenureMonths = 36), f.aSchedule())
                }
            }
        }

        context("scheduleOf") {
            test("returns the loan's live rule, whatever its status, and not another loan's") {
                val f = seeded()
                val one = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val two = f.loanSchedules.create(aLoanDraft(lender = "SBI"), f.aSchedule(RuleMode.AUTO), null, TODAY)

                f.loanSchedules.scheduleOf(one.meta.id) shouldBe f.rulesOf(one.meta.id).single()
                f.loanSchedules.scheduleOf(two.meta.id) shouldBe f.rulesOf(two.meta.id).single()
                f.loanSchedules.close(one.meta.id, TODAY)
                f.loanSchedules.scheduleOf(one.meta.id)!!.status shouldBe RuleStatus.CANCELLED
            }

            test("picks the live rule when the loan also has a deleted one that sorts first") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val first = f.rulesOf(loan.meta.id).single()
                f.emiRules.delete(first)
                val second = f.emiRules.create(f.kit.loans.get(loan.meta.id)!!, f.aSchedule(RuleMode.AUTO), TODAY)

                f.loanSchedules.scheduleOf(loan.meta.id) shouldBe second
                f.loanSchedules.close(loan.meta.id, TODAY)
                f.rulesOf(loan.meta.id).map { it.status to it.meta.isDeleted }.toSet() shouldBe
                    setOf(RuleStatus.ACTIVE to true, RuleStatus.CANCELLED to false)
            }

            test("picks the live rule when the loan also has a deleted one that sorts after it") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val live = f.rulesOf(loan.meta.id).single()
                // Swap which rule is deleted, so the older (smaller id) rule is the live one. The store allows a
                // moment with two live rules, which the service never creates.
                f.emiRules.delete(live)
                val later = f.emiRules.create(f.kit.loans.get(loan.meta.id)!!, f.aSchedule(RuleMode.AUTO), TODAY)
                f.emiRules.restore(live)
                f.emiRules.delete(later)

                f.loanSchedules
                    .scheduleOf(loan.meta.id)!!
                    .meta.id shouldBe live.meta.id
                f.loanSchedules.close(loan.meta.id, TODAY)
                f.rulesOf(loan.meta.id).map { it.meta.id to it.status }.toSet() shouldBe
                    setOf(live.meta.id to RuleStatus.CANCELLED, later.meta.id to RuleStatus.ACTIVE)
            }

            test("is null for a loan with none, an unknown loan and a deleted one") {
                val f = seeded()
                val bare = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                val scheduled = f.loanSchedules.create(aLoanDraft(lender = "SBI"), f.aSchedule(), null, TODAY)
                f.loanSchedules.delete(scheduled.meta.id)

                f.loanSchedules.scheduleOf(bare.meta.id) shouldBe null
                f.loanSchedules.scheduleOf(LoanId("ghost")) shouldBe null
                f.loanSchedules.scheduleOf(scheduled.meta.id) shouldBe null
                f
                    .rulesOf(scheduled.meta.id)
                    .single()
                    .meta.isDeleted shouldBe true
            }
        }
    })
