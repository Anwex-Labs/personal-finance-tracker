package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

/**
 * [filledFrom], the part of the transaction form's rules that decides which types an edit may switch to (slice F7a,
 * plan FD5): pure JVM, over hand-built stored transactions.
 */
class TransactionEditRulesTest {
    private fun opened(
        type: TransactionType = TransactionType.EXPENSE,
        loanId: LoanId? = null,
        convertedInto: LoanId? = null,
    ): TransactionEditUiState {
        val direction = if (type == TransactionType.INCOME) Direction.IN else Direction.OUT
        val transaction =
            EntryFixtures.txn(
                type = type,
                direction = direction,
                loanId = loanId,
                neutralisedByLoanId = convertedInto,
            )
        return TransactionEditUiState().filledFrom(
            StoredTransaction(transaction, listOf(EntryFixtures.line()), groupId = null, toAccountId = null),
            ZoneOffset.UTC,
        )
    }

    @Test
    fun `an unlinked expense can be switched to income and an unlinked income back`() {
        opened().typeOptions shouldBe listOf(TransactionType.EXPENSE, TransactionType.INCOME)
        opened(TransactionType.INCOME).typeOptions shouldBe listOf(TransactionType.EXPENSE, TransactionType.INCOME)
    }

    @Test
    fun `an expense that is an EMI of a loan cannot be switched to income`() {
        opened(loanId = LoanId("l-home")).typeOptions shouldBe listOf(TransactionType.EXPENSE)
    }

    @Test
    fun `an expense converted into a loan cannot be switched to income`() {
        opened(convertedInto = LoanId("l-phone")).typeOptions shouldBe listOf(TransactionType.EXPENSE)
    }
}
