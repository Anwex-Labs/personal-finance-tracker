package dev.imagh.pft.app.ui.loans

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** [RateText]: a yearly rate typed in percent, read as basis points through `PaiseParser` (slice F6b, plan FD13). */
class RateTextTest {
    @Test
    fun `a rate with up to two decimals is read as basis points`() {
        RateText.parseBps("8") shouldBe 800
        RateText.parseBps("8.5") shouldBe 850
        RateText.parseBps("8.55") shouldBe 855
        RateText.parseBps("8.05") shouldBe 805
        RateText.parseBps("0.5") shouldBe 50
        RateText.parseBps(" 9.25 ") shouldBe 925
    }

    @Test
    fun `zero is a rate (a no-cost EMI) and a hundred percent is the highest`() {
        RateText.parseBps("0") shouldBe 0
        RateText.parseBps("0.00") shouldBe 0
        RateText.parseBps("100") shouldBe 10_000
        RateText.parseBps("100.00") shouldBe 10_000
    }

    @Test
    fun `a rate above a hundred percent is refused`() {
        RateText.parseBps("100.01") shouldBe null
        RateText.parseBps("101") shouldBe null
        RateText.parseBps("9999999") shouldBe null
    }

    @Test
    fun `a third decimal is refused, never rounded`() {
        RateText.parseBps("8.555") shouldBe null
        RateText.parseBps("8.") shouldBe null
        RateText.parseBps(".5") shouldBe null
    }

    @Test
    fun `a rupee sign is refused though the amount parser would strip it`() {
        RateText.parseBps("₹8") shouldBe null
        RateText.parseBps(" ₹8.5") shouldBe null
        RateText.parseBps("8₹") shouldBe null
    }

    @Test
    fun `a comma is refused though the amount parser would take it as grouping`() {
        RateText.parseBps("1,5") shouldBe null
        RateText.parseBps("1,000") shouldBe null
        RateText.parseBps("8,5") shouldBe null
        // Grouped like an amount, these would read as 8% and 100%.
        RateText.parseBps("0,008") shouldBe null
        RateText.parseBps("0,100") shouldBe null
    }

    @Test
    fun `signs, letters, a percent sign and blank text are refused`() {
        for (text in listOf("-1", "+8", "abc", "8%", "8 5", "", "   ", "٨")) {
            RateText.parseBps(text) shouldBe null
        }
    }

    @Test
    fun `a stored rate is shown in percent with the fewest decimals`() {
        RateText.format(0) shouldBe "0"
        RateText.format(800) shouldBe "8"
        RateText.format(850) shouldBe "8.5"
        RateText.format(855) shouldBe "8.55"
        RateText.format(805) shouldBe "8.05"
        RateText.format(50) shouldBe "0.5"
        RateText.format(5) shouldBe "0.05"
        RateText.format(10_000) shouldBe "100"
    }

    @Test
    fun `every stored rate shown is read back as itself`() {
        for (bps in 0..10_000) {
            RateText.parseBps(RateText.format(bps)) shouldBe bps
        }
    }
}
