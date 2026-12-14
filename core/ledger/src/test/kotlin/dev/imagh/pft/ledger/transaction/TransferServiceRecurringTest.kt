package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * `TransferService.createRecurring` (slice E ED7): the entry point `:core:recurring` uses to write a generated
 * transfer under a group id it derived, the legs getting ED6 ids, with the same checks as `create`.
 */
class TransferServiceRecurringTest :
    FunSpec({
        /** A started fixture, HDFC as the source and a second bank account as the target. */
        suspend fun started(): Triple<TransactionFixture, Account, Account> {
            val f = TransactionFixture().start()
            return Triple(f, f.account, f.newAccount("SBI"))
        }

        context("createRecurring") {
            test("unconfirmed: two legs with the ED6 leg ids, the given group, UNVERIFIED and RECURRING") {
                val (f, a, b) = started()
                val before = f.trail.size

                val made = f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)

                made.groupId shouldBe GROUP
                made.out.transaction.meta.id.value shouldBe OUT_LEG
                made.into.transaction.meta.id.value shouldBe IN_LEG
                made.out.transaction.meta.id.value shouldBe NameBasedId.of("recurring-transfer-leg", GROUP, "OUT")
                made.into.transaction.meta.id.value shouldBe NameBasedId.of("recurring-transfer-leg", GROUP, "IN")
                made.out.transaction.direction shouldBe Direction.OUT
                made.out.transaction.accountId shouldBe a.meta.id
                made.into.transaction.direction shouldBe Direction.IN
                made.into.transaction.accountId shouldBe b.meta.id
                listOf(made.out, made.into).forEach { leg ->
                    leg.transaction.transferGroupId shouldBe GROUP
                    leg.transaction.type shouldBe TransactionType.TRANSFER
                    leg.transaction.state shouldBe TxnState.UNVERIFIED
                    leg.transaction.source shouldBe TxnSource.RECURRING
                    leg.lines.single().categoryId shouldBe null
                }
                made.out.lines
                    .single()
                    .meta.id.value shouldBe NameBasedId.of("transaction-line", OUT_LEG, "1")
                made.into.lines
                    .single()
                    .meta.id.value shouldBe NameBasedId.of("transaction-line", IN_LEG, "1")
                f.storedTransactions() shouldContainExactlyInAnyOrder
                    listOf(made.out.transaction, made.into.transaction)
                f.storedLines() shouldContainExactlyInAnyOrder made.out.lines + made.into.lines
                val written = f.trail.drop(before)
                written shouldHaveSize 4
                written.map { it.action }.toSet() shouldBe setOf(AuditAction.CREATE)
                written.map { it.source }.toSet() shouldBe setOf(AuditSource.RECURRING)
                written.map { it.userId }.toSet() shouldBe setOf(f.me.user.id)
                written.map { it.deviceId }.toSet() shouldBe setOf(f.me.device.id)
            }

            test("confirmed: VERIFIED, and all four CREATE entries are audited as MANUAL") {
                val (f, a, b) = started()
                val before = f.trail.size

                val made = f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = true)

                listOf(made.out, made.into).forEach {
                    it.transaction.state shouldBe TxnState.VERIFIED
                    it.transaction.source shouldBe TxnSource.RECURRING
                    f.trail.shouldHaveAudited(
                        "ledger_transaction",
                        it.transaction.meta.id.value,
                        AuditAction.CREATE,
                        source = AuditSource.MANUAL,
                    )
                    f.trail.shouldHaveAudited(
                        "transaction_line",
                        it.lines
                            .single()
                            .meta.id.value,
                        AuditAction.CREATE,
                        source = AuditSource.MANUAL,
                    )
                }
                f.trail
                    .drop(before)
                    .map { it.source }
                    .toSet() shouldBe setOf(AuditSource.MANUAL)
            }

            test("the stored transfer is read back whole and can be deleted as one, like a manual one") {
                val (f, a, b) = started()
                val made = f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)

                f.transfers.get(GROUP) shouldBe made
                f.service.delete(made.out.transaction.meta.id)

                f.transfers.get(GROUP) shouldBe null
            }

            test("an archived account, on either side, is refused, with no row and no audit entry") {
                val (f, a, b) = started()
                f.kit.accounts.archive(b.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)
                }
                f.shouldRefuse<LedgerError.Archived> {
                    f.transfers.createRecurring(GROUP, f.transferDraft(b.meta.id, a.meta.id), confirmed = true)
                }
            }

            test("an archived tag is refused, with no row and no audit entry") {
                val (f, a, b) = started()
                f.kit.tags.archive(f.travel.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.transfers.createRecurring(
                        GROUP,
                        f.transferDraft(a.meta.id, b.meta.id, tagIds = setOf(f.travel.meta.id)),
                        confirmed = false,
                    )
                }
            }

            test("a blank group id is refused, with no row and no audit entry") {
                val (f, a, b) = started()

                f.shouldRefuse<IllegalArgumentException> {
                    f.transfers.createRecurring(" ", f.transferDraft(a.meta.id, b.meta.id), confirmed = false)
                }
            }

            test("the same account on both sides is refused, with no row and no audit entry") {
                val (f, a, _) = started()

                f.shouldRefuse<LedgerError.SameAccount> {
                    f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, a.meta.id), confirmed = false)
                }
            }

            test("a failure on the second leg's line leaves neither leg, no line and no audit entry") {
                val (f, a, b) = started()
                val failing =
                    f.transfersOver(
                        f.kit.transactionRepository,
                        FailingLines(f.kit.transactionLineRepository, failOnInsert = 2),
                    )

                f.shouldRefuse<IllegalStateException> {
                    failing.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)
                }

                f.storedTransactions() shouldBe emptyList()
                f.storedLines() shouldBe emptyList()
                // One retry on healthy stores succeeds with the same ids and no duplicate.
                val retried =
                    f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)
                retried.out.transaction.meta.id.value shouldBe OUT_LEG
                f.storedTransactions() shouldHaveSize 2
                f.storedLines() shouldHaveSize 2
            }

            test("a failure on the second leg itself leaves neither leg and no audit entry") {
                val (f, a, b) = started()
                val failing =
                    f.transfersOver(
                        FailingTransactions(f.kit.transactionRepository, failOnInsert = 2),
                        f.kit.transactionLineRepository,
                    )

                f.shouldRefuse<IllegalStateException> {
                    failing.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = true)
                }

                f.storedTransactions() shouldBe emptyList()
                f.storedLines() shouldBe emptyList()
            }

            test("a second call with the same group fails and writes nothing; the first transfer is untouched") {
                val (f, a, b) = started()
                val first = f.transfers.createRecurring(GROUP, f.transferDraft(a.meta.id, b.meta.id), confirmed = false)

                f.shouldRefuse<IllegalStateException> {
                    val bigger = f.transferDraft(a.meta.id, b.meta.id, amount = 70_000)
                    f.transfers.createRecurring(GROUP, bigger, confirmed = true)
                }

                f.storedTransactions() shouldContainExactlyInAnyOrder
                    listOf(first.out.transaction, first.into.transaction)
                f.storedLines() shouldContainExactlyInAnyOrder first.out.lines + first.into.lines
            }

            test("create is unchanged: a manual transfer has random leg ids, MANUAL, VERIFIED and MANUAL audit") {
                val (f, a, b) = started()
                val before = f.trail.size

                val made = f.transfers.create(f.transferDraft(a.meta.id, b.meta.id))

                made.out.transaction.meta.id.value shouldNotBe OUT_LEG
                listOf(made.out, made.into).forEach {
                    it.transaction.source shouldBe TxnSource.MANUAL
                    it.transaction.state shouldBe TxnState.VERIFIED
                }
                f.trail
                    .drop(before)
                    .map { it.source }
                    .toSet() shouldBe setOf(AuditSource.MANUAL)
            }
        }
    }) {
    private companion object {
        /** `NameBasedId.of("recurring-transfer", "rule-1", "2026-12-01")`, computed outside the app. */
        const val GROUP = "fbb44ff0-c08f-5adb-9391-0f55b3e131bd"

        /** `NameBasedId.of("recurring-transfer-leg", GROUP, "OUT")`, computed outside the app. */
        const val OUT_LEG = "5e105d08-d272-57b1-af94-7b133fedc46f"

        /** `NameBasedId.of("recurring-transfer-leg", GROUP, "IN")`, computed outside the app. */
        const val IN_LEG = "ad166ca0-fc66-5860-a5e7-3a8fc9c29028"
    }
}
