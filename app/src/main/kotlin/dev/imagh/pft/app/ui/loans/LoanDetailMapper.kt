package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate

/** One label and its value in the detail's facts island. */
internal data class LoanDetailFact(
    val label: String,
    val value: String,
)

/**
 * The next EMI of the schedule, which can be confirmed early or skipped.
 *
 * @property dueDate the date; the confirm sheet opens for it.
 * @property text "Next EMI Jan 5, 2027".
 */
internal data class NextEmi(
    val dueDate: LocalDate,
    val text: String,
)

/**
 * What the loan can be asked to do from its overflow.
 *
 * @property canClose an open loan can be closed.
 * @property canReopen a closed loan can be opened again.
 * @property suggestClose every EMI is paid and nothing closes the loan by itself: the screen offers "Close loan".
 */
internal data class LoanMenu(
    val canClose: Boolean,
    val canReopen: Boolean,
    val suggestClose: Boolean,
)

/**
 * Everything the loan detail draws, in words.
 *
 * @property title the loan's display name (its name, else its lender).
 * @property subtitle "HDFC Bank ··1234": the lender and the loan account's last four digits; the digits alone when the
 *   title is already the lender; null when there is nothing the title does not say.
 * @property amount the hero: the EMI as a magnitude, captioned "a month".
 * @property chips the status in words ("Closed", or "All paid" for an open loan with every EMI paid): never colour
 *   alone; empty for an open loan with EMIs to pay.
 * @property meter how much is paid, or null with no tenure.
 * @property progress "38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042", or "2 EMIs paid · Tenure not
 *   set".
 * @property beforeTracking "Includes 36 EMIs paid before tracking", or null when there are none.
 * @property next the schedule's next EMI, which can be confirmed early or skipped, or null.
 * @property setUpSchedule whether "Set up EMI schedule" is offered ([LoanDetailRead.canSetUpSchedule]).
 * @property facts the facts island, in order; a fact the loan does not have is left out.
 * @property emis the newest EMIs as ledger entries, newest first, for the screen to draw as rows.
 * @property earlier "and 12 earlier" when the loan has more EMIs than are listed, else null.
 * @property converted the purchases converted into this loan, for the screen to draw as rows.
 * @property menu what the overflow offers.
 */
internal data class LoanDetailModel(
    val title: String,
    val subtitle: String?,
    val amount: RowAmount,
    val chips: List<RowBadge>,
    val meter: ProgressMeterModel?,
    val progress: String,
    val beforeTracking: String?,
    val next: NextEmi?,
    val setUpSchedule: Boolean,
    val facts: List<LoanDetailFact>,
    val emis: List<LedgerEntry.Single>,
    val earlier: String?,
    val converted: List<LedgerEntry.Single>,
    val menu: LoanMenu,
)

/**
 * The words and facts of the loan detail (plan FD13). Pure: it chooses words for what core read. **It does no EMI
 * arithmetic**: the counts, the amount left, the last EMI date and the meter's share are `LoanProgress`, drawn as they
 * are.
 *
 * **Each thing is said once** (TalkBack speaks the header, each chip and each row as one unit): the title is the
 * display name and the subtitle adds only what the title does not say; the status is one chip; the progress line is
 * one string.
 */
internal object LoanDetailMapper {
    private const val SEPARATOR = " · "
    private const val BPS_PER_PERCENT = 100

    /** The detail screen's model for [read]. */
    fun model(
        read: LoanDetailRead,
        texts: LoanTexts,
        words: LoanDetailWords,
    ): LoanDetailModel {
        val loan = read.detail.loan
        val progress = read.detail.progress
        return LoanDetailModel(
            title = loan.displayName,
            subtitle = subtitle(loan, words),
            amount = RowAmount(loan.emiAmount, MoneySemantic.Expense, caption = words.lines.perMonth),
            chips = chips(read, texts),
            meter = meter(read, texts),
            progress = progressLine(read, words),
            beforeTracking = progress.beforeTracking.takeIf { it > 0 }?.let(words.lines.beforeTracking),
            next = next(read, words),
            setUpSchedule = read.canSetUpSchedule,
            facts = facts(read, words),
            emis = read.emis,
            earlier = (read.detail.emiCount - read.detail.emis.size).takeIf { it > 0 }?.let(words.lines.earlier),
            converted = read.converted,
            menu =
                LoanMenu(
                    canClose = !loan.isClosed,
                    canReopen = loan.isClosed,
                    suggestClose = !loan.isClosed && progress.allPaid,
                ),
        )
    }

    /** The lender and the last four digits; each only if the title does not already say it. */
    private fun subtitle(
        loan: Loan,
        words: LoanDetailWords,
    ): String? =
        listOfNotNull(
            loan.lender.takeIf { loan.name != null },
            loan.accountFragment?.let(words.values.fragment),
        ).takeIf { it.isNotEmpty() }?.joinToString(" ")

    private fun chips(
        read: LoanDetailRead,
        texts: LoanTexts,
    ): List<RowBadge> =
        when {
            read.detail.loan.isClosed -> listOf(RowBadge(texts.status.closed, MoneyTone.Neutral))
            read.detail.progress.allPaid -> listOf(RowBadge(texts.status.allPaid, MoneyTone.Positive))
            else -> emptyList()
        }

    /** A plain bar when the tenure is known, else none: with no tenure there is nothing to fill towards. */
    private fun meter(
        read: LoanDetailRead,
        texts: LoanTexts,
    ): ProgressMeterModel? {
        val progress = read.detail.progress
        val bps = progress.progressBps ?: return null
        return ProgressMeterModel(
            verifiedBps = bps,
            unverifiedBps = 0,
            thresholdBps = null,
            tone = if (progress.allPaid) MoneyTone.Positive else MoneyTone.Neutral,
            label = texts.row.meterLabel(bps / BPS_PER_PERCENT),
        )
    }

    /** What is left is left out once it is nothing (the pill says "All paid"). */
    private fun progressLine(
        read: LoanDetailRead,
        words: LoanDetailWords,
    ): String {
        val progress = read.detail.progress
        val tenure = read.detail.loan.tenureMonths
        val last = progress.lastEmiDate
        return if (tenure == null || last == null) {
            listOf(words.progress.paid(progress.paidCount), words.progress.tenureNotSet).joinToString(SEPARATOR)
        } else {
            listOfNotNull(
                words.progress.paidOf(progress.paidCount, tenure),
                progress.leftToPay?.takeIf { it.value > 0 }?.let { words.progress.left(PaiseFormat.format(it)) },
                words.progress.lastEmi(words.dates.monthYear(last)),
            ).joinToString(SEPARATOR)
        }
    }

    /** The schedule's next date, for an open loan only: a closed loan has no running schedule. */
    private fun next(
        read: LoanDetailRead,
        words: LoanDetailWords,
    ): NextEmi? =
        read.schedule
            ?.nextDue
            ?.takeUnless { read.detail.loan.isClosed }
            ?.let { NextEmi(it, words.lines.nextEmi(words.dates.day(it))) }

    private fun facts(
        read: LoanDetailRead,
        words: LoanDetailWords,
    ): List<LoanDetailFact> {
        val loan = read.detail.loan
        val labels = words.labels
        val values = words.values
        return listOfNotNull(
            LoanDetailFact(labels.lender, loan.lender),
            loan.principal?.let { LoanDetailFact(labels.principal, PaiseFormat.format(it)) },
            loan.interestRateBps?.let { LoanDetailFact(labels.rate, values.rate(RateText.format(it))) },
            LoanDetailFact(labels.firstEmi, words.dates.day(loan.firstEmiDate)),
            loan.tenureMonths?.let { LoanDetailFact(labels.tenure, values.tenure(it)) },
            read.schedule?.rule?.let { rule ->
                val account = read.names.accounts[rule.accountId] ?: values.unknownAccount
                LoanDetailFact(labels.schedule, values.schedule(account, values.mode(rule.mode)))
            },
        )
    }
}
