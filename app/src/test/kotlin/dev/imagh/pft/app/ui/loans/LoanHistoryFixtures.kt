package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Hand-built audit rows of a loan and English words for the loan history mapper's tests. Fake data only. */
internal object LoanHistoryFixtures {
    const val LOAN = "l-1"

    /** A row about the loan; [changes] are given as `field to (old, new)`. */
    fun loan(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ): AuditEntry = HistoryFixtures.entry(id, at, "loan" to LOAN, action, *changes)

    /** The row that creates a loan with every part the service writes (a null part is not written). */
    fun created(
        id: String = "e1",
        at: String = "2026-11-01T06:00:00Z",
    ) = loan(
        id,
        at,
        AuditAction.CREATE,
        "lender" to (null to "HDFC Bank"),
        "name" to (null to "Home loan"),
        "account_fragment" to (null to "4321"),
        "emi_amount" to (null to "2450000"),
        "first_emi_date" to (null to "2023-01-05"),
        "tenure_months" to (null to "240"),
        "emis_before_tracking" to (null to "36"),
        "principal" to (null to "500000000"),
        "interest_rate_bps" to (null to "855"),
    )

    /** A row of a kind the loan history does not show, with the loan's id. */
    fun otherKind(
        id: String,
        at: String,
    ): AuditEntry = HistoryFixtures.entry(id, at, "category" to LOAN, AuditAction.UPDATE, "name" to ("A" to "B"))

    val names: HistoryNames = HistoryFixtures.names

    private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneOffset.UTC)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

    val texts =
        LoanHistoryTexts(
            titles = LoanHistoryTitles("Created", "Edited", "Closed", "Reopened", "Deleted", "Restored"),
            labels = LoanHistoryLabels(lender = "Lender", name = "Name", account = "Loan account"),
            terms =
                LoanHistoryTermLabels(
                    emi = "EMI",
                    tenure = "Tenure",
                    principal = "Principal",
                    rate = "Interest rate",
                    firstEmi = "First EMI",
                    emisPaid = "EMIs already paid",
                ),
            values =
                LoanHistoryValues(
                    unknown = "unknown",
                    none = "none",
                    months = { if (it == 1) "1 month" else "$it months" },
                    percent = { "$it%" },
                    day = { dayFormat.format(it) },
                    fragment = { "··$it" },
                ),
            phrases =
                LoanHistoryPhrases(
                    change = { label, from, to -> "$label $from → $to" },
                    fact = { label, value -> "$label $value" },
                ),
            moment =
                MomentWords(
                    date = { timeFormat.format(it) },
                    time = { timeFormat.format(it) },
                    byline = { user, device -> "by $user on $device" },
                ),
        )
}
