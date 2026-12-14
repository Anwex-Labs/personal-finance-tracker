package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.fakes.FailingOccurrenceInserts
import dev.imagh.pft.recurring.fakes.StaleOccurrenceReads
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** The stored occurrences of [rule], by due date. */
private fun RecurringFixture.occurrencesOf(rule: RecurringRule) =
    storedOccurrences().filter { it.ruleId == rule.meta.id }.sortedBy { it.dueDate }

private suspend fun RecurringFixture.transactionOf(occurrence: Occurrence): TransactionWithLines =
    kit.transactions.get(occurrence.transactionId!!)!!

/** Catch-up: what it writes for each due date, and that it never writes twice or silently (plan ED8). */
class RecurringCatchUpTest :
    FunSpec({
        context("an automatic rule") {
            test("creates an unverified transaction per due date, at the start of its day, from the template") {
                val f = RecurringFixture.ready()
                val tag = f.newTag("Home")
                val rule =
                    f.create(
                        f.draft(
                            mode = RuleMode.AUTO,
                            tagIds = setOf(tag.meta.id.value),
                            schedule = f.monthly(day(2026, 9, 8)),
                        ),
                    )
                val before = f.trail.size

                val result = f.catchUp.catchUp(TODAY, KOLKATA)

                result shouldBe CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 0)
                val occurrences = f.occurrencesOf(rule)
                occurrences.map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 9, 8), day(2026, 10, 8), day(2026, 11, 8))
                occurrences.forEach { occurrence ->
                    occurrence.state shouldBe OccurrenceState.CREATED
                    occurrence.transactionId shouldBe RecurringIds.transaction(rule.meta.id, occurrence.dueDate)
                    val stored = f.transactionOf(occurrence)
                    stored.transaction.source shouldBe TxnSource.RECURRING
                    stored.transaction.state shouldBe TxnState.UNVERIFIED
                    stored.transaction.type shouldBe TransactionType.EXPENSE
                    stored.transaction.amount shouldBe rule.amount
                    stored.transaction.title shouldBe "Rent"
                    stored.transaction.accountId shouldBe rule.accountId
                    stored.transaction.occurredAt shouldBe occurrence.dueDate.atStartOfDay(KOLKATA).toInstant()
                    stored.lines.single().categoryId shouldBe rule.categoryId
                    stored.lines.single().tagIds shouldBe rule.tagIds
                }
                // 3 x (occurrence + transaction + one line), all by the engine.
                val written = f.trail.drop(before)
                written shouldHaveSize 9
                written.forEach {
                    it.source shouldBe AuditSource.RECURRING
                    it.action shouldBe AuditAction.CREATE
                    it.userId shouldBe f.me.user.id
                }
            }

            test("a second run creates nothing and audits nothing") {
                val f = RecurringFixture.ready()
                f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 9, 8))))
                f.catchUp.catchUp(TODAY, KOLKATA)
                val trail = f.trail.size
                val occurrences = f.storedOccurrences()
                val transactions = f.kit.transactionRepository.all()

                val again = f.catchUp.catchUp(TODAY, KOLKATA)

                again shouldBe CatchUpResult(0, 0, 0, 0)
                f.trail shouldHaveSize trail
                f.storedOccurrences() shouldBe occurrences
                f.kit.transactionRepository.all() shouldBe transactions
            }

            test("an income rule creates an income and a transfer rule creates both legs with the pinned ids") {
                val f = RecurringFixture.ready()
                val income =
                    f.create(
                        f.draft(
                            type = TransactionType.INCOME,
                            mode = RuleMode.AUTO,
                            schedule = f.monthly(day(2026, 11, 8)),
                        ),
                    )
                val transfer =
                    f.create(
                        f.draft(
                            type = TransactionType.TRANSFER,
                            toAccountId = f.other.meta.id.value,
                            mode = RuleMode.AUTO,
                            schedule = f.monthly(day(2026, 11, 8)),
                        ),
                    )

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(2, 0, 0, 0)

                val incomeTxn = f.transactionOf(f.occurrencesOf(income).single())
                incomeTxn.transaction.type shouldBe TransactionType.INCOME
                incomeTxn.transaction.direction shouldBe Direction.IN
                incomeTxn.lines.single().categoryId shouldBe income.categoryId
                val occurrence = f.occurrencesOf(transfer).single()
                val group = RecurringIds.transferGroup(transfer.meta.id, day(2026, 11, 8))
                val out = TransactionId(NameBasedId.of("recurring-transfer-leg", group, "OUT"))
                val into = TransactionId(NameBasedId.of("recurring-transfer-leg", group, "IN"))
                occurrence.state shouldBe OccurrenceState.CREATED
                occurrence.transactionId shouldBe out
                val legs =
                    f.kit.transactionRepository
                        .all()
                        .filter { it.transferGroupId == group }
                legs.map { it.meta.id } shouldContainExactly listOf(out, into)
                legs.forEach {
                    it.source shouldBe TxnSource.RECURRING
                    it.state shouldBe TxnState.UNVERIFIED
                    it.title shouldBe "Rent"
                    it.occurredAt shouldBe day(2026, 11, 8).atStartOfDay(KOLKATA).toInstant()
                }
                legs.first { it.meta.id == out }.accountId shouldBe f.account.meta.id
                legs.first { it.meta.id == into }.accountId shouldBe f.other.meta.id
            }

            test("a transaction the user deleted is not created again, and its occurrence stays created") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 11, 8))))
                f.catchUp.catchUp(TODAY, KOLKATA)
                val occurrence = f.occurrencesOf(rule).single()
                f.kit.transactions.delete(occurrence.transactionId!!)
                val trail = f.trail.size

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)

                f.occurrencesOf(rule).single() shouldBe occurrence
                f.occurrencesOf(rule).single().state shouldBe OccurrenceState.CREATED
                f.kit.transactions.get(occurrence.transactionId!!) shouldBe null
                f.trail shouldHaveSize trail
            }
        }

        context("an ask-first rule") {
            test("creates a pending occurrence per due date and no transaction") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.CONFIRM, schedule = f.monthly(day(2026, 9, 8))))
                val before = f.trail.size

                val result = f.catchUp.catchUp(TODAY, KOLKATA)

                result shouldBe CatchUpResult(created = 0, pending = 3, blocked = 0, failedRules = 0)
                f.occurrencesOf(rule).map { it.state to it.transactionId } shouldContainExactly
                    List(3) { OccurrenceState.PENDING to null }
                f.occurrencesOf(rule).map { it.meta.id } shouldContainExactly
                    listOf(day(2026, 9, 8), day(2026, 10, 8), day(2026, 11, 8))
                        .map { RecurringIds.occurrence(rule.meta.id, it) }
                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
                val written = f.trail.drop(before)
                written shouldHaveSize 3
                written.forEach {
                    it.entityType shouldBe "recurring_occurrence"
                    it.source shouldBe AuditSource.RECURRING
                }
            }

            test("a second run asks nothing again") {
                val f = RecurringFixture.ready()
                f.create(f.draft(schedule = f.monthly(day(2026, 9, 8))))
                f.catchUp.catchUp(TODAY, KOLKATA)
                val trail = f.trail.size
                val occurrences = f.storedOccurrences()

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)

                f.trail shouldHaveSize trail
                f.storedOccurrences() shouldBe occurrences
            }
        }

        context("never silent") {
            suspend fun RecurringFixture.autoRule() =
                create(draft(mode = RuleMode.AUTO, schedule = monthly(day(2026, 9, 8))))

            test("an automatic rule whose account was archived waits for the user, and no transaction is written") {
                val f = RecurringFixture.ready()
                val rule = f.autoRule()
                f.kit.accounts.archive(f.account.meta.id)
                val before = f.trail.size

                val result = f.catchUp.catchUp(TODAY, KOLKATA)

                result shouldBe CatchUpResult(created = 0, pending = 0, blocked = 3, failedRules = 0)
                f.occurrencesOf(rule).map { it.state } shouldContainExactly List(3) { OccurrenceState.PENDING }
                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
                f.kit.transactionLineRepository
                    .all()
                    .shouldBeEmpty()
                val written = f.trail.drop(before)
                written.map { it.entityType } shouldContainExactly List(3) { "recurring_occurrence" }
                written.forEach { it.source shouldBe AuditSource.RECURRING }
            }

            val unusable: List<Pair<String, suspend RecurringFixture.(TagId) -> Unit>> =
                listOf(
                    "an archived category" to { _ -> kit.categories.archive(expenseCategory.meta.id) },
                    "a deleted account" to { _ -> kit.accounts.delete(account.meta.id) },
                    "a deleted category" to { _ -> kit.categories.delete(expenseCategory.meta.id) },
                    "a deleted tag" to { tag -> kit.tags.delete(tag) },
                )
            unusable.forEach { (what, damage) ->
                test("a rule with $what waits for the user, whatever the date") {
                    val f = RecurringFixture.ready()
                    val tag = f.newTag("Home").meta.id
                    val rule =
                        f.create(
                            f.draft(
                                mode = RuleMode.AUTO,
                                tagIds = setOf(tag.value),
                                schedule = f.monthly(day(2026, 9, 8)),
                            ),
                        )
                    f.damage(tag)

                    f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 3, 0)

                    f.occurrencesOf(rule).map { it.state } shouldContainExactly List(3) { OccurrenceState.PENDING }
                    f.kit.transactionRepository
                        .all()
                        .shouldBeEmpty()
                }
            }

            test("an unexpected failure is counted, the failed date has no row, and another rule still completes") {
                val f = RecurringFixture.ready()
                val auto = f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 10, 8)))
                val failing = f.create(auto.copy(name = "Failing"))
                val fine = f.create(auto.copy(name = "Fine"))
                val broken =
                    f.catchUpWith(
                        FailingOccurrenceInserts(f.occurrenceRepository, failing.meta.id, day(2026, 11, 8)) {
                            IllegalStateException("boom")
                        },
                    )

                val result = broken.catchUp(TODAY, KOLKATA)

                // The failing rule's first date committed; the second rolled back whole, transaction included.
                result shouldBe CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 1)
                f.occurrencesOf(failing).map { it.dueDate } shouldContainExactly listOf(day(2026, 10, 8))
                f.kit.transactionRepository.all() shouldHaveSize 3
                f.kit.transactionRepository
                    .all()
                    .any { it.meta.id == RecurringIds.transaction(failing.meta.id, day(2026, 11, 8)) } shouldBe false
                f.occurrencesOf(fine).map { it.dueDate } shouldContainExactly listOf(day(2026, 10, 8), day(2026, 11, 8))

                // The next run, with the store working, fills the gap and nothing else.
                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(1, 0, 0, 0)
                f.occurrencesOf(failing).map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 10, 8), day(2026, 11, 8))
            }

            test("a ledger refusal that is not about a reference is a failed rule, not a blocked date") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 11, 8))))
                val broken =
                    f.catchUpWith(
                        FailingOccurrenceInserts(f.occurrenceRepository, rule.meta.id, day(2026, 11, 8)) {
                            LedgerError.InvalidRange()
                        },
                    )

                broken.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 1)

                f.occurrencesOf(rule).shouldBeEmpty()
                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
            }

            test("a cancellation is never swallowed: it propagates and the date it hit has no row") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 10, 8))))
                val cancelled =
                    f.catchUpWith(
                        FailingOccurrenceInserts(f.occurrenceRepository, rule.meta.id, day(2026, 11, 8)) {
                            CancellationException("stop")
                        },
                    )

                shouldThrow<CancellationException> { cancelled.catchUp(TODAY, KOLKATA) }

                f.occurrencesOf(rule).map { it.dueDate } shouldContainExactly listOf(day(2026, 10, 8))
                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(1, 0, 0, 0)
            }

            test("a date another run wrote since this one looked is left alone") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 11, 8))))
                f.catchUp.catchUp(TODAY, KOLKATA)
                val trail = f.trail.size
                val occurrences = f.storedOccurrences()

                f.catchUpWith(StaleOccurrenceReads(f.occurrenceRepository)).catchUp(TODAY, KOLKATA) shouldBe
                    CatchUpResult(0, 0, 0, 0)

                f.trail shouldHaveSize trail
                f.storedOccurrences() shouldBe occurrences
                f.occurrencesOf(rule) shouldHaveSize 1
            }
        }

        context("which dates") {
            test("only the dates that have no row are written, whatever rows the later ones have") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 9, 8))))
                // The middle date was handled already (as a skip would have): the others are still missing.
                f.kit.writer.create(f.occurrenceRepository, RecurringIds.occurrence(rule.meta.id, day(2026, 10, 8))) {
                    Occurrence(it, rule.meta.id, day(2026, 10, 8), OccurrenceState.SKIPPED, null)
                }

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(2, 0, 0, 0)

                f.occurrencesOf(rule).map { it.dueDate to it.state } shouldContainExactly
                    listOf(
                        day(2026, 9, 8) to OccurrenceState.CREATED,
                        day(2026, 10, 8) to OccurrenceState.SKIPPED,
                        day(2026, 11, 8) to OccurrenceState.CREATED,
                    )
            }

            test("nothing after today, and a rule that starts today gets today") {
                val f = RecurringFixture.ready()
                val later = f.create(f.draft(schedule = f.monthly(day(2026, 11, 30))))
                val today = f.create(f.draft(schedule = f.monthly(TODAY)))

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 2, 0, 0)

                f.occurrencesOf(later).map { it.dueDate } shouldContainExactly listOf(day(2026, 11, 30))
                f.occurrencesOf(today).map { it.dueDate } shouldContainExactly listOf(TODAY)
            }

            test("a rule that starts tomorrow gets nothing yet") {
                val f = RecurringFixture.ready()
                f.create(f.draft(schedule = f.monthly(TODAY.plusDays(1))))

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)

                f.storedOccurrences().shouldBeEmpty()
            }

            test("a deleted rule gets nothing, and gets its gap filled once it is restored") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(schedule = f.monthly(day(2026, 11, 8))))
                f.service.delete(rule.meta.id)

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)
                f.storedOccurrences().shouldBeEmpty()

                f.service.restore(rule.meta.id)
                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 1, 0, 0)
            }

            test("a paused rule gets the dates up to the day it was paused, that day included, and none after") {
                val f = RecurringFixture.ready()
                val before = f.create(f.draft(schedule = f.monthly(day(2026, 8, 20))))
                val on = f.create(f.draft(schedule = f.monthly(day(2026, 8, 20))))
                f.withStatus(before, RuleStatus.PAUSED, day(2026, 10, 25))
                f.withStatus(on, RuleStatus.PAUSED, day(2026, 11, 20))

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(0, 7, 0, 0)

                f.occurrencesOf(before).map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 8, 20), day(2026, 9, 20), day(2026, 10, 20))
                f.occurrencesOf(on).map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 8, 20), day(2026, 9, 20), day(2026, 10, 20), day(2026, 11, 20))
            }

            test("a cancelled rule gets the dates up to the day it was cancelled and none after") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 8, 20))))
                f.withStatus(rule, RuleStatus.CANCELLED, day(2026, 10, 25))

                f.catchUp.catchUp(TODAY, KOLKATA) shouldBe CatchUpResult(3, 0, 0, 0)

                f.occurrencesOf(rule).map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 8, 20), day(2026, 9, 20), day(2026, 10, 20))
            }
        }

        context("the ids") {
            val rule = RecurringRuleId("rule-1")
            val due: LocalDate = day(2026, 12, 1)

            test("are derived from the rule and the date, and pinned because devices store them") {
                RecurringIds.occurrence(rule, due).value shouldBe "75919cf0-9fca-5b5e-aa3f-f6a87c581a45"
                RecurringIds.transaction(rule, due).value shouldBe "3cbd83b8-43eb-5e99-8330-ae934035571b"
                RecurringIds.transferGroup(rule, due) shouldBe "fbb44ff0-c08f-5adb-9391-0f55b3e131bd"
            }

            test("differ by rule and by date, and an occurrence never shares a transaction's id") {
                val ids =
                    listOf(
                        RecurringIds.occurrence(rule, due).value,
                        RecurringIds.transaction(rule, due).value,
                        RecurringIds.transferGroup(rule, due),
                        RecurringIds.occurrence(RecurringRuleId("rule-2"), due).value,
                        RecurringIds.occurrence(rule, due.plusDays(1)).value,
                    )
                ids.distinct() shouldHaveSize ids.size
            }
        }
    })
