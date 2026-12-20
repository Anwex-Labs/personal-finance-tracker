package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.recurring.RecurringFixtures
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDetail
import dev.imagh.pft.ledger.loan.LoanProgress
import dev.imagh.pft.ledger.loan.LoanSummary
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleDetail
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Hand-built loans and their progress for the Loans row tests: fake data only, no repositories. */
internal object LoanFixtures {
    private val created = Instant.parse("2026-11-01T00:00:00Z")

    /** A loan with the pieces a test cares about; the rest is a 25,000 rupee EMI from 5 Jan 2023. */
    @Suppress("LongParameterList")
    fun loan(
        name: String? = "Home loan",
        lender: String = "HDFC Bank",
        rupees: Long = 25_000,
        tenure: Int? = 240,
        before: Int = 0,
        closedOn: LocalDate? = null,
        fragment: String? = null,
        principalRupees: Long? = null,
        rateBps: Int? = null,
    ): Loan =
        Loan(
            meta = EntityMeta(LoanId("l-${name ?: lender}"), created, created, UserId("u"), DeviceId("d")),
            lender = lender,
            name = name,
            accountFragment = fragment,
            emiAmount = Paise(rupees * 100),
            firstEmiDate = LocalDate.of(2023, 1, 5),
            tenureMonths = tenure,
            emisBeforeTracking = before,
            principal = principalRupees?.let { Paise(it * 100) },
            interestRateBps = rateBps,
            closedOn = closedOn,
        )

    /**
     * A loan's progress as core's `LoanProgress.of` gives it for [paid] EMIs (the loan's own before-tracking ones
     * included), built by hand: `leftToPay` is the EMI times what remains (never below zero), `lastEmiDate` the
     * tenure's last month and `progressBps` rounds down.
     */
    fun progress(
        loan: Loan,
        paid: Int,
    ): LoanProgress {
        val tenure = loan.tenureMonths
        return LoanProgress(
            paidCount = paid,
            beforeTracking = loan.emisBeforeTracking,
            paidInApp = Paise(0),
            leftCount = tenure?.let { maxOf(0, it - paid) },
            leftToPay = tenure?.let { Paise(loan.emiAmount.value * maxOf(0, it - paid)) },
            lastEmiDate = tenure?.let { AnchoredDates.monthsFrom(loan.firstEmiDate, it - 1L) },
            progressBps = tenure?.let { minOf(10_000, paid * 10_000 / it) },
            allPaid = tenure != null && paid >= tenure,
        )
    }

    /**
     * A summary whose progress is built by hand from [paid] EMIs of the loan's tenure, as core's `LoanProgress.of`
     * would give it: `leftToPay` is the EMI times what remains (never below zero), and `progressBps` rounds down.
     */
    fun summary(
        loan: Loan = loan(),
        paid: Int = 38,
    ): LoanSummary = LoanSummary(loan, progress(loan, paid))

    /** The account an EMI schedule pays from, and its name. */
    val bank = AccountId("a-bank")

    /** The loan's EMI rule: monthly from 5 Jan 2026, paying from [bank], in [mode]. */
    fun emiRule(
        loan: Loan,
        mode: RuleMode = RuleMode.CONFIRM,
    ): RecurringRule =
        RecurringFixtures
            .rule(name = loan.displayName, mode = mode, categoryId = null)
            .copy(
                kind = RuleKind.EMI,
                accountId = bank,
                amount = loan.emiAmount,
                startDate = LocalDate.of(2026, 1, 5),
                loanId = loan.meta.id,
            )

    /**
     * What one read of [loan] found, as core's `LoanOverview.detail` would for [paid] EMIs of which [emis] are the
     * newest listed (`emiCount` says how many there are in all). [rule] is its live EMI rule, whose next date is
     * [nextDue]. Hand-built: no repositories.
     */
    @Suppress("LongParameterList")
    fun read(
        loan: Loan = loan(),
        paid: Int = 38,
        emis: List<LedgerEntry.Single> = emptyList(),
        emiCount: Int = emis.size,
        converted: List<LedgerEntry.Single> = emptyList(),
        rule: RecurringRule? = emiRule(loan),
        nextDue: LocalDate? = LocalDate.of(2027, 1, 5),
        names: NameLookups = NameLookups(mapOf(bank to "HDFC Savings"), emptyMap(), emptyMap()),
    ): LoanDetailRead =
        LoanDetailRead(
            detail =
                LoanDetail(
                    loan,
                    progress(loan, paid),
                    emis.map { it.transaction },
                    emiCount,
                    converted.map { it.transaction },
                ),
            schedule = rule?.let { RuleDetail(it, nextDue, emptyList(), emptySet()) },
            emis = emis,
            converted = converted,
            names = names,
        )

    /**
     * One EMI (or converted purchase) as a ledger row: an expense of [rupees] from [bank] on [date] at noon UTC,
     * titled [title], with no category. Real model values through `EntryFixtures`, for the goldens. [convertedBy]
     * makes it a purchase converted into that loan (its row carries the "Converted to EMI" chip); null leaves it
     * unlinked, as the EMIs and the existing goldens' purchase are.
     */
    fun entry(
        id: String,
        date: LocalDate,
        rupees: Long = 25_000,
        title: String = "Home loan EMI",
        convertedBy: LoanId? = null,
    ): LedgerEntry.Single =
        EntryFixtures.single(
            EntryFixtures.txn(
                id,
                amount = rupees * 100,
                account = bank,
                title = title,
                occurredAt = date.atTime(12, 0).toInstant(ZoneOffset.UTC),
                neutralisedByLoanId = convertedBy,
            ),
            EntryFixtures.line(id, category = null, amount = rupees * 100),
        )
}
