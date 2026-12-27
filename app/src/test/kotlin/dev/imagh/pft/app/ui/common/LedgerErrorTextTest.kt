package dev.imagh.pft.app.ui.common

import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The words of [formMessageRes] (slice F7a): the two answers a stale transaction detail gets from the loan links, each
 * a fixed sentence (the same text as core's error, but never read from it, so no exception text can reach the screen).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LedgerErrorTextTest {
    private fun text(error: LedgerError): String? =
        error.formMessageRes()?.let {
            ApplicationProvider.getApplicationContext<android.app.Application>().getString(
                it,
            )
        }

    @Test
    fun `a linked transaction is told to unlink first, and an income that only an expense can be linked`() {
        text(LedgerError.LoanLinked()) shouldBe "Unlink it from its loan first"
        text(LedgerError.NotLinkable()) shouldBe "Only an expense can be linked to a loan"
    }

    @Test
    fun `a goal contribution is told to be removed from its goal first`() {
        text(LedgerError.GoalLinked()) shouldBe "Remove it from its goal first"
    }
}
