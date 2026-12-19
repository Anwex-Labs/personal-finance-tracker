package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.loan.LoanProgress
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.CatchUpResult
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.day
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

private val APR_10: LocalDate = day(2026, 4, 10)

private suspend fun seeded(): RecurringFixture = RecurringFixture.ready().also { it.seedCategories() }

/** A loan with no schedule, made through the real loan service. */
private suspend fun RecurringFixture.unscheduled(
    first: LocalDate,
    tenure: Int?,
    before: Int = 0,
): Loan = aLoan(aLoanDraft(firstEmiDate = first, tenureMonths = tenure, emisBeforeTracking = before))

/** An expense of the loan's EMI amount paid on [on] (not linked to anything yet). */
private suspend fun RecurringFixture.expenseOn(
    loan: Loan,
    on: LocalDate,
): LedgerTransaction =
    kit.transactions
        .create(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                amount = loan.emiAmount,
                occurredAt = on.atTime(6, 30).toInstant(ZoneOffset.UTC),
                accountId = account.meta.id,
                lines = listOf(LineDraft(amount = loan.emiAmount, categoryId = null)),
            ),
        ).transaction

/** An expense paid on [on] and linked to [loan] as one of its EMIs (what the user does by hand). */
private suspend fun RecurringFixture.linkedEmi(
    loan: Loan,
    on: LocalDate,
): LedgerTransaction = kit.loanLinks.linkEmi(expenseOn(loan, on).meta.id, loan.meta.id)

/** [count] EMIs linked to [loan], one a month from its first EMI date (as if each was paid on its day). */
private suspend fun RecurringFixture.linkedEmis(
    loan: Loan,
    count: Int,
): List<LedgerTransaction> = (0 until count).map { linkedEmi(loan, loan.firstEmiDate.plusMonths(it.toLong())) }

private fun RecurringFixture.emisOf(loan: Loan): List<LedgerTransaction> =
    kit.transactionRepository.all().filter { it.loanId == loan.meta.id }

private fun RecurringFixture.paidCount(loan: Loan): Int = LoanProgress.of(loan, emisOf(loan)).paidCount

/**
 * `LoanScheduleService.addSchedule` starts the EMI rule after the EMIs a loan already has (plan F5a forward note,
 * owner decision 2026-12-18): the start is the first schedule date not yet matched by an EMI, **counted** (EMIs paid
 * before tracking plus the live EMIs linked to the loan), and the count is the tenure less that. Real ledger and
 * recurring services over the in-memory kit; claims are on stored rows, catch-up results and progress.
 */
class LoanScheduleLinkedEmisTest :
    FunSpec({
        context("the schedule starts after the EMIs the loan already has") {
            test("12 months from 5 Jan, three manual EMIs: starts 5 Apr, 9 left; catch-up leaves Jan-Mar alone") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                val manual = f.linkedEmis(loan, 3)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), APR_10)

                rule.startDate shouldBe day(2026, 4, 5)
                rule.maxCount shouldBe 9
                rule.anchorDay shouldBe null
                f.catchUp.catchUp(APR_10, KOLKATA) shouldBe CatchUpResult(1, 0, 0, 0)
                val after = f.emisOf(loan)
                after.size shouldBe 4
                manual.forEach { m -> after.first { it.meta.id == m.meta.id } shouldBe m }
                f.paidCount(loan) shouldBe 4
            }

            test("catch-up to the end makes 12 of 12, never 15, and then nothing more") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), APR_10)

                f.catchUp.catchUp(day(2027, 1, 10), KOLKATA) shouldBe CatchUpResult(9, 0, 0, 0)

                f.paidCount(loan) shouldBe 12
                LoanProgress.of(loan, f.emisOf(loan)).allPaid shouldBe true
                f.catchUp.catchUp(day(2028, 1, 10), KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)
                f.paidCount(loan) shouldBe 12
            }

            test("with a confirm-mode schedule the waiting EMIs are the unpaid ones only") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.CONFIRM), day(2026, 6, 10))

                f.catchUp.catchUp(day(2026, 6, 10), KOLKATA) shouldBe CatchUpResult(0, 3, 0, 0)
            }

            test("36 paid before tracking and 2 linked: the 39th EMI is next, 202 left") {
                val f = seeded()
                val loan = f.unscheduled(day(2023, 1, 5), tenure = 240, before = 36)
                f.linkedEmis(loan, 2).size shouldBe 2

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), RecurringFixture.TODAY)

                rule.startDate shouldBe day(2026, 3, 5)
                rule.maxCount shouldBe 202
            }

            test("an EMI paid early or late does not move the next date: the count decides, not the latest date") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                // January's paid on the 1st (early), February's on the 4th, March's late on 8 Apr (after April's day).
                f.linkedEmi(loan, day(2026, 1, 1))
                f.linkedEmi(loan, day(2026, 2, 4))
                f.linkedEmi(loan, day(2026, 4, 8))

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), day(2026, 4, 9))

                rule.startDate shouldBe day(2026, 4, 5)
                rule.maxCount shouldBe 9
            }

            test("a deleted EMI is not counted") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                val emis = f.linkedEmis(loan, 3)
                f.kit.transactions.delete(emis.last().meta.id)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                rule.startDate shouldBe day(2026, 3, 5)
                rule.maxCount shouldBe 10
            }

            test("a purchase converted into the loan is not an EMI and is not counted") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                val purchase = f.expenseOn(loan, day(2026, 1, 20))
                f.kit.loanLinks.markConverted(purchase.meta.id, loan.meta.id)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 12
            }

            test("another loan's EMIs are not counted") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                val other = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(other, 3)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 12
            }

            test("no linked EMIs: the rule is exactly what it was (start after the EMIs paid before tracking)") {
                val f = seeded()
                val loan = f.unscheduled(day(2023, 1, 5), tenure = 240, before = 36)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), RecurringFixture.TODAY)

                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 204
                rule.anchorDay shouldBe null
            }

            test("no tenure: the count stays unlimited and the start still moves past the linked EMIs") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = null)
                f.linkedEmis(loan, 3)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                rule.startDate shouldBe day(2026, 4, 5)
                rule.maxCount shouldBe null
            }
        }

        context("a month-end EMI day") {
            test("31 Oct 2025 with 2 before and 2 linked: starts 28 Feb on the 31st, the same rule as 4 before") {
                val f = seeded()
                val loan = f.unscheduled(day(2025, 10, 31), tenure = 24, before = 2)
                f.linkedEmis(loan, 2)
                val control = f.unscheduled(day(2025, 10, 31), tenure = 24, before = 4)

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), day(2026, 5, 1))
                val same = f.loanSchedules.addSchedule(control.meta.id, f.aSchedule(RuleMode.AUTO), day(2026, 5, 1))

                rule.startDate shouldBe day(2026, 2, 28)
                rule.anchorDay shouldBe 31
                rule.maxCount shouldBe 20
                rule.copy(meta = same.meta, loanId = same.loanId, name = same.name) shouldBe same
            }

            test("its catch-up falls on 28 Feb, 31 Mar and 30 Apr, the loan's own days") {
                val f = seeded()
                val loan = f.unscheduled(day(2025, 10, 31), tenure = 24)
                f.linkedEmis(loan, 4)
                f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), day(2026, 5, 1))

                f.catchUp.catchUp(day(2026, 5, 1), KOLKATA) shouldBe CatchUpResult(3, 0, 0, 0)

                f.emisOf(loan).size shouldBe 7
            }
        }

        context("the start is not too old") {
            test("the limit applies to the new start: a start refused with no EMIs is accepted with enough linked") {
                val f = seeded()
                val today = day(2026, 12, 10)
                val bare = f.unscheduled(day(2025, 1, 5), tenure = 24)
                val enough = f.unscheduled(day(2025, 1, 5), tenure = 24)
                f.linkedEmis(enough, 12)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(bare.meta.id, f.aSchedule(), today)
                }
                val rule = f.loanSchedules.addSchedule(enough.meta.id, f.aSchedule(), today)

                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 12
            }

            test("a start that is still more than 366 days back stays refused, and nothing is written") {
                val f = seeded()
                val loan = f.unscheduled(day(2025, 1, 5), tenure = 24)
                f.linkedEmis(loan, 2)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), day(2026, 12, 10))
                }
            }
        }

        context("nothing left to schedule") {
            test("EMIs paid equal to the tenure is refused (the detail does not offer it)") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 3)
                f.linkedEmis(loan, 3)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)
                }
            }

            test("more linked than the tenure (15 of 12) is refused too") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 13)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), day(2027, 1, 10))
                }
            }

            test("paid before tracking plus linked counts: 1 + 2 of 3 is refused, 1 + 1 leaves one") {
                val f = seeded()
                val full = f.unscheduled(day(2026, 10, 5), tenure = 3, before = 1)
                val one = f.unscheduled(day(2026, 10, 5), tenure = 3, before = 1)
                f.linkedEmis(full, 2)
                f.linkedEmis(one, 1)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(full.meta.id, f.aSchedule(), RecurringFixture.TODAY)
                }
                val rule = f.loanSchedules.addSchedule(one.meta.id, f.aSchedule(), RecurringFixture.TODAY)

                rule.startDate shouldBe day(2026, 12, 5)
                rule.maxCount shouldBe 1
            }
        }

        context("the other refusals stand with linked EMIs") {
            test("a closed loan is an invalid range") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                f.loanSchedules.close(loan.meta.id, APR_10)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)
                }
            }

            test("a loan with a live schedule is an invalid range, not a second rule") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(RuleMode.AUTO), APR_10)
                }
            }

            test("a deleted loan is not found") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                f.loanSchedules.delete(loan.meta.id)

                f.shouldRefuseAll<LedgerError.NotFound> {
                    f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)
                }
            }

            test("an unknown loan is not found") {
                val f = seeded()

                f.shouldRefuseAll<LedgerError.NotFound> {
                    f.loanSchedules.addSchedule(LoanId("ghost"), f.aSchedule(), APR_10)
                }
            }
        }

        context("the preview") {
            test("emiRecurrence is the schedule addSchedule writes, so the form's dates are the catch-up's") {
                val f = seeded()
                val loan = f.unscheduled(day(2026, 1, 5), tenure = 12)
                f.linkedEmis(loan, 3)
                val expected = emiRecurrence(loan.firstEmiDate, loan.tenureMonths, f.paidCount(loan))

                val rule = f.loanSchedules.addSchedule(loan.meta.id, f.aSchedule(), APR_10)

                rule.schedule shouldBe expected
                OccurrenceEngine.dueDates(expected, expected.start, APR_10) shouldBe listOf(day(2026, 4, 5))
            }
        }

        context("a new loan's schedule is unchanged") {
            test("create writes the rule from the EMIs paid before tracking, with no linked EMIs asked") {
                val f = seeded()

                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, RecurringFixture.TODAY)

                val rule = f.rulesOf(loan.meta.id).single()
                rule.startDate shouldBe day(2026, 1, 5)
                rule.maxCount shouldBe 204
            }
        }

        context("editing a loan whose schedule started after linked EMIs") {
            suspend fun RecurringFixture.scheduledAfterThree(): Pair<Loan, RecurringRule> {
                val loan = unscheduled(day(2026, 1, 5), tenure = 12)
                linkedEmis(loan, 3)
                return loan to loanSchedules.addSchedule(loan.meta.id, aSchedule(), APR_10)
            }

            fun LoanEdit.withTenure(tenure: Int?) = copy(tenureMonths = tenure)

            fun editOf(loan: Loan) =
                LoanEdit(
                    lender = loan.lender,
                    name = loan.name,
                    accountFragment = loan.accountFragment,
                    emiAmount = loan.emiAmount,
                    tenureMonths = loan.tenureMonths,
                    principal = loan.principal,
                    interestRateBps = loan.interestRateBps,
                )

            test("a longer tenure keeps the count after the EMIs already there: 14 months leaves 11") {
                val f = seeded()
                val (loan, rule) = f.scheduledAfterThree()

                f.loanSchedules.edit(loan.meta.id, editOf(loan).withTenure(14), null)

                f.rulesOf(loan.meta.id).single().maxCount shouldBe 11
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("max_count" to FieldChange("9", "11")),
                )
            }

            test("an edit that leaves the tenure alone writes no count change") {
                val f = seeded()
                val (loan, _) = f.scheduledAfterThree()

                f.shouldWriteNothing { f.loanSchedules.edit(loan.meta.id, editOf(loan), null) }
            }

            test("a tenure at or below the EMIs the schedule starts after is refused and nothing is written") {
                val f = seeded()
                val (loan, _) = f.scheduledAfterThree()

                f.shouldRefuseAll<LedgerError.InvalidRange> {
                    f.loanSchedules.edit(loan.meta.id, editOf(loan).withTenure(3), null)
                }
                f.loanSchedules.edit(loan.meta.id, editOf(loan).withTenure(4), null)
                f.rulesOf(loan.meta.id).single().maxCount shouldBe 1
            }

            test("no tenure leaves the rule without a count") {
                val f = seeded()
                val (loan, _) = f.scheduledAfterThree()

                f.loanSchedules.edit(loan.meta.id, editOf(loan).withTenure(null), null)

                f.rulesOf(loan.meta.id).single().maxCount shouldBe null
            }
        }
    })
