package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.loans.LoanFixtures.emiRule
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.read
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [LoanDetailMapper] (slice F6c, plan FD13): the words, figures and facts of a loan's detail. Pure over hand-built
 * reads, with plain English stand-ins for the string resources (the real wording is pinned by
 * `LoanDetailTextsTest`). The mapper does no EMI arithmetic: the counts, the amount left and the meter's share are
 * core's `LoanProgress`, drawn as they are.
 */
class LoanDetailMapperTest {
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

    private fun month(date: LocalDate) = "${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${date.year}"

    private val words =
        LoanDetailWords(
            labels =
                LoanFactLabels(
                    lender = "Lender",
                    principal = "Principal",
                    rate = "Interest rate",
                    firstEmi = "First EMI",
                    tenure = "Tenure",
                    schedule = "Schedule",
                ),
            progress =
                ProgressWords(
                    paidOf = { paid, tenure -> "$paid of $tenure EMIs paid" },
                    paid = { "$it EMIs paid" },
                    left = { "$it left" },
                    lastEmi = { "last EMI $it" },
                    tenureNotSet = "Tenure not set",
                ),
            lines =
                LineWords(
                    perMonth = "a month",
                    beforeTracking = { "Includes $it EMIs paid before tracking" },
                    nextEmi = { "Next EMI $it" },
                    earlier = { "and $it earlier" },
                ),
            values =
                LoanFactValues(
                    tenure = { "$it months" },
                    rate = { "$it%" },
                    schedule = { account, mode -> "Pays from $account · $mode" },
                    mode = { if (it == RuleMode.AUTO) "adds automatically" else "asks you" },
                    fragment = { "··$it" },
                    unknownAccount = "Unknown",
                ),
            dates = DateWords(day = { "${it.dayOfMonth} ${month(it)}" }, monthYear = ::month),
        )

    private val today = LocalDate.of(2026, 12, 8)

    private fun model(read: LoanDetailRead) = LoanDetailMapper.model(read, texts, words)

    // ---- the header ----

    @Test
    fun `the title is the display name and the subtitle the lender and the last four digits of the account`() {
        val model = model(read(loan(name = "Home loan", lender = "HDFC Bank", fragment = "1234")))

        model.title shouldBe "Home loan"
        model.subtitle shouldBe "HDFC Bank ··1234"
    }

    @Test
    fun `a named loan with no account digits has the lender alone as its subtitle`() {
        model(read(loan(name = "Home loan", lender = "HDFC Bank"))).subtitle shouldBe "HDFC Bank"
    }

    @Test
    fun `a loan with no name is titled by its lender, which the subtitle does not say again`() {
        val withDigits = model(read(loan(name = null, lender = "HDFC Bank", fragment = "1234")))
        withDigits.title shouldBe "HDFC Bank"
        withDigits.subtitle shouldBe "··1234"

        model(read(loan(name = null, lender = "HDFC Bank"))).subtitle shouldBe null
    }

    @Test
    fun `the hero is the EMI as a magnitude with a month caption`() {
        model(read(loan(rupees = 25_000))).amount shouldBe
            RowAmount(Paise(2_500_000), MoneySemantic.Expense, caption = "a month")
    }

    // ---- progress ----

    @Test
    fun `a loan with a tenure says how many EMIs are paid, what is left and when the last one falls`() {
        val model = model(read(loan(rupees = 25_000, tenure = 240), paid = 38))

        model.progress shouldBe "38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042"
        model.meter!!.verifiedBps shouldBe 1_583
        model.meter!!.label shouldBe "Progress 15%"
    }

    @Test
    fun `a loan with no tenure says how many EMIs are paid and that the tenure is not set, with no meter`() {
        val model = model(read(loan(tenure = null), paid = 2))

        model.progress shouldBe "2 EMIs paid · Tenure not set"
        model.meter shouldBe null
    }

    @Test
    fun `an all paid loan leaves out what is left, which is nothing, and has a full positive meter`() {
        val model = model(read(loan(tenure = 12), paid = 12))

        model.progress shouldBe "12 of 12 EMIs paid · last EMI Dec 2023"
        model.meter!!.verifiedBps shouldBe 10_000
        model.meter!!.tone shouldBe MoneyTone.Positive
    }

    @Test
    fun `an open loan's meter is neutral`() {
        model(read(loan(tenure = 240), paid = 38)).meter!!.tone shouldBe MoneyTone.Neutral
    }

    @Test
    fun `EMIs paid before tracking are said only when there are some`() {
        model(read(loan(before = 36), paid = 38)).beforeTracking shouldBe "Includes 36 EMIs paid before tracking"
        model(read(loan(before = 0), paid = 2)).beforeTracking shouldBe null
    }

    // ---- status and what the loan can do ----

    @Test
    fun `an open loan has no status pill, an all paid one says so and a closed one says closed`() {
        model(read(loan(tenure = 240), paid = 38)).chips shouldBe emptyList()
        model(read(loan(tenure = 12), paid = 12)).chips shouldBe listOf(RowBadge("All paid", MoneyTone.Positive))
        model(read(loan(closedOn = today), paid = 38)).chips shouldBe listOf(RowBadge("Closed", MoneyTone.Neutral))
    }

    @Test
    fun `a closed loan that was all paid says closed alone`() {
        model(read(loan(tenure = 12, closedOn = today), paid = 12)).chips shouldBe
            listOf(RowBadge("Closed", MoneyTone.Neutral))
    }

    @Test
    fun `an open loan can be closed, which is suggested once every EMI is paid, and a closed one can be reopened`() {
        val open = model(read(loan(tenure = 240), paid = 38)).menu
        open shouldBe LoanMenu(canClose = true, canReopen = false, suggestClose = false)

        model(read(loan(tenure = 12), paid = 12)).menu shouldBe
            LoanMenu(canClose = true, canReopen = false, suggestClose = true)

        model(read(loan(closedOn = today), paid = 38)).menu shouldBe
            LoanMenu(canClose = false, canReopen = true, suggestClose = false)
    }

    @Test
    fun `a closed loan that was all paid suggests reopening, not closing`() {
        model(read(loan(tenure = 12, closedOn = today), paid = 12)).menu shouldBe
            LoanMenu(canClose = false, canReopen = true, suggestClose = false)
    }

    @Test
    fun `no tenure is never all paid, so closing is never suggested`() {
        model(read(loan(tenure = null), paid = 500)).menu.suggestClose shouldBe false
    }

    // ---- the schedule ----

    @Test
    fun `the next EMI is the schedule's next date`() {
        val model = model(read(nextDue = LocalDate.of(2027, 1, 5)))

        model.next shouldBe NextEmi(LocalDate.of(2027, 1, 5), "Next EMI 5 Jan 2027")
        model.setUpSchedule shouldBe false
    }

    @Test
    fun `a schedule with no date left offers neither a next EMI nor a set up`() {
        val model = model(read(nextDue = null))

        model.next shouldBe null
        model.setUpSchedule shouldBe false
    }

    @Test
    fun `a closed loan offers no next EMI even if its schedule still reports a date`() {
        model(read(loan(closedOn = today), nextDue = LocalDate.of(2027, 1, 5))).next shouldBe null
    }

    @Test
    fun `a loan with no schedule offers Set up EMI schedule and no next EMI`() {
        val model = model(read(rule = null))

        model.next shouldBe null
        model.setUpSchedule shouldBe true
    }

    @Test
    fun `Set up EMI schedule is not offered to a closed loan, a loan with a schedule or one with every EMI paid`() {
        model(read(loan(closedOn = today), rule = null)).setUpSchedule shouldBe false
        model(read(rule = emiRule(loan()))).setUpSchedule shouldBe false
        model(read(loan(tenure = 12), paid = 12, rule = null)).setUpSchedule shouldBe false
    }

    @Test
    fun `Set up EMI schedule is not offered when more EMIs are linked than the tenure has`() {
        model(read(loan(tenure = 12), paid = 15, rule = null)).setUpSchedule shouldBe false
    }

    @Test
    fun `a loan with no tenure can be given a schedule`() {
        model(read(loan(tenure = null), paid = 500, rule = null)).setUpSchedule shouldBe true
    }

    // ---- facts ----

    @Test
    fun `every fact a loan has is listed in order`() {
        val model =
            model(
                read(
                    loan(
                        lender = "HDFC Bank",
                        tenure = 240,
                        principalRupees = 3_000_000,
                        rateBps = 855,
                    ),
                ),
            )

        model.facts shouldBe
            listOf(
                LoanDetailFact("Lender", "HDFC Bank"),
                LoanDetailFact("Principal", "₹30,00,000.00"),
                LoanDetailFact("Interest rate", "8.55%"),
                LoanDetailFact("First EMI", "5 Jan 2023"),
                LoanDetailFact("Tenure", "240 months"),
                LoanDetailFact("Schedule", "Pays from HDFC Savings · asks you"),
            )
    }

    @Test
    fun `a loan with only what it must have lists the lender and the first EMI`() {
        model(read(loan(tenure = null), rule = null)).facts shouldBe
            listOf(
                LoanDetailFact("Lender", "HDFC Bank"),
                LoanDetailFact("First EMI", "5 Jan 2023"),
            )
    }

    @Test
    fun `each optional fact is left out on its own`() {
        val base = loan(tenure = null)

        fun labels(read: LoanDetailRead) = model(read).facts.map { it.label }

        labels(read(loan(tenure = null, principalRupees = 1_000), rule = null)) shouldBe
            listOf("Lender", "Principal", "First EMI")
        labels(read(loan(tenure = null, rateBps = 0), rule = null)) shouldBe
            listOf("Lender", "Interest rate", "First EMI")
        labels(read(loan(tenure = 12), rule = null)) shouldBe listOf("Lender", "First EMI", "Tenure")
        labels(read(base)) shouldBe listOf("Lender", "First EMI", "Schedule")
    }

    @Test
    fun `a rate of zero is a fact`() {
        model(read(loan(rateBps = 0), rule = null)).facts.single { it.label == "Interest rate" }.value shouldBe "0%"
    }

    @Test
    fun `the schedule fact says how an EMI is handled and names an account with no record as unknown`() {
        val auto = model(read(rule = emiRule(loan(), RuleMode.AUTO)))
        auto.facts.last() shouldBe LoanDetailFact("Schedule", "Pays from HDFC Savings · adds automatically")

        val unknown = model(read(names = NameLookups(emptyMap(), emptyMap(), emptyMap())))
        unknown.facts.last() shouldBe LoanDetailFact("Schedule", "Pays from Unknown · asks you")
    }

    // ---- the EMIs ----

    @Test
    fun `the EMIs are the read's entries in the order they came, and earlier ones are counted`() {
        val newest = EntryFixtures.single(EntryFixtures.txn("t-new", title = "EMI"))
        val older = EntryFixtures.single(EntryFixtures.txn("t-old", title = "EMI"))

        val model = model(read(emis = listOf(newest, older), emiCount = 30))

        model.emis shouldBe listOf(newest, older)
        model.earlier shouldBe "and 28 earlier"
    }

    @Test
    fun `nothing is said about earlier EMIs when every one is listed`() {
        val one = EntryFixtures.single(EntryFixtures.txn("t-1", title = "EMI"))

        model(read(emis = listOf(one), emiCount = 1)).earlier shouldBe null
        model(read(emis = emptyList(), emiCount = 0)).earlier shouldBe null
    }

    @Test
    fun `the converted purchases are the read's, and none reads as none`() {
        val phone = EntryFixtures.single(EntryFixtures.txn("t-phone", title = "Phone"))

        model(read(converted = listOf(phone))).converted shouldBe listOf(phone)
        model(read()).converted shouldBe emptyList()
    }
}
