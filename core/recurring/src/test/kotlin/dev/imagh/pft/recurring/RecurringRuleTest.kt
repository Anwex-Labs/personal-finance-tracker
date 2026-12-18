package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The rule model: its audit fields and the agreement of its stored parts (plan ED4). */
class RecurringRuleTest :
    FunSpec({
        context("audit fields") {
            test("a transfer audits every column, tag ids sorted by text and joined with commas") {
                val rule =
                    aRule(
                        type = TransactionType.TRANSFER,
                        toAccountId = "a2",
                        categoryId = null,
                        tagIds = setOf("t2", "t10", "t1"),
                        frequency = Frequency.WEEKLY,
                        repeatEvery = 2,
                        maxCount = 12,
                        mode = RuleMode.AUTO,
                    )

                rule.shouldHaveCompleteAuditFields()
                rule.auditFields() shouldBe
                    mapOf(
                        "name" to "Rent",
                        "kind" to "RECURRING",
                        "type" to "TRANSFER",
                        "amount" to "100000",
                        "account_id" to "a1",
                        "to_account_id" to "a2",
                        "category_id" to null,
                        "tag_ids" to "t1,t10,t2",
                        "frequency" to "WEEKLY",
                        "repeat_every" to "2",
                        "start_date" to "2026-11-01",
                        "end_date" to null,
                        "max_count" to "12",
                        "mode" to "AUTO",
                        "status" to "ACTIVE",
                        "status_since" to null,
                        "loan_id" to null,
                        "anchor_day" to null,
                    )
            }

            test("an EMI rule audits its loan id and its kind") {
                val rule = aRule(kind = RuleKind.EMI, loanId = "loan-7")

                rule.shouldHaveCompleteAuditFields()
                rule.auditFields()["loan_id"] shouldBe "loan-7"
                rule.auditFields()["kind"] shouldBe "EMI"
            }

            test("an anchored EMI rule audits its anchor day, as text") {
                val rule =
                    aRule(kind = RuleKind.EMI, loanId = "loan-7", startDate = day(2026, 2, 28), anchorDay = 31)

                rule.shouldHaveCompleteAuditFields()
                rule.auditFields()["anchor_day"] shouldBe "31"
                aRule().auditFields()["anchor_day"] shouldBe null
            }

            test("a paused rule with an end date audits its status and the date it began") {
                val rule =
                    aRule(
                        kind = RuleKind.SUBSCRIPTION,
                        endDate = day(2027, 3, 1),
                        status = RuleStatus.PAUSED,
                        statusSince = day(2026, 12, 5),
                    )

                rule.shouldHaveCompleteAuditFields()
                rule.auditFields()["kind"] shouldBe "SUBSCRIPTION"
                rule.auditFields()["end_date"] shouldBe "2027-03-01"
                rule.auditFields()["status"] shouldBe "PAUSED"
                rule.auditFields()["status_since"] shouldBe "2026-12-05"
                rule.auditFields()["tag_ids"] shouldBe null
            }
        }

        test("the schedule getter rebuilds the schedule from the stored parts") {
            val rule = aRule(frequency = Frequency.YEARLY, repeatEvery = 3, endDate = day(2040, 1, 1))

            rule.schedule shouldBe RecurrenceSchedule(Frequency.YEARLY, 3, day(2026, 11, 1), day(2040, 1, 1), null)
        }

        test("the schedule getter carries the anchor day") {
            val rule = aRule(startDate = day(2026, 2, 28), anchorDay = 31, maxCount = 5)

            rule.schedule shouldBe
                RecurrenceSchedule(Frequency.MONTHLY, 1, day(2026, 2, 28), null, 5, anchorDay = 31)
            aRule().schedule.anchorDay shouldBe null
        }

        test("applying an edit keeps the anchor day") {
            val rule = aRule(startDate = day(2026, 2, 28), anchorDay = 31, maxCount = 5)

            val edited = rule.applying(anEdit(rule, name = "Car EMI", amount = 2_000_00, maxCount = 9))

            edited.anchorDay shouldBe 31
            edited shouldBe rule.copy(name = "Car EMI", amount = Paise(2_000_00), maxCount = 9)
        }

        context("construction fails closed when the parts disagree") {
            test("an anchor day on a daily rule") {
                shouldThrow<LedgerError.InvalidRange> {
                    aRule(frequency = Frequency.DAILY, startDate = day(2026, 2, 28), anchorDay = 31)
                }
            }

            test("an anchor day on a rule whose start is not a month's last day") {
                shouldThrow<LedgerError.InvalidRange> { aRule(startDate = day(2026, 2, 27), anchorDay = 31) }
            }

            test("an anchor day that repeats the start's day") {
                shouldThrow<LedgerError.InvalidRange> { aRule(startDate = day(2026, 2, 28), anchorDay = 28) }
            }

            test("a transfer without a destination account") {
                shouldThrow<IllegalArgumentException> {
                    aRule(type = TransactionType.TRANSFER, toAccountId = null, categoryId = null)
                }
            }

            test("a transfer with a category") {
                shouldThrow<IllegalArgumentException> {
                    aRule(type = TransactionType.TRANSFER, toAccountId = "a2", categoryId = "c1")
                }
            }

            test("an expense with a destination account") {
                shouldThrow<IllegalArgumentException> { aRule(toAccountId = "a2") }
            }

            test("an income with a destination account") {
                shouldThrow<IllegalArgumentException> { aRule(type = TransactionType.INCOME, toAccountId = "a2") }
            }

            test("a subscription that is income") {
                shouldThrow<IllegalArgumentException> {
                    aRule(kind = RuleKind.SUBSCRIPTION, type = TransactionType.INCOME)
                }
            }

            test("a subscription that is a transfer") {
                shouldThrow<IllegalArgumentException> {
                    aRule(
                        kind = RuleKind.SUBSCRIPTION,
                        type = TransactionType.TRANSFER,
                        toAccountId = "a2",
                        categoryId = null,
                    )
                }
            }

            test("an EMI rule without a loan") {
                shouldThrow<IllegalArgumentException> { aRule(kind = RuleKind.EMI, loanId = null) }
            }

            test("a loan id on a rule that is not an EMI, whatever its kind") {
                shouldThrow<IllegalArgumentException> { aRule(kind = RuleKind.RECURRING, loanId = "loan-1") }
                shouldThrow<IllegalArgumentException> { aRule(kind = RuleKind.SUBSCRIPTION, loanId = "loan-1") }
            }

            test("an EMI that is income") {
                shouldThrow<IllegalArgumentException> {
                    aRule(kind = RuleKind.EMI, loanId = "loan-1", type = TransactionType.INCOME)
                }
            }

            test("an EMI that is a transfer") {
                shouldThrow<IllegalArgumentException> {
                    aRule(
                        kind = RuleKind.EMI,
                        loanId = "loan-1",
                        type = TransactionType.TRANSFER,
                        toAccountId = "a2",
                        categoryId = null,
                    )
                }
            }

            test("the EMI messages name no loan") {
                val error =
                    shouldThrow<IllegalArgumentException> { aRule(kind = RuleKind.RECURRING, loanId = "loan-private") }

                error.message!!.contains("loan-private") shouldBe false
            }

            test("a paused rule that does not say since when") {
                shouldThrow<IllegalArgumentException> { aRule(status = RuleStatus.PAUSED, statusSince = null) }
            }

            test("a cancelled rule that does not say since when") {
                shouldThrow<IllegalArgumentException> { aRule(status = RuleStatus.CANCELLED, statusSince = null) }
            }

            test("an active rule that says since when") {
                shouldThrow<IllegalArgumentException> {
                    aRule(status = RuleStatus.ACTIVE, statusSince = day(2026, 12, 1))
                }
            }

            test("a schedule that ends on a date and after a count") {
                shouldThrow<LedgerError.InvalidRange> { aRule(endDate = day(2027, 1, 1), maxCount = 3) }
            }

            test("a schedule with a step of zero") {
                shouldThrow<LedgerError.InvalidRange> { aRule(repeatEvery = 0) }
            }

            test("the error messages carry no content") {
                val error =
                    shouldThrow<IllegalArgumentException> { aRule(name = "Secret rent", toAccountId = "acct-private") }

                error.message!!.contains("Secret") shouldBe false
                error.message!!.contains("acct-private") shouldBe false
            }
        }

        test("a valid transfer, a valid subscription and paused and cancelled rules construct") {
            aRule(type = TransactionType.TRANSFER, toAccountId = "a2", categoryId = null).toAccountId shouldBe
                AccountId("a2")
            aRule(kind = RuleKind.SUBSCRIPTION).kind shouldBe RuleKind.SUBSCRIPTION
            aRule(kind = RuleKind.EMI, loanId = "loan-1").loanId shouldBe LoanId("loan-1")
            aRule().loanId shouldBe null
            aRule(status = RuleStatus.PAUSED, statusSince = day(2026, 12, 1)).status shouldBe RuleStatus.PAUSED
            aRule(status = RuleStatus.CANCELLED, statusSince = day(2026, 12, 1)).status shouldBe RuleStatus.CANCELLED
        }
    })
