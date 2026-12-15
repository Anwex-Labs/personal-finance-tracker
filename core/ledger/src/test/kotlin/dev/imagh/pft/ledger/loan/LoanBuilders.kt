package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/** A date by year, month and day, short enough for tables of cases. */
internal fun day(
    year: Int,
    month: Int,
    day: Int,
): LocalDate = LocalDate.of(year, month, day)

/**
 * A loan with the pieces a test cares about; the rest is a valid open 240-month home loan. Built straight
 * through the constructor, so a test can hand it parts that disagree.
 */
internal fun aLoan(
    lender: String = "HDFC Bank",
    name: String? = null,
    accountFragment: String? = "1234",
    emiAmount: Paise = Paise(2_500_000),
    firstEmiDate: LocalDate = day(2026, 1, 5),
    tenureMonths: Int? = 240,
    emisBeforeTracking: Int = 0,
    principal: Paise? = null,
    interestRateBps: Int? = null,
    closedOn: LocalDate? = null,
): Loan =
    Loan(
        EntityMeta(LoanId("l1"), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1")),
        lender,
        name,
        accountFragment,
        emiAmount,
        firstEmiDate,
        tenureMonths,
        emisBeforeTracking,
        principal,
        interestRateBps,
        closedOn,
    )

/** A draft of the same loan [aLoan] builds, with the pieces a test cares about changed. */
internal fun aDraft(
    lender: String = "HDFC Bank",
    name: String? = null,
    accountFragment: String? = "1234",
    emiAmount: Paise = Paise(2_500_000),
    firstEmiDate: LocalDate = day(2026, 1, 5),
    tenureMonths: Int? = 240,
    emisBeforeTracking: Int = 0,
    principal: Paise? = null,
    interestRateBps: Int? = null,
): LoanDraft =
    LoanDraft(
        lender,
        name,
        accountFragment,
        emiAmount,
        firstEmiDate,
        tenureMonths,
        emisBeforeTracking,
        principal,
        interestRateBps,
    )
