package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** Tomorrow: the next date of a monthly rule that started on the 8th. */
private val NEXT: LocalDate = day(2026, 12, 8)

private fun RecurringFixture.occurrence(
    rule: RecurringRule,
    date: LocalDate,
) = storedOccurrences().singleOrNull { it.ruleId == rule.meta.id && it.dueDate == date }

private suspend fun RecurringFixture.confirm(
    rule: RecurringRule,
    date: LocalDate,
    adjust: ConfirmAdjust = ConfirmAdjust(),
    today: LocalDate = TODAY,
) = catchUp.confirm(rule.meta.id, date, adjust, today, KOLKATA)

private suspend fun RecurringFixture.skip(
    rule: RecurringRule,
    date: LocalDate,
    today: LocalDate = TODAY,
) = catchUp.skip(rule.meta.id, date, today)

/** A rule that asks first, monthly on the 8th since November, with its November date waiting. */
private suspend fun RecurringFixture.waitingRule(): RecurringRule =
    create(draft(schedule = monthly(day(2026, 11, 8)))).also { catchUp.catchUp(TODAY, KOLKATA) }

/** Confirm (plan ED9): the user accepts a date, which becomes a verified transaction. */
class RecurringConfirmTest :
    FunSpec({
        context("a waiting date") {
            test("becomes a verified transaction with the deterministic id, and its occurrence is created") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()
                val before = f.trail.size

                val done = f.confirm(rule, day(2026, 11, 8))

                val id = RecurringIds.transaction(rule.meta.id, day(2026, 11, 8))
                done.state shouldBe OccurrenceState.CREATED
                done.transactionId shouldBe id
                f.occurrence(rule, day(2026, 11, 8)) shouldBe done
                val stored = f.kit.transactions.get(id)!!
                stored.transaction.state shouldBe TxnState.VERIFIED
                stored.transaction.source shouldBe TxnSource.RECURRING
                stored.transaction.amount shouldBe rule.amount
                stored.transaction.title shouldBe "Rent"
                stored.transaction.occurredAt shouldBe day(2026, 11, 8).atStartOfDay(KOLKATA).toInstant()
                stored.lines.single().categoryId shouldBe rule.categoryId
                val written = f.trail.drop(before)
                written shouldHaveSize 3
                written.forEach { it.source shouldBe AuditSource.MANUAL }
                written.forEach { it.userId shouldBe f.me.user.id }
                written.shouldHaveAudited(
                    "ledger_transaction",
                    id.value,
                    AuditAction.CREATE,
                    source = AuditSource.MANUAL,
                )
                written.shouldHaveAudited("recurring_occurrence", done.meta.id.value, AuditAction.UPDATE)
            }

            test("takes the amount and the day the user changed, and keeps the due date's id") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()

                val done = f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(Paise(1_250_00), day(2026, 11, 10)))

                done.transactionId shouldBe RecurringIds.transaction(rule.meta.id, day(2026, 11, 8))
                val stored = f.kit.transactions.get(done.transactionId!!)!!
                stored.transaction.amount shouldBe Paise(1_250_00)
                stored.lines.single().amount shouldBe Paise(1_250_00)
                stored.transaction.occurredAt shouldBe day(2026, 11, 10).atStartOfDay(KOLKATA).toInstant()
                f.occurrence(rule, day(2026, 11, 8))!!.dueDate shouldBe day(2026, 11, 8)
            }

            test("a date that was never written (no catch-up yet) is confirmed too, as a new occurrence") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(schedule = f.monthly(day(2026, 11, 8))))
                val before = f.trail.size

                val done = f.confirm(rule, day(2026, 11, 8))

                done.state shouldBe OccurrenceState.CREATED
                f.storedOccurrences() shouldBe listOf(done)
                f.trail.drop(before).shouldHaveAudited(
                    "recurring_occurrence",
                    done.meta.id.value,
                    AuditAction.CREATE,
                    source = AuditSource.MANUAL,
                )
            }

            test("confirming again changes and audits nothing") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()
                val done = f.confirm(rule, day(2026, 11, 8))
                val trail = f.trail.size

                f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(Paise(9_00))) shouldBe done

                f.trail shouldHaveSize trail
                f.kit.transactionRepository.all() shouldHaveSize 1
            }

            test("cannot be skipped once confirmed, and cannot be confirmed once skipped") {
                val f = RecurringFixture.ready()
                val confirmed = f.waitingRule()
                val skipped = f.create(f.draft(schedule = f.monthly(day(2026, 11, 9))))
                f.catchUp.catchUp(TODAY, KOLKATA)
                f.confirm(confirmed, day(2026, 11, 8))
                f.skip(skipped, day(2026, 11, 9))

                f.shouldRefuse<LedgerError.AlreadyHandled> { f.skip(confirmed, day(2026, 11, 8)) }
                f.shouldRefuse<LedgerError.AlreadyHandled> { f.confirm(skipped, day(2026, 11, 9)) }
                f.occurrence(confirmed, day(2026, 11, 8))!!.state shouldBe OccurrenceState.CREATED
                f.occurrence(skipped, day(2026, 11, 9))!!.state shouldBe OccurrenceState.SKIPPED
            }

            test("is refused with the record's kind when its account was deleted, and nothing is written") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()
                f.kit.accounts.delete(f.account.meta.id)

                val error = f.shouldRefuse<LedgerError.Deleted> { f.confirm(rule, day(2026, 11, 8)) }

                error.what shouldBe "account"
                f.occurrence(rule, day(2026, 11, 8))!!.state shouldBe OccurrenceState.PENDING
                f.kit.transactionRepository
                    .all()
                    .shouldBeEmpty()
            }

            test("an automatic date that was blocked waits until the rule is fixed, then confirms") {
                val f = RecurringFixture.ready()
                val rule = f.create(f.draft(mode = RuleMode.AUTO, schedule = f.monthly(day(2026, 11, 8))))
                f.kit.accounts.archive(f.account.meta.id)
                f.catchUp.catchUp(TODAY, KOLKATA)

                f.shouldRefuse<LedgerError.Archived> { f.confirm(rule, day(2026, 11, 8)) }
                f.kit.accounts.unarchive(f.account.meta.id)
                val done = f.confirm(rule, day(2026, 11, 8))

                done.state shouldBe OccurrenceState.CREATED
                f.kit.transactions
                    .get(done.transactionId!!)!!
                    .transaction.state shouldBe TxnState.VERIFIED
            }

            test("a transfer is confirmed as two verified legs, and the occurrence points at the outgoing one") {
                val f = RecurringFixture.ready()
                val rule =
                    f.create(
                        f.draft(
                            type = TransactionType.TRANSFER,
                            toAccountId = f.other.meta.id.value,
                            schedule = f.monthly(day(2026, 11, 8)),
                        ),
                    )
                f.catchUp.catchUp(TODAY, KOLKATA)

                val done = f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(Paise(500_00)))

                val group = RecurringIds.transferGroup(rule.meta.id, day(2026, 11, 8))
                done.transactionId shouldBe TransactionId(NameBasedId.of("recurring-transfer-leg", group, "OUT"))
                val legs =
                    f.kit.transactionRepository
                        .all()
                        .filter { it.transferGroupId == group }
                legs shouldHaveSize 2
                legs.forEach {
                    it.state shouldBe TxnState.VERIFIED
                    it.amount shouldBe Paise(500_00)
                }
            }
        }

        context("what the user typed") {
            test("an amount that is not positive or is too large is refused") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()

                f.shouldRefuse<LedgerError.AmountNotPositive> {
                    f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(amount = Paise(0)))
                }
                f.shouldRefuse<LedgerError.AmountTooLarge> {
                    f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(amount = Paise(Paise.MAX_AMOUNT.value + 1)))
                }
            }

            test("a bad amount is refused even for a date that was already confirmed") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()
                f.confirm(rule, day(2026, 11, 8))

                f.shouldRefuse<LedgerError.AmountNotPositive> {
                    f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(amount = Paise(-1)))
                }
            }

            test("a day outside the years 1 to 9999 is refused") {
                val f = RecurringFixture.ready()
                val rule = f.waitingRule()

                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(occurredOn = day(10_000, 1, 1)))
                }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(occurredOn = day(0, 12, 31)))
                }
                f.confirm(rule, day(2026, 11, 8), ConfirmAdjust(occurredOn = day(9_999, 12, 31))).state shouldBe
                    OccurrenceState.CREATED
            }
        }

        context("confirm or skip, which dates") {
            val actions: List<Pair<String, suspend RecurringFixture.(RecurringRule, LocalDate, LocalDate) -> Any?>> =
                listOf(
                    "confirm" to { rule, date, today -> confirm(rule, date, today = today) },
                    "skip" to { rule, date, today -> skip(rule, date, today) },
                )
            actions.forEach { (name, act) ->
                test("$name refuses a day that is not a due date, before the start or beyond year 9999") {
                    val f = RecurringFixture.ready()
                    val rule = f.waitingRule()

                    listOf(day(2026, 11, 9), day(2026, 10, 8), day(9_999, 11, 8), day(10_000, 11, 8), LocalDate.MAX)
                        .forEach { date -> f.shouldRefuse<LedgerError.InvalidRange> { f.act(rule, date, TODAY) } }
                }

                test("$name refuses a date two cycles ahead, but takes the next one, and then the one after it") {
                    val f = RecurringFixture.ready()
                    val rule = f.waitingRule()

                    f.shouldRefuse<LedgerError.InvalidRange> { f.act(rule, day(2027, 1, 8), TODAY) }
                    f.act(rule, NEXT, TODAY)
                    f.occurrence(rule, NEXT) shouldBe f.storedOccurrences().single { it.dueDate == NEXT }
                    // With the next date handled, the one after it is the next that has no row.
                    f.act(rule, day(2027, 1, 8), TODAY)
                    f.shouldRefuse<LedgerError.InvalidRange> { f.act(rule, day(2027, 3, 8), TODAY) }
                }

                test("$name on a paused or cancelled rule only reaches the day it was paused or cancelled") {
                    val f = RecurringFixture.ready()
                    val paused = f.create(f.draft(schedule = f.monthly(day(2026, 8, 20))))
                    val cancelled = f.create(f.draft(schedule = f.monthly(day(2026, 11, 8))))
                    f.withStatus(paused, RuleStatus.PAUSED, day(2026, 10, 25))
                    f.withStatus(cancelled, RuleStatus.CANCELLED, day(2026, 11, 20))

                    f.act(paused, day(2026, 10, 20), TODAY)
                    f.shouldRefuse<LedgerError.InvalidRange> { f.act(paused, day(2026, 11, 20), TODAY) }
                    f.act(cancelled, day(2026, 11, 8), TODAY)
                    f.shouldRefuse<LedgerError.InvalidRange> { f.act(cancelled, NEXT, TODAY) }
                }

                test("$name refuses a deleted rule and an unknown one") {
                    val f = RecurringFixture.ready()
                    val rule = f.waitingRule()
                    f.service.delete(rule.meta.id)
                    val unknown = rule.copy(meta = rule.meta.copy(id = RecurringRuleId("nope")))

                    val deleted = f.shouldRefuse<LedgerError.Deleted> { f.act(rule, day(2026, 11, 8), TODAY) }
                    deleted.what shouldBe "recurring_rule"
                    f.shouldRefuse<LedgerError.NotFound> { f.act(unknown, day(2026, 11, 8), TODAY) }
                }

                test("$name still reaches a waiting date the rule's end date has since left behind") {
                    val f = RecurringFixture.ready()
                    val rule = f.create(f.draft(schedule = f.monthly(day(2026, 10, 8))))
                    f.catchUp.catchUp(TODAY, KOLKATA)
                    f.service.edit(rule.meta.id, anEdit(rule, endDate = day(2026, 10, 31)))

                    f.act(rule, day(2026, 11, 8), TODAY)

                    f.occurrence(rule, day(2026, 11, 8))!!.state shouldBe
                        if (name == "confirm") OccurrenceState.CREATED else OccurrenceState.SKIPPED
                }
            }
        }
    })

/** Skip (plan ED9): the user declines a date; nothing is created and it is never asked again. */
class RecurringSkipTest :
    FunSpec({
        test("moves a waiting date to skipped, audited as the user, and creates no transaction") {
            val f = RecurringFixture.ready()
            val rule = f.waitingRule()
            val before = f.trail.size

            val done = f.skip(rule, day(2026, 11, 8))

            done.state shouldBe OccurrenceState.SKIPPED
            done.transactionId shouldBe null
            f.occurrence(rule, day(2026, 11, 8)) shouldBe done
            f.kit.transactionRepository
                .all()
                .shouldBeEmpty()
            val written = f.trail.drop(before)
            written shouldHaveSize 1
            written.shouldHaveAudited(
                "recurring_occurrence",
                done.meta.id.value,
                AuditAction.UPDATE,
                userId = f.me.user.id,
                source = AuditSource.MANUAL,
            )
        }

        test("a date that was never written is skipped as a new occurrence") {
            val f = RecurringFixture.ready()
            val rule = f.create(f.draft(schedule = f.monthly(day(2026, 11, 8))))
            val before = f.trail.size

            val done = f.skip(rule, day(2026, 11, 8))

            f.storedOccurrences() shouldBe listOf(done)
            f.trail.drop(before).shouldHaveAudited(
                "recurring_occurrence",
                done.meta.id.value,
                AuditAction.CREATE,
                source = AuditSource.MANUAL,
            )
        }

        test("skipping again changes and audits nothing") {
            val f = RecurringFixture.ready()
            val rule = f.waitingRule()
            val done = f.skip(rule, day(2026, 11, 8))
            val trail = f.trail.size

            f.skip(rule, day(2026, 11, 8)) shouldBe done

            f.trail shouldHaveSize trail
        }

        test("skipping the next date early means a later catch-up does not ask for it") {
            val f = RecurringFixture.ready()
            val rule = f.waitingRule()
            f.skip(rule, NEXT)
            val trail = f.trail.size

            f.catchUp.catchUp(NEXT, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)

            f.occurrence(rule, NEXT)!!.state shouldBe OccurrenceState.SKIPPED
            f.trail shouldHaveSize trail
        }

        test("confirming the next date early means a later catch-up does not ask again or create it twice") {
            val f = RecurringFixture.ready()
            val rule = f.waitingRule()
            val done = f.confirm(rule, NEXT)
            val trail = f.trail.size

            f.catchUp.catchUp(NEXT, KOLKATA) shouldBe CatchUpResult(0, 0, 0, 0)

            f.occurrence(rule, NEXT) shouldBe done
            f.trail shouldHaveSize trail
            f.kit.transactionRepository.all() shouldHaveSize 1
        }
    })
