package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.common.RowGlyph
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.loan.LoanLists
import dev.imagh.pft.ledger.loan.LoanSummary
import dev.imagh.pft.money.PaiseFormat

private const val BPS_PER_PERCENT = 100

/**
 * Everything loan-specific about drawing a loan in the shared list (plan FD13): which words, which pill, which
 * meter and which figure. `EntityListScreen` stays ignorant of loans; this is the only place that knows (the same
 * split as `RecurringRowMapper` and `BudgetRowMapper`). It does no arithmetic on EMIs: the counts, the amount left
 * and the meter's share are core's `LoanProgress`, drawn as they are.
 *
 * **Each thing is said once** (TalkBack speaks a row as one unit): the name is the title only; the EMI and the paid
 * count are the second line; the amount left is the figure; a pill says the status and no other line repeats it;
 * the meter says only its percentage; the glyph is silent.
 *
 * Order is not decided here: core's `LoanOverview.lists` already sorts each section by name ignoring case, then
 * id.
 */
internal object LoanRowMapper {
    /** Keys a loan's row apart from every other row; a loan is in one section at a time, so both rows share it. */
    private const val KEY = "loan:"

    /**
     * An open loan: its name, "₹25,000.00 a month · 38 of 240 paid" (or "· 2 paid" with no tenure), a meter and the
     * amount left to pay when the tenure is known, and an "All paid" pill when every EMI is paid (the loan stays
     * open until the user closes it). An all-paid loan has nothing left, so it shows no figure.
     *
     * @param onClick opens the loan's detail, or null for a row that is not tappable.
     */
    fun openRow(
        summary: LoanSummary,
        texts: LoanTexts,
        onClick: (() -> Unit)?,
    ): EntityRow {
        val progress = summary.progress
        val left = progress.leftToPay?.takeIf { it.value > 0 }
        return row(
            summary,
            texts,
            onClick,
            trailing = left?.let { RowAmount(it, MoneySemantic.Balance, caption = texts.leftToPay) },
            badge = RowBadge(texts.status.allPaid, MoneyTone.Positive).takeIf { progress.allPaid },
        )
    }

    /**
     * A closed loan (the collapsed section): the same second line and meter, a "Closed" pill, and **no figure**:
     * closing cancels the schedule, so nothing is left to pay.
     *
     * @param onClick opens the loan's detail, or null for a row that is not tappable.
     */
    fun closedRow(
        summary: LoanSummary,
        texts: LoanTexts,
        onClick: (() -> Unit)?,
    ): EntityRow =
        row(summary, texts, onClick, trailing = null, badge = RowBadge(texts.status.closed, MoneyTone.Neutral))

    /**
     * The screen's subtitle: "3 open" (an "All paid" loan is still open), "0 open" when every loan is closed, and
     * "None yet" only when there are no loans at all.
     */
    fun subtitle(
        lists: LoanLists,
        texts: LoanTexts,
    ): String = if (lists.open.isEmpty() && lists.closed.isEmpty()) texts.noneYet else texts.openCount(lists.open.size)

    private fun row(
        summary: LoanSummary,
        texts: LoanTexts,
        onClick: (() -> Unit)?,
        trailing: RowAmount?,
        badge: RowBadge?,
    ): EntityRow =
        EntityRow(
            key = KEY + summary.loan.meta.id.value,
            title = summary.loan.displayName,
            supporting = supporting(summary, texts),
            glyph = RowGlyph(GlyphSource.Symbol(PftSymbol.ACCOUNT_BALANCE), CategoryColour.BLUE.key, label = null),
            onClick = onClick,
            trailing = trailing,
            progress = meter(summary, texts),
            badge = badge,
        )

    /** "₹25,000.00 a month · 38 of 240 paid", or "₹25,000.00 a month · 2 paid" when the tenure is not known. */
    private fun supporting(
        summary: LoanSummary,
        texts: LoanTexts,
    ): String {
        val tenure = summary.loan.tenureMonths
        val paid = summary.progress.paidCount
        return listOf(
            texts.row.aMonth(PaiseFormat.format(summary.loan.emiAmount)),
            if (tenure == null) texts.row.paid(paid) else texts.row.paidOf(paid, tenure),
        ).joinToString(RecurringRowMapper.SEPARATOR)
    }

    /** A plain bar (no tick) when the tenure is known, else none: with no tenure there is nothing to fill towards. */
    private fun meter(
        summary: LoanSummary,
        texts: LoanTexts,
    ): ProgressMeterModel? {
        val bps = summary.progress.progressBps ?: return null
        return ProgressMeterModel(
            verifiedBps = bps,
            unverifiedBps = 0,
            thresholdBps = null,
            tone = if (summary.progress.allPaid) MoneyTone.Positive else MoneyTone.Neutral,
            label = texts.row.meterLabel(bps / BPS_PER_PERCENT),
        )
    }
}
