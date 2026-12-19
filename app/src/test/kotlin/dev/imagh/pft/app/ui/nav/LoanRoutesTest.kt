package dev.imagh.pft.app.ui.nav

import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The loan form's route builder (slice F7a, plan FD13): a new loan, an edit by id, schedule mode, and the purchase to
 * convert (`convert=<transactionId>`). The arguments arrive as untrusted text, so each value is encoded and nothing in
 * one can add or end an argument.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanRoutesTest {
    @Test
    fun `the form is for a new loan, for a loan by id, in schedule mode, and for converting a purchase`() {
        loanEdit() shouldBe "loans/edit"
        loanEdit("l-1") shouldBe "loans/edit?id=l-1"
        loanEdit("l-1", schedule = true) shouldBe "loans/edit?id=l-1&schedule=1"
        loanEdit(convert = "t-1") shouldBe "loans/edit?convert=t-1"
        Routes.LOAN_EDIT shouldBe "loans/edit?id={id}&schedule={schedule}&convert={convert}"
    }

    @Test
    fun `a loan being edited never converts, so the purchase is dropped when an id is given`() {
        loanEdit("l-1", convert = "t-1") shouldBe "loans/edit?id=l-1"
        loanEdit("l-1", schedule = true, convert = "t-1") shouldBe "loans/edit?id=l-1&schedule=1"
    }

    @Test
    fun `a purchase id is encoded, so nothing in it can add or end an argument`() {
        loanEdit(convert = "a b&id=x#y") shouldBe "loans/edit?convert=a%20b%26id%3Dx%23y"
    }
}
