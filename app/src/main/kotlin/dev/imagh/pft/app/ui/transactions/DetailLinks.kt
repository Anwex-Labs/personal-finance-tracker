package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId

/**
 * A link the user asked the transaction detail to make: what to link the transaction to, and how.
 * [TransactionDetailViewModel.link] is the one path for every kind.
 */
internal sealed interface DetailLink {
    /** The action this link is: the detail must offer it, and a failure is reported as it. */
    val action: EntityAction

    /**
     * A link to a loan, as one of its EMIs or as the purchase it paid for.
     *
     * @property pick which of the two the picker was for.
     * @property id the loan's id: the picker's choice, but still untrusted text that core judges.
     */
    data class Loan(
        val pick: LoanPick,
        val id: String,
    ) : DetailLink {
        override val action: EntityAction get() = pick.action
    }
}

/**
 * The kind of link [TransactionDetailViewModel.unlink] clears.
 *
 * @property action the action a failure is reported as.
 */
internal enum class LinkKind(
    val action: EntityAction,
) {
    /** The transaction's loan link, an EMI's or a conversion's. */
    LOAN(EntityAction.UNLINK_LOAN),
}

/** The overflow action that opens the loan picker for this pick. */
internal val LoanPick.action: EntityAction
    get() =
        when (this) {
            LoanPick.Link -> EntityAction.LINK_LOAN
            LoanPick.Convert -> EntityAction.CONVERT
        }

/**
 * The detail screen's way to everything a transaction can be linked to. One class so [DetailStore] stays within the
 * constructor-size limit. It only picks the write that a [DetailLink] or [LinkKind] names; core validates it, and
 * nothing here logs.
 *
 * @property loans the loan fact, the loans to pick from and the loan writes.
 */
internal class DetailLinks(
    val loans: DetailLoans,
) {
    /** Links [transaction] as [target] says (audited). */
    suspend fun link(
        transaction: TransactionId,
        target: DetailLink,
    ) {
        when (target) {
            is DetailLink.Loan ->
                when (target.pick) {
                    LoanPick.Link -> loans.link(transaction, LoanId(target.id))
                    LoanPick.Convert -> loans.convert(transaction, LoanId(target.id))
                }
        }
    }

    /** Clears [transaction]'s link of [kind] (audited). */
    suspend fun unlink(
        transaction: TransactionId,
        kind: LinkKind,
    ) {
        when (kind) {
            LinkKind.LOAN -> loans.unlink(transaction)
        }
    }
}
