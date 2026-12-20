package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.category.SystemCategory
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.loan.LoanProgress
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.day
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.shouldRefuse
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import java.time.YearMonth

/** A ready fixture with the default categories (the Loan EMI one among them). */
private suspend fun seeded(): RecurringFixture = RecurringFixture.ready().also { it.seedCategories() }

/** An edit of [loan] that changes only what is named. */
private fun editOf(
    loan: Loan,
    emiAmount: Paise = loan.emiAmount,
    tenureMonths: Int? = loan.tenureMonths,
    name: String? = loan.name,
) = LoanEdit(
    lender = loan.lender,
    name = name,
    accountFragment = loan.accountFragment,
    emiAmount = emiAmount,
    tenureMonths = tenureMonths,
    principal = loan.principal,
    interestRateBps = loan.interestRateBps,
)

/**
 * The writer of a loan's EMI rule (slice F, plan FD10): the schedule it builds from the loan, the limits it
 * refuses, `sync` as one audited update, and delete and restore. Real ledger services over the in-memory kit;
 * every claim is on stored rows and audit entries, and every refusal writes neither.
 */
class EmiRuleWriterTest :
    FunSpec({
        context("create") {
            test(
                "a 240-month loan with 36 EMIs paid before starts on 5 Jan 2026 for 204 EMIs, in the Loan EMI category",
            ) {
                val f = seeded()
                val loan = f.aLoan()

                val rule = f.emiRules.create(loan, f.aSchedule(RuleMode.AUTO), TODAY)

                rule.name shouldBe "HDFC Bank"
                rule.kind shouldBe RuleKind.EMI
                rule.loanId shouldBe loan.meta.id
                rule.type shouldBe TransactionType.EXPENSE
                rule.amount shouldBe Paise(45_000_00)
                rule.accountId shouldBe f.account.meta.id
                rule.toAccountId shouldBe null
                rule.categoryId shouldBe
                    f.kit.categoryRepository
                        .bySystemKey(SystemCategory.LOAN_EMI)!!
                        .meta.id
                rule.tagIds shouldBe emptySet()
                rule.frequency shouldBe Frequency.MONTHLY
                rule.repeatEvery shouldBe 1
                rule.startDate shouldBe day(2026, 1, 5)
                rule.endDate shouldBe null
                rule.maxCount shouldBe 204
                rule.mode shouldBe RuleMode.AUTO
                rule.status shouldBe RuleStatus.ACTIVE
                f.rulesOf(loan.meta.id) shouldBe listOf(rule)
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.CREATE,
                    userId = f.me.user.id,
                    source = AuditSource.MANUAL,
                )
            }

            test("the rule is named after the loan's name when it has one, else its lender") {
                val f = seeded()
                val named = f.aLoan(aLoanDraft(lender = "ICICI Bank", name = "Car loan"))
                val unnamed = f.aLoan(aLoanDraft(lender = "Axis Bank", name = null))

                f.emiRules.create(named, f.aSchedule(), TODAY).name shouldBe "Car loan"
                f.emiRules.create(unnamed, f.aSchedule(), TODAY).name shouldBe "Axis Bank"
            }

            test("the chosen account and mode are kept") {
                val f = seeded()
                val loan = f.aLoan()

                val rule = f.emiRules.create(loan, EmiSchedule(f.other.meta.id, RuleMode.CONFIRM), TODAY)

                rule.accountId shouldBe f.other.meta.id
                rule.mode shouldBe RuleMode.CONFIRM
            }

            test("a loan with no tenure has no end count") {
                val f = seeded()
                val loan = f.aLoan(aLoanDraft(tenureMonths = null, emisBeforeTracking = 36))

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.maxCount shouldBe null
                rule.startDate shouldBe day(2026, 1, 5)
            }

            test("a loan with nothing paid before tracking starts on its first EMI date for its whole tenure") {
                val f = seeded()
                val loan =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2026, 12, 20), tenureMonths = 12, emisBeforeTracking = 0),
                    )

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.startDate shouldBe day(2026, 12, 20)
                rule.maxCount shouldBe 12
            }

            test(
                "the start is counted from the first EMI, never chained: 31 Oct and 5 paid is 31 Mar, 4 paid is 28 Feb",
            ) {
                val f = seeded()
                val five =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 5),
                    )
                val four =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
                    )

                f.emiRules.create(five, f.aSchedule(), TODAY).startDate shouldBe day(2026, 3, 31)
                // The month's last day: the schedule then keeps that day (see EmiRuleWriter's KDoc).
                f.emiRules.create(four, f.aSchedule(), TODAY).startDate shouldBe day(2026, 2, 28)
            }

            test("a clamped start keeps the loan's day: 31 Oct and 4 paid starts 28 Feb, then 31 Mar and 30 Apr") {
                val f = seeded()
                val loan =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
                    )

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.startDate shouldBe day(2026, 2, 28)
                rule.anchorDay shouldBe 31
                OccurrenceEngine.dueDates(rule.schedule, day(2026, 3, 1), day(2026, 4, 30)) shouldBe
                    listOf(day(2026, 3, 31), day(2026, 4, 30))
                f.rulesOf(loan.meta.id) shouldBe listOf(rule)
            }

            test("a start that is not clamped has no anchor: 31 Oct and 5 paid starts 31 Mar") {
                val f = seeded()
                val loan =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 5),
                    )

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.startDate shouldBe day(2026, 3, 31)
                rule.anchorDay shouldBe null
            }

            test("the 30th clamped to 28 Feb is anchored on 30 and next due 30 Mar") {
                val f = seeded()
                val loan =
                    f.aLoan(aLoanDraft(firstEmiDate = day(2026, 1, 30), tenureMonths = 12, emisBeforeTracking = 1))

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.startDate shouldBe day(2026, 2, 28)
                rule.anchorDay shouldBe 30
                OccurrenceEngine.dueDates(rule.schedule, day(2026, 2, 1), day(2026, 4, 30)) shouldBe
                    listOf(day(2026, 2, 28), day(2026, 3, 30), day(2026, 4, 30))
            }

            test("the 29th clamped to 28 Feb of a common year is anchored on 29") {
                val f = seeded()
                val loan =
                    f.aLoan(aLoanDraft(firstEmiDate = day(2027, 1, 29), tenureMonths = 12, emisBeforeTracking = 1))

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                rule.startDate shouldBe day(2027, 2, 28)
                rule.anchorDay shouldBe 29
                OccurrenceEngine.dueDates(rule.schedule, day(2027, 2, 1), day(2027, 3, 31)) shouldBe
                    listOf(day(2027, 2, 28), day(2027, 3, 29))
            }

            test("a first EMI on the 28th is never anchored, and a start on 29 Feb of a leap year is not clamped") {
                val f = seeded()
                val on28 =
                    f.aLoan(aLoanDraft(firstEmiDate = day(2026, 1, 28), tenureMonths = 12, emisBeforeTracking = 1))
                val leap =
                    f.aLoan(aLoanDraft(firstEmiDate = day(2027, 12, 29), tenureMonths = 12, emisBeforeTracking = 2))

                val rule28 = f.emiRules.create(on28, f.aSchedule(), TODAY)
                val ruleLeap = f.emiRules.create(leap, f.aSchedule(), TODAY)

                rule28.startDate shouldBe day(2026, 2, 28)
                rule28.anchorDay shouldBe null
                ruleLeap.startDate shouldBe day(2028, 2, 29)
                ruleLeap.anchorDay shouldBe null
            }

            test("the anchor is audited once, in the CREATE entry") {
                val f = seeded()
                val loan =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
                    )

                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                val created = f.trail.single { it.entityId == rule.meta.id.value && it.action == AuditAction.CREATE }
                created.changes["anchor_day"] shouldBe FieldChange(null, "31")
            }

            test("the rule's due dates are the loan's own: due date k is the first EMI plus (paid + k) months") {
                val f = seeded()
                val days = Arb.int(28..31)
                val months = Arb.int(1..12)
                checkAll(
                    1_500,
                    Arb.int(2000..2100),
                    months,
                    days,
                    Arb.int(0..36),
                    Arb.int(1..40),
                    Arb.int(0..366),
                ) { year, month, day, before, count, daysBack ->
                    val first = YearMonth.of(year, month).let { it.atDay(minOf(day, it.lengthOfMonth())) }
                    val tenure = before + count
                    val loan =
                        f.aLoan(aLoanDraft(firstEmiDate = first, tenureMonths = tenure, emisBeforeTracking = before))
                    // The oracle is the JDK's own month arithmetic from the first EMI, never the rule's code.
                    val start = first.plusMonths(before.toLong())
                    val today = start.plusDays(daysBack.toLong())

                    val rule = f.emiRules.create(loan, f.aSchedule(), today)

                    val due = OccurrenceEngine.dueDates(rule.schedule, rule.startDate, start.plusYears(10))
                    due shouldBe (0 until count).map { k -> first.plusMonths((before + k).toLong()) }
                    due shouldBe (0 until count).map { k -> AnchoredDates.monthsFrom(first, (before + k).toLong()) }
                    due.last() shouldBe LoanProgress.of(loan, emptyList()).lastEmiDate
                }
            }

            test("a start 366 days before today is allowed and 367 is an invalid range") {
                val f = seeded()
                val ok =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = TODAY.minusDays(366), tenureMonths = 12, emisBeforeTracking = 0),
                    )
                val tooOld =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = TODAY.minusDays(367), tenureMonths = 12, emisBeforeTracking = 0),
                    )

                f.emiRules.create(ok, f.aSchedule(), TODAY).startDate shouldBe TODAY.minusDays(366)
                f.shouldRefuse<LedgerError.InvalidRange> { f.emiRules.create(tooOld, f.aSchedule(), TODAY) }
                f.rulesOf(tooOld.meta.id).shouldBeEmpty()
            }

            test("an archived account is refused and writes nothing") {
                val f = seeded()
                val loan = f.aLoan()
                f.kit.accounts.archive(f.other.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.emiRules.create(loan, EmiSchedule(f.other.meta.id, RuleMode.AUTO), TODAY)
                }
            }

            test("a deleted account is refused and writes nothing") {
                val f = seeded()
                val loan = f.aLoan()
                f.kit.accounts.delete(f.other.meta.id)

                f.shouldRefuse<LedgerError.Deleted> {
                    f.emiRules.create(loan, EmiSchedule(f.other.meta.id, RuleMode.AUTO), TODAY)
                }
            }

            test("a second live rule for the same loan is an invalid range and the first is untouched") {
                val f = seeded()
                val loan = f.aLoan()
                val first = f.emiRules.create(loan, f.aSchedule(), TODAY)

                f.shouldRefuse<LedgerError.InvalidRange> { f.emiRules.create(loan, f.aSchedule(RuleMode.AUTO), TODAY) }

                f.rulesOf(loan.meta.id) shouldBe listOf(first)
            }

            test("a deleted rule does not count as the loan's schedule: only a live one blocks a new one") {
                val f = seeded()
                val loan = f.aLoan()
                val first = f.emiRules.create(loan, f.aSchedule(), TODAY)
                f.emiRules.delete(first)

                val second = f.emiRules.create(loan, f.aSchedule(), TODAY)

                f.rulesOf(loan.meta.id).map { it.meta.id }.toSet() shouldBe setOf(first.meta.id, second.meta.id)
            }

            test("another loan may have its own rule beside it") {
                val f = seeded()
                val one = f.aLoan()
                val two = f.aLoan(aLoanDraft(lender = "SBI"))

                f.emiRules.create(one, f.aSchedule(), TODAY)
                f.emiRules.create(two, f.aSchedule(), TODAY)

                f.rulesOf(one.meta.id) shouldHaveSize 1
                f.rulesOf(two.meta.id) shouldHaveSize 1
            }

            test("with no Loan EMI category it fails closed with a fixed message and writes nothing") {
                val f = RecurringFixture.ready()
                val loan = f.aLoan(aLoanDraft(lender = "Distinctive Lender", emiAmount = 123_456_78))

                val error = f.shouldRefuse<IllegalStateException> { f.emiRules.create(loan, f.aSchedule(), TODAY) }

                error.message!! shouldNotContain "Distinctive Lender"
                error.message!! shouldNotContain "12345678"
            }
        }

        context("sync") {
            test("an EMI and tenure change updates amount and count in one audited UPDATE") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val edited =
                    f.kit.loans.edit(loan.meta.id, editOf(loan, Paise(50_000_00), tenureMonths = 120))
                val before = f.trail.size

                val synced = f.emiRules.sync(rule, edited, f.aSchedule())

                synced.amount shouldBe Paise(50_000_00)
                synced.maxCount shouldBe 84
                f.rulesOf(loan.meta.id) shouldBe listOf(synced)
                f.trail.drop(before) shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "amount" to FieldChange("4500000", "5000000"),
                            "max_count" to FieldChange("204", "84"),
                        ),
                    source = AuditSource.MANUAL,
                )
            }

            test("a sync after an amount and tenure change keeps the anchor day, read back from the store") {
                val f = seeded()
                val loan =
                    f.aLoan(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
                    )
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val edited = f.kit.loans.edit(loan.meta.id, editOf(loan, Paise(50_000_00), tenureMonths = 36))

                val synced = f.emiRules.sync(rule, edited, f.aSchedule())

                synced.anchorDay shouldBe 31
                synced.startDate shouldBe day(2026, 2, 28)
                f.rulesOf(loan.meta.id).single().anchorDay shouldBe 31
                f.trail
                    .last { it.entityId == rule.meta.id.value }
                    .changes.keys shouldBe setOf("amount", "max_count")
            }

            test("a renamed loan renames the rule, and clearing the name falls back to the lender") {
                val f = seeded()
                val loan = f.aLoan(aLoanDraft(name = "Home loan"))
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val renamed = f.kit.loans.edit(loan.meta.id, editOf(loan, name = "Flat loan"))
                val cleared = f.kit.loans.edit(loan.meta.id, editOf(loan, name = null))

                val first = f.emiRules.sync(rule, renamed, f.aSchedule())
                val second = f.emiRules.sync(first, cleared, f.aSchedule())

                first.name shouldBe "Flat loan"
                second.name shouldBe "HDFC Bank"
            }

            test("a loan that gains a tenure gives its rule a count") {
                val f = seeded()
                val loan = f.aLoan(aLoanDraft(tenureMonths = null))
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val edited = f.kit.loans.edit(loan.meta.id, editOf(loan, tenureMonths = 100))

                f.emiRules.sync(rule, edited, f.aSchedule()).maxCount shouldBe 64
            }

            test("a new account and mode are one update, and the account must be usable") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(RuleMode.CONFIRM), TODAY)

                val synced = f.emiRules.sync(rule, loan, EmiSchedule(f.other.meta.id, RuleMode.AUTO))

                synced.accountId shouldBe f.other.meta.id
                synced.mode shouldBe RuleMode.AUTO
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "account_id" to FieldChange(f.account.meta.id.value, f.other.meta.id.value),
                            "mode" to FieldChange("CONFIRM", "AUTO"),
                        ),
                )
            }

            test("a new account that is archived is refused and writes nothing") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                f.kit.accounts.archive(f.other.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.emiRules.sync(rule, loan, EmiSchedule(f.other.meta.id, RuleMode.CONFIRM))
                }
            }

            test("an account the rule already had may have been archived since: a sync that keeps it still works") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(RuleMode.CONFIRM), TODAY)
                f.kit.accounts.archive(f.account.meta.id)

                val synced = f.emiRules.sync(rule, loan, f.aSchedule(RuleMode.AUTO))

                synced.mode shouldBe RuleMode.AUTO
                synced.accountId shouldBe f.account.meta.id
            }

            test("another loan's rule is refused and nothing is written") {
                val f = seeded()
                val one = f.aLoan()
                val two = f.aLoan(aLoanDraft(lender = "SBI"))
                val rule = f.emiRules.create(one, f.aSchedule(), TODAY)

                f.shouldRefuse<IllegalArgumentException> { f.emiRules.sync(rule, two, f.aSchedule(RuleMode.AUTO)) }
            }

            test("a plain recurring rule is refused and nothing is written") {
                val f = seeded()
                val loan = f.aLoan()
                val plain = f.create()

                f.shouldRefuse<IllegalArgumentException> { f.emiRules.sync(plain, loan, f.aSchedule()) }
            }

            test("a sync that changes nothing writes nothing") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val rows = f.stored()
                val entries = f.trail.toList()

                f.emiRules.sync(rule, loan, f.aSchedule()) shouldBe rule

                f.stored() shouldBe rows
                f.trail.toList() shouldBe entries
            }

            test("it writes the rule only: no transaction, occurrence or other record changes") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val edited = f.kit.loans.edit(loan.meta.id, editOf(loan, Paise(60_000_00)))
                val occurrences = f.storedOccurrences()
                val transactions = f.kit.transactionRepository.all()
                val before = f.trail.size

                f.emiRules.sync(rule, edited, f.aSchedule())

                f.storedOccurrences() shouldBe occurrences
                f.kit.transactionRepository.all() shouldBe transactions
                f.trail.drop(before).map { it.entityType } shouldContainExactly listOf("recurring_rule")
            }
        }

        context("delete and restore") {
            test("delete tombstones the rule, audited, and restore brings it back as it was") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)

                val deleted = f.emiRules.delete(rule)
                f.service.get(rule.meta.id) shouldBe null
                val restored = f.emiRules.restore(deleted)

                deleted.meta.isDeleted shouldBe true
                restored.meta.isDeleted shouldBe false
                restored.copy(meta = rule.meta) shouldBe
                    rule.copy(meta = restored.meta.copy(updatedAt = rule.meta.updatedAt))
                f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.DELETE)
                f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.RESTORE)
            }

            test("delete and restore of a rule already in that state write nothing") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val liveEntries = f.trail.size
                f.emiRules.restore(rule)
                f.trail shouldHaveSize liveEntries
                f.emiRules.delete(rule)
                val deletedEntries = f.trail.size

                f.emiRules.delete(rule)

                f.trail shouldHaveSize deletedEntries
                (deletedEntries - liveEntries) shouldBe 1
            }

            test("ofLoan lists the loan's rules, deleted ones included, and no other loan's") {
                val f = seeded()
                val one = f.aLoan()
                val two = f.aLoan(aLoanDraft(lender = "SBI"))
                val mine = f.emiRules.create(one, f.aSchedule(), TODAY)
                val theirs = f.emiRules.create(two, f.aSchedule(), TODAY)
                f.emiRules.delete(mine)

                f.emiRules.ofLoan(one.meta.id).map { it.meta.id } shouldBe listOf(mine.meta.id)
                f.emiRules
                    .ofLoan(one.meta.id)
                    .single()
                    .meta.isDeleted shouldBe true
                f.emiRules.ofLoan(two.meta.id).map { it.meta.id } shouldBe listOf(theirs.meta.id)
            }

            test("deleting a rule that is not there is refused") {
                val f = seeded()
                val loan = f.aLoan()
                val rule = f.emiRules.create(loan, f.aSchedule(), TODAY)
                val ghost = rule.copy(meta = rule.meta.copy(id = RecurringRuleId("ghost")))

                f.shouldRefuse<LedgerError.NotFound> { f.emiRules.delete(ghost) }
            }
        }
    })
