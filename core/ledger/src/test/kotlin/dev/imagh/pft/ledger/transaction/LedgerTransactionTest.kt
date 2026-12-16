package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

/** The transaction's payment facts and their audit keys (slice C D2; IT §3.1). */
class LedgerTransactionTest :
    FunSpec({
        val at = Instant.parse("2026-11-18T10:15:30Z")

        fun populated() =
            LedgerTransaction(
                meta = EntityMeta(TransactionId("t-1"), at, at, UserId("u-1"), DeviceId("d-1")),
                type = TransactionType.TRANSFER,
                direction = Direction.IN,
                amount = Paise(12_345),
                occurredAt = Instant.parse("2026-11-17T08:00:00Z"),
                accountId = AccountId("a-1"),
                title = "Rent",
                description = "November",
                state = TxnState.UNVERIFIED,
                source = TxnSource.SMS,
                bankRef = "UTR123",
                sourceMessageId = "m-1",
                accountFragment = "1234",
                transferGroupId = "g-1",
                budgetIds = setOf(BudgetId("b-2"), BudgetId("b-10"), BudgetId("b-1")),
            )

        test("a fully populated transaction lists every persisted field in auditFields()") {
            populated().shouldHaveCompleteAuditFields()
        }

        test("audits each field under its column name, as text") {
            populated().auditFields() shouldBe
                mapOf(
                    "type" to "TRANSFER",
                    "direction" to "IN",
                    "amount" to "12345",
                    "occurred_at" to "2026-11-17T08:00:00Z",
                    "account_id" to "a-1",
                    "title" to "Rent",
                    "description" to "November",
                    "state" to "UNVERIFIED",
                    "source" to "SMS",
                    "bank_ref" to "UTR123",
                    "source_message_id" to "m-1",
                    "account_fragment" to "1234",
                    "transfer_group_id" to "g-1",
                    "budget_ids" to "b-1,b-10,b-2",
                    "loan_id" to null,
                    "neutralised_by_loan_id" to null,
                )
        }

        test("budget_ids is the ids sorted as text and joined with commas, whatever order the set holds") {
            val ascending = populated().copy(budgetIds = linkedSetOf(BudgetId("b-1"), BudgetId("b-2")))
            val descending = populated().copy(budgetIds = linkedSetOf(BudgetId("b-2"), BudgetId("b-1")))

            ascending.auditFields()["budget_ids"] shouldBe "b-1,b-2"
            descending.auditFields()["budget_ids"] shouldBe "b-1,b-2"
        }

        test("a transaction with no budgets audits budget_ids as null, like any unset field") {
            val none = populated().copy(budgetIds = emptySet())

            none.auditFields()["budget_ids"] shouldBe null
            none.shouldHaveCompleteAuditFields()
        }

        context("loan links (slice F, FD4)") {
            fun expense() = populated().copy(type = TransactionType.EXPENSE, direction = Direction.OUT)

            test("an expense that is an EMI audits loan_id and leaves neutralised_by_loan_id null") {
                val emi = expense().copy(loanId = LoanId("loan-7"))

                emi.shouldHaveCompleteAuditFields()
                emi.auditFields()["loan_id"] shouldBe "loan-7"
                emi.auditFields()["neutralised_by_loan_id"] shouldBe null
            }

            test("an expense converted into a loan audits neutralised_by_loan_id and leaves loan_id null") {
                val converted = expense().copy(neutralisedByLoanId = LoanId("loan-9"))

                converted.shouldHaveCompleteAuditFields()
                converted.auditFields()["neutralised_by_loan_id"] shouldBe "loan-9"
                converted.auditFields()["loan_id"] shouldBe null
            }

            test("no link is the default on a populated transaction") {
                populated().loanId shouldBe null
                populated().neutralisedByLoanId shouldBe null
            }

            test("both links on one transaction are refused, with a message that names no loan") {
                val error =
                    shouldThrow<IllegalArgumentException> {
                        expense().copy(loanId = LoanId("loan-secret-1"), neutralisedByLoanId = LoanId("loan-secret-2"))
                    }

                error.message!!.contains("loan-secret") shouldBe false
            }

            test("an EMI link on an income or a transfer leg is refused") {
                shouldThrow<IllegalArgumentException> {
                    populated().copy(type = TransactionType.INCOME, direction = Direction.IN, loanId = LoanId("loan-1"))
                }
                shouldThrow<IllegalArgumentException> { populated().copy(loanId = LoanId("loan-1")) }
            }

            test("a conversion link on an income or a transfer leg is refused") {
                shouldThrow<IllegalArgumentException> {
                    populated().copy(
                        type = TransactionType.INCOME,
                        direction = Direction.IN,
                        neutralisedByLoanId = LoanId("loan-1"),
                    )
                }
                shouldThrow<IllegalArgumentException> { populated().copy(neutralisedByLoanId = LoanId("loan-1")) }
            }
        }

        test("is audited as ledger_transaction under its id") {
            populated().auditType shouldBe "ledger_transaction"
            populated().auditId shouldBe "t-1"
        }
    })
