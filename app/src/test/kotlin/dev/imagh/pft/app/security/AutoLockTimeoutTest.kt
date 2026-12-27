package dev.imagh.pft.app.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AutoLockTimeoutTest {
    @Test
    fun `nothing stored gives one minute`() {
        AutoLockTimeout.parse(null) shouldBe AutoLockTimeout.M1
    }

    @Test
    fun `each stored number of seconds parses to its option`() {
        AutoLockTimeout.parse("0") shouldBe AutoLockTimeout.IMMEDIATELY
        AutoLockTimeout.parse("30") shouldBe AutoLockTimeout.S30
        AutoLockTimeout.parse("60") shouldBe AutoLockTimeout.M1
        AutoLockTimeout.parse("300") shouldBe AutoLockTimeout.M5
        AutoLockTimeout.parse("900") shouldBe AutoLockTimeout.M15
    }

    @Test
    fun `any other stored value locks immediately`() {
        val hostile =
            listOf(
                "61",
                "-1",
                "",
                " 60",
                "60 ",
                "abc",
                "060",
                "+60",
                "60.0",
                "M1",
                "9".repeat(300),
                "99999999999999999999",
            )

        hostile.map { AutoLockTimeout.parse(it) } shouldBe hostile.map { AutoLockTimeout.IMMEDIATELY }
    }

    @Test
    fun `format then parse gives back every option`() {
        AutoLockTimeout.entries.map { AutoLockTimeout.parse(AutoLockTimeout.format(it)) } shouldBe
            AutoLockTimeout.entries
    }

    @Test
    fun `the option names, seconds and order are pinned`() {
        AutoLockTimeout.entries.map { it.name to it.seconds } shouldBe
            listOf("IMMEDIATELY" to 0, "S30" to 30, "M1" to 60, "M5" to 300, "M15" to 900)
    }

    @Test
    fun `format writes the seconds`() {
        AutoLockTimeout.format(AutoLockTimeout.M5) shouldBe "300"
    }
}
