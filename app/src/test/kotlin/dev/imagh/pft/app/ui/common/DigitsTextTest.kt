package dev.imagh.pft.app.ui.common

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * [DigitsText.parseBounded]: a whole number written in ASCII digits and inside a range, the one rule behind the
 * budget alert level, the recurring "Every" and count, and the loan's tenure and EMIs already paid (slice F6b).
 */
class DigitsTextTest {
    @Test
    fun `digits inside the range give their number and both ends are inside`() {
        DigitsText.parseBounded("1", 1..99) shouldBe 1
        DigitsText.parseBounded("99", 1..99) shouldBe 99
        DigitsText.parseBounded("0", 0..600) shouldBe 0
    }

    @Test
    fun `a number just outside the range is refused`() {
        DigitsText.parseBounded("0", 1..99) shouldBe null
        DigitsText.parseBounded("100", 1..99) shouldBe null
        DigitsText.parseBounded("601", 1..600) shouldBe null
    }

    @Test
    fun `surrounding spaces are trimmed and the text is not otherwise altered`() {
        DigitsText.parseBounded("  12 ", 1..99) shouldBe 12
        DigitsText.parseBounded("012", 1..99) shouldBe 12
    }

    @Test
    fun `blank text is refused`() {
        DigitsText.parseBounded("", 0..9) shouldBe null
        DigitsText.parseBounded("   ", 0..9) shouldBe null
    }

    @Test
    fun `anything that is not an ASCII digit is refused`() {
        for (text in listOf("-1", "+1", "1.0", "1,0", "12a4", "1 2", "١٢", "１２", "1​")) {
            DigitsText.parseBounded(text, 0..9999) shouldBe null
        }
    }

    @Test
    fun `a number too large for an Int is refused, not wrapped`() {
        DigitsText.parseBounded("99999999999", 0..Int.MAX_VALUE) shouldBe null
        DigitsText.parseBounded("2147483648", 0..Int.MAX_VALUE) shouldBe null
        DigitsText.parseBounded("2147483647", 0..Int.MAX_VALUE) shouldBe Int.MAX_VALUE
    }
}
