package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

/**
 * `TransactionService.createRecurring` (slice E ED7): the entry point `:core:recurring` uses to write a
 * generated expense or income, under an id the caller derived, with the same checks as `create`.
 */
class TransactionServiceRecurringTest :
    FunSpec({
        /** A started fixture and the id a rule's occurrence on 2026-12-01 would have (computed outside the app). */
        suspend fun started() = TransactionFixture().start()

        val id = TransactionId(RECURRING_TXN_ID)

        context("createRecurring") {
            test("unconfirmed: stored under the given id, RECURRING and UNVERIFIED, audited as RECURRING") {
                val f = started()

                val saved = f.service.createRecurring(id, f.draft(tagIds = setOf(f.travel.meta.id)), confirmed = false)

                val txn = saved.transaction
                val line = saved.lines.single()
                txn.meta.id shouldBe id
                f.storedTransactions() shouldBe listOf(txn)
                f.storedLines() shouldBe listOf(line)
                txn.source shouldBe TxnSource.RECURRING
                txn.state shouldBe TxnState.UNVERIFIED
                txn.type shouldBe TransactionType.EXPENSE
                txn.direction shouldBe Direction.OUT
                txn.amount shouldBe Paise(50_000)
                txn.sourceMessageId shouldBe null
                txn.transferGroupId shouldBe null
                txn.budgetIds shouldBe emptySet()
                line.meta.id.value shouldBe RECURRING_LINE_1_ID
                line.meta.id.value shouldBe NameBasedId.of("transaction-line", RECURRING_TXN_ID, "1")
                line.transactionId shouldBe id
                line.categoryId shouldBe f.food.meta.id
                line.tagIds shouldBe setOf(f.travel.meta.id)
                val written = f.trail.filter { it.entityType in setOf("ledger_transaction", "transaction_line") }
                written shouldHaveSize 2
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.RECURRING,
                )
                f.trail.shouldHaveAudited(
                    "transaction_line",
                    line.meta.id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.RECURRING,
                )
            }

            test("confirmed: VERIFIED, transaction and line audited as MANUAL, the source stays RECURRING") {
                val f = started()

                val saved = f.service.createRecurring(id, f.draft(), confirmed = true)

                saved.transaction.state shouldBe TxnState.VERIFIED
                saved.transaction.source shouldBe TxnSource.RECURRING
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.MANUAL,
                )
                f.trail.shouldHaveAudited(
                    "transaction_line",
                    saved.lines
                        .single()
                        .meta.id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.MANUAL,
                )
            }

            test("an income is written IN against an income category") {
                val f = started()

                val saved =
                    f.service.createRecurring(
                        id,
                        f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id),
                        confirmed = false,
                    )

                saved.transaction.type shouldBe TransactionType.INCOME
                saved.transaction.direction shouldBe Direction.IN
                saved.transaction.source shouldBe TxnSource.RECURRING
            }

            test("an archived account is refused, with no row and no audit entry") {
                val f = started()
                f.kit.accounts.archive(f.account.meta.id)

                f.shouldRefuse<LedgerError.Archived> { f.service.createRecurring(id, f.draft(), confirmed = false) }
            }

            test("an archived category is refused, with no row and no audit entry") {
                val f = started()
                f.kit.categories.archive(f.food.meta.id)

                f.shouldRefuse<LedgerError.Archived> { f.service.createRecurring(id, f.draft(), confirmed = true) }
            }

            test("an archived tag is refused, with no row and no audit entry") {
                val f = started()
                f.kit.tags.archive(f.travel.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.service.createRecurring(id, f.draft(tagIds = setOf(f.travel.meta.id)), confirmed = false)
                }
            }

            test("a missing tag is refused, with no row and no audit entry") {
                val f = started()

                f.shouldRefuse<LedgerError.NotFound> {
                    f.service.createRecurring(id, f.draft(tagIds = setOf(TagId("missing"))), confirmed = false)
                }
            }

            test("a category of the wrong kind is refused after the transaction row was written, leaving nothing") {
                val f = started()

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.createRecurring(id, f.draft(categoryId = f.salary.meta.id), confirmed = false)
                }
                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.createRecurring(
                        id,
                        f.draft(type = TransactionType.INCOME, categoryId = f.food.meta.id),
                        confirmed = true,
                    )
                }
            }

            test("lines that do not add up to the amount are refused, with no row and no audit entry") {
                val f = started()

                f.shouldRefuse<LedgerError.BreakdownMismatch> {
                    f.service.createRecurring(id, f.draft(amount = 50_000, lineAmount = 40_000), confirmed = false)
                }
            }

            test("a transfer draft is refused as IsTransfer, with no row and no audit entry") {
                val f = started()

                f.shouldRefuse<LedgerError.IsTransfer> {
                    f.service.createRecurring(id, f.draft(type = TransactionType.TRANSFER), confirmed = false)
                }
            }

            test("a second call with the same id fails and writes nothing; the first row is untouched") {
                val f = started()
                val first = f.service.createRecurring(id, f.draft(), confirmed = false)
                val other = f.kit.accounts.create(AccountDraft("Cash", f.account.type, Paise(0)))

                f.shouldRefuse<IllegalStateException> {
                    f.service.createRecurring(id, f.draft(accountId = other.meta.id, amount = 99_000), confirmed = true)
                }

                f.storedTransactions() shouldBe listOf(first.transaction)
                f.storedLines() shouldBe first.lines
            }

            test("budgets are never assigned: a non-null set is refused as NotAssignable, an empty one too") {
                val f = started()
                val budget = f.budget("budget-1")

                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.createRecurring(id, f.draft(budgetIds = setOf(budget)), confirmed = false)
                }
                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.createRecurring(id, f.draft(budgetIds = emptySet()), confirmed = true)
                }
            }

            test("create is unchanged: a manual entry is MANUAL, VERIFIED and audited as MANUAL") {
                val f = started()

                val saved = f.service.create(f.draft())

                saved.transaction.source shouldBe TxnSource.MANUAL
                saved.transaction.state shouldBe TxnState.VERIFIED
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    saved.transaction.meta.id.value,
                    AuditAction.CREATE,
                    source = AuditSource.MANUAL,
                )
                f.trail.shouldHaveAudited(
                    "transaction_line",
                    saved.lines
                        .single()
                        .meta.id.value,
                    AuditAction.CREATE,
                    source = AuditSource.MANUAL,
                )
            }

            test("a deleted category is refused, with no row and no audit entry") {
                val f = started()
                val dining = f.kit.categories.create(null, f.food.kind, CategoryDraft("Dining", f.food.colour))
                f.kit.categories.delete(dining.meta.id)

                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.createRecurring(id, f.draft(categoryId = dining.meta.id), confirmed = false)
                }
            }
        }
    }) {
    private companion object {
        /** `NameBasedId.of("recurring-transaction", "rule-1", "2026-12-01")`, computed outside the app. */
        const val RECURRING_TXN_ID = "3cbd83b8-43eb-5e99-8330-ae934035571b"

        /** `NameBasedId.of("transaction-line", RECURRING_TXN_ID, "1")`, computed outside the app. */
        const val RECURRING_LINE_1_ID = "a8f9318f-8ba8-5b51-addf-17629d502ab7"
    }
}
