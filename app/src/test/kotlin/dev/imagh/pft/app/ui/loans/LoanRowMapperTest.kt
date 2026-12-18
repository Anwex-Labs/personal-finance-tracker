package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.summary
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.loan.LoanLists
import dev.imagh.pft.ledger.loan.LoanSummary
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * [LoanRowMapper] (slice F6a, plan FD13): what an open and a closed loan look like as rows of the shared list.
 * Pure over hand-built loans and progress, with plain English words standing in for the string resources (the real
 * wording is pinned by `LoanTextsTest` and the flow test). The mapper does no arithmetic of its own on EMIs: it
 * draws core's `LoanProgress`.
 */
class LoanRowMapperTest {
    private val texts =
        LoanTexts(
            row =
                RowWords(
                    aMonth = { "$it a month" },
                    paidOf = { paid, tenure -> "$paid of $tenure paid" },
                    paid = { "$it paid" },
                    meterLabel = { "Progress $it%" },
                ),
            status = StatusWords(allPaid = "All paid", closed = "Closed"),
            openCount = { "$it open" },
            noneYet = "None yet",
            leftToPay = "left to pay",
        )

    private fun open(
        summary: LoanSummary,
        onClick: (() -> Unit)? = {},
    ) = LoanRowMapper.openRow(summary, texts, onClick)

    private fun closed(
        summary: LoanSummary,
        onClick: (() -> Unit)? = {},
    ) = LoanRowMapper.closedRow(summary, texts, onClick)

    // ---- open loans ----

    @Test
    fun `an open loan with a tenure reads its name, EMI and paid of tenure, with a meter and what is left`() {
        val row = open(summary(loan(name = "Home loan"), paid = 38))

        row.title shouldBe "Home loan"
        row.supporting shouldBe "₹25,000.00 a month · 38 of 240 paid"
        row.trailing shouldBe RowAmount(Paise(25_000_00L * 202), MoneySemantic.Balance, caption = "left to pay")
        row.progress!!.verifiedBps shouldBe 1_583
        row.progress!!.unverifiedBps shouldBe 0
        row.badge shouldBe null
        row.onClick shouldNotBe null
    }

    @Test
    fun `a loan with no tenure reads only how many are paid, with no meter and nothing left to pay`() {
        val row = open(summary(loan(name = "Car loan", rupees = 9_500, tenure = null), paid = 2))

        row.supporting shouldBe "₹9,500.00 a month · 2 paid"
        row.progress shouldBe null
        row.trailing shouldBe null
        row.badge shouldBe null
    }

    @Test
    fun `a loan with a tenure but nothing paid yet says 0 of the tenure`() {
        val row = open(summary(loan(tenure = 12), paid = 0))

        row.supporting shouldBe "₹25,000.00 a month · 0 of 12 paid"
        row.progress!!.verifiedBps shouldBe 0
    }

    @Test
    fun `a loan whose EMIs are all paid has an All paid pill, a full meter and nothing left to pay`() {
        val row = open(summary(loan(name = "iPhone EMI", rupees = 4_500, tenure = 12), paid = 12))

        row.badge!!.label shouldBe "All paid"
        row.badge!!.tone shouldBe MoneyTone.Positive
        row.supporting shouldBe "₹4,500.00 a month · 12 of 12 paid"
        row.progress!!.verifiedBps shouldBe 10_000
        row.trailing shouldBe null
    }

    @Test
    fun `one EMI short of the tenure is not all paid`() {
        val row = open(summary(loan(tenure = 12), paid = 11))

        row.badge shouldBe null
        row.trailing shouldBe RowAmount(Paise(2_500_000), MoneySemantic.Balance, caption = "left to pay")
    }

    @Test
    fun `more EMIs than the tenure still count as all paid and read the real count`() {
        val row = open(summary(loan(tenure = 12), paid = 13))

        row.badge!!.label shouldBe "All paid"
        row.supporting shouldBe "₹25,000.00 a month · 13 of 12 paid"
        row.trailing shouldBe null
    }

    @Test
    fun `the meter has no threshold tick, no unverified part and says its percentage in words`() {
        val meter = open(summary(loan(tenure = 240), paid = 38)).progress!!

        meter.thresholdBps shouldBe null
        meter.unverifiedBps shouldBe 0
        meter.label shouldBe "Progress 15%"
        meter.tone shouldBe MoneyTone.Neutral
    }

    @Test
    fun `the meter of an all paid loan is positive and a percentage rounds down`() {
        open(summary(loan(tenure = 12), paid = 12)).progress!!.tone shouldBe MoneyTone.Positive
        open(summary(loan(tenure = 3), paid = 2)).progress!!.label shouldBe "Progress 66%"
    }

    @Test
    fun `a loan with no name is titled by its lender`() {
        open(summary(loan(name = null, lender = "Axis Bank"))).title shouldBe "Axis Bank"
    }

    @Test
    fun `a row that is not tappable has no click`() {
        open(summary(), onClick = null).onClick shouldBe null
    }

    @Test
    fun `the glyph is the silent bank symbol`() {
        val glyph = open(summary()).glyph!!

        glyph.source shouldBe GlyphSource.Symbol(PftSymbol.ACCOUNT_BALANCE)
        glyph.label shouldBe null
    }

    @Test
    fun `a row's key is its loan's, the same open or closed, and differs between loans`() {
        val a = open(summary(loan(name = "A")))
        val b = open(summary(loan(name = "B")))

        a.key shouldNotBe b.key
        closed(summary(loan(name = "A"))).key shouldBe a.key
    }

    // ---- closed loans ----

    @Test
    fun `a closed loan has a Closed pill, keeps its meter and shows nothing left to pay`() {
        val laptop = loan(name = "Laptop EMI", rupees = 4_200, tenure = 12, closedOn = LocalDate.of(2026, 11, 1))
        val row = closed(summary(laptop, paid = 12))

        row.title shouldBe "Laptop EMI"
        row.badge!!.label shouldBe "Closed"
        row.badge!!.tone shouldBe MoneyTone.Neutral
        row.supporting shouldBe "₹4,200.00 a month · 12 of 12 paid"
        row.progress!!.verifiedBps shouldBe 10_000
        row.trailing shouldBe null
    }

    @Test
    fun `a closed loan part way through still shows no amount left, because closing ends the schedule`() {
        val row = closed(summary(loan(tenure = 240, closedOn = LocalDate.of(2026, 11, 1)), paid = 38))

        row.trailing shouldBe null
        row.supporting shouldBe "₹25,000.00 a month · 38 of 240 paid"
        row.badge!!.label shouldBe "Closed"
        row.progress!!.verifiedBps shouldBe 1_583
    }

    @Test
    fun `a closed loan with no tenure has no meter`() {
        closed(summary(loan(tenure = null, closedOn = LocalDate.of(2026, 11, 1)), paid = 4)).progress shouldBe null
    }

    // ---- speech: each thing once ----

    @Test
    fun `a row says its name, paid state and amounts once across everything TalkBack reads`() {
        val row = open(summary(loan(name = "Home loan"), paid = 38))
        val spoken =
            listOfNotNull(row.title, row.badge?.label, row.supporting, row.progress?.label) +
                // the trailing figure is spoken by MoneyText, as its formatted amount
                PaiseFormat.format(row.trailing!!.amount)

        fun count(part: String) =
            Regex
                .escape(part)
                .toRegex()
                .findAll(spoken.joinToString(" | "))
                .count()

        count("Home loan") shouldBe 1
        count("38 of 240 paid") shouldBe 1
        count("₹25,000.00") shouldBe 1
        count("₹50,50,000.00") shouldBe 1
        row.trailing!!.amount shouldBe Paise(505_000_000)
    }

    // ---- the subtitle ----

    @Test
    fun `the subtitle counts open loans, All paid ones included`() {
        val lists = LoanLists(open = listOf(summary(), summary(loan(name = "B"), paid = 240)), closed = emptyList())

        LoanRowMapper.subtitle(lists, texts) shouldBe "2 open"
    }

    @Test
    fun `the subtitle says None yet only when there are no loans at all`() {
        LoanRowMapper.subtitle(LoanLists(emptyList(), emptyList()), texts) shouldBe "None yet"
        LoanRowMapper.subtitle(
            LoanLists(emptyList(), listOf(summary(loan(closedOn = LocalDate.of(2026, 11, 1))))),
            texts,
        ) shouldBe "0 open"
    }
}
