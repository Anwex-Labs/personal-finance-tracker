package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.OLDEST_FIRST
import dev.imagh.pft.app.ui.common.entryOf
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry

/** The audit `entityType` of a loan's rows (`Loan.auditType`). */
private const val LOAN = "loan"

/** The audit columns this history reads. */
private const val LENDER = "lender"
private const val NAME = "name"
private const val ACCOUNT_FRAGMENT = "account_fragment"
private const val EMI_AMOUNT = "emi_amount"
private const val FIRST_EMI_DATE = "first_emi_date"
private const val TENURE_MONTHS = "tenure_months"
private const val EMIS_BEFORE_TRACKING = "emis_before_tracking"
private const val PRINCIPAL = "principal"
private const val INTEREST_RATE_BPS = "interest_rate_bps"
private const val CLOSED_ON = "closed_on"

/**
 * Turns the audit rows of one loan into labelled history (slice F F6d, plan FD14): a pure function of the rows, the
 * resolved names and the words, so it needs no database and no resources. It mirrors [BudgetHistoryMapper].
 *
 * - **Entries.** One per audit row of the loan, **newest first** (sorted by time and then by entry id, so the order
 *   never depends on how the rows were handed in). A row is "Created" (with what the loan was created with),
 *   "Edited" (a line for each of the lender, the name, the EMI, the tenure, the principal, the rate and the loan
 *   account that changed, in that order), "Closed", "Reopened", "Deleted" or "Restored". An update that changes
 *   nothing the user can see is **not an entry**.
 * - **Closed and reopened.** Closing and reopening are audited updates of `closed_on` alone: the column going from
 *   no day to a day is "Closed", from a day to no day is "Reopened". The day itself is not repeated, the entry's own
 *   time says when.
 * - **Never raw.** A value that is not set reads as the none word and one that does not read (an amount, a number,
 *   a rate, a day or a digit string) as the unknown word, so no raw stored text and no column name is ever drawn. The
 *   first EMI date and the EMIs paid before tracking are fixed once a loan is added, so they appear only in
 *   "Created".
 * - **Names, never ids.** A user or device with no name in [HistoryNames] reads as the unknown word.
 *
 * Nothing is logged.
 */
internal object LoanHistoryMapper {
    /**
     * Every record [entries] point at, so the caller reads their names (and nothing more): the users and devices
     * only, a loan's rows naming no account, category or tag.
     */
    fun referencedIds(entries: List<AuditEntry>): HistoryRefs =
        HistoryRefs(
            accounts = emptySet(),
            categories = emptySet(),
            tags = emptySet(),
            users = entries.map { it.userId }.toSet(),
            devices = entries.map { it.deviceId }.toSet(),
        )

    /**
     * The history of [entries], newest first.
     *
     * @param entries the audit rows of the loan, in any order.
     * @param names the names the rows point at.
     * @param texts the words.
     */
    fun toHistory(
        entries: List<AuditEntry>,
        names: HistoryNames,
        texts: LoanHistoryTexts,
    ): List<HistoryEntry> {
        val rendering = LoanRendering(texts)
        return entries
            .filter { it.entityType == LOAN }
            .sortedWith(OLDEST_FIRST)
            .mapNotNull { row ->
                rendering.shown(row)?.let { (title, lines) ->
                    names.entryOf(row, title, lines, texts.moment, texts.values.unknown)
                }
            }.asReversed()
    }
}

/** A history entry before its byline and time: the title and the change lines. */
private typealias Shown = Pair<String, List<String>>

/** The lines and titles of loan rows, over [texts]. */
private class LoanRendering(
    private val texts: LoanHistoryTexts,
) {
    private val values = LoanValueRendering(texts)

    fun shown(row: AuditEntry): Shown? =
        when (row.action) {
            AuditAction.CREATE -> Shown(texts.titles.created, createdLines(row))
            AuditAction.UPDATE -> updated(row)
            AuditAction.DELETE -> Shown(texts.titles.deleted, emptyList())
            AuditAction.RESTORE -> Shown(texts.titles.restored, emptyList())
            // A loan is closed, never archived (`Loan`), so these rows are not written for one.
            AuditAction.ARCHIVE, AuditAction.UNARCHIVE -> null
        }

    /** "Created", with each part the loan was created with (a part that is not set is not written). */
    private fun createdLines(row: AuditEntry): List<String> {
        val label = texts.labels
        val terms = texts.terms
        val fact = texts.phrases.fact
        // Zero is the usual case and says nothing.
        val noEarlierEmis = row.changes[EMIS_BEFORE_TRACKING]?.new == "0"

        fun fact(
            column: String,
            title: String,
            value: (String?) -> String,
        ) = row.changes[column]?.let { fact(title, value(it.new)) }
        return listOfNotNull(
            fact(LENDER, label.lender, values::text),
            fact(NAME, label.name, values::text),
            fact(EMI_AMOUNT, terms.emi, values::money),
            fact(TENURE_MONTHS, terms.tenure, values::tenure),
            fact(PRINCIPAL, terms.principal, values::money),
            fact(INTEREST_RATE_BPS, terms.rate, values::rate),
            fact(FIRST_EMI_DATE, terms.firstEmi, values::day),
            fact(EMIS_BEFORE_TRACKING, terms.emisPaid, values::count).takeUnless { noEarlierEmis },
            fact(ACCOUNT_FRAGMENT, label.account, values::fragment),
        )
    }

    /** "Closed" or "Reopened" for a row that sets or clears `closed_on`, else "Edited"; null when nothing shows. */
    private fun updated(row: AuditEntry): Shown? {
        val lines = editedLines(row)
        val closed = row.changes[CLOSED_ON]
        return when {
            closed != null -> Shown(if (closed.new != null) texts.titles.closed else texts.titles.reopened, lines)
            lines.isNotEmpty() -> Shown(texts.titles.edited, lines)
            else -> null
        }
    }

    /** A line for each editable field the row changed, in a fixed order. */
    private fun editedLines(row: AuditEntry): List<String> {
        val label = texts.labels
        val terms = texts.terms
        val change = texts.phrases.change

        fun change(
            column: String,
            title: String,
            old: (String?) -> String,
            new: (String?) -> String = old,
        ) = row.changes[column]?.let { change(title, old(it.old), new(it.new)) }
        return listOfNotNull(
            change(LENDER, label.lender, values::text),
            change(NAME, label.name, values::text),
            change(EMI_AMOUNT, terms.emi, values::money),
            // "Tenure 240 → 228 months": the unit once, after the new value.
            change(TENURE_MONTHS, terms.tenure, values::tenureNumber, values::tenure),
            change(PRINCIPAL, terms.principal, values::money),
            change(INTEREST_RATE_BPS, terms.rate, values::rate),
            change(ACCOUNT_FRAGMENT, label.account, values::fragment),
        )
    }
}
