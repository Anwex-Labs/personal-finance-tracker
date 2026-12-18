package dev.imagh.pft.app.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** `ProgressMeterModel`: what the bar paints for every in-range and out-of-range share. */
class ProgressMeterModelTest {
    private fun model(
        verified: Int,
        unverified: Int = 0,
        threshold: Int? = 8_000,
    ) = ProgressMeterModel(verified, unverified, threshold, MoneyTone.Positive, "label")

    @Test
    fun `shares inside the track are drawn as given`() {
        val m = model(verified = 3_000, unverified = 1_500, threshold = 8_000)
        assertEquals(3_000, m.drawnVerifiedBps)
        assertEquals(1_500, m.drawnUnverifiedBps)
        assertEquals(8_000, m.drawnThresholdBps)
    }

    @Test
    fun `a negative verified share draws as zero`() {
        assertEquals(0, model(verified = -1).drawnVerifiedBps)
        assertEquals(0, model(verified = Int.MIN_VALUE).drawnVerifiedBps)
    }

    @Test
    fun `a verified share over 100 percent draws a full track`() {
        assertEquals(FULL_BPS, model(verified = FULL_BPS).drawnVerifiedBps)
        assertEquals(FULL_BPS, model(verified = 12_500).drawnVerifiedBps)
        assertEquals(FULL_BPS, model(verified = Int.MAX_VALUE).drawnVerifiedBps)
    }

    @Test
    fun `a negative unverified share draws as zero`() {
        assertEquals(0, model(verified = 2_000, unverified = -300).drawnUnverifiedBps)
        assertEquals(0, model(verified = 2_000, unverified = Int.MIN_VALUE).drawnUnverifiedBps)
    }

    @Test
    fun `the unverified segment is trimmed to what the verified fill leaves, so the two never pass the track`() {
        val m = model(verified = 9_000, unverified = 3_000)
        assertEquals(9_000, m.drawnVerifiedBps)
        assertEquals(1_000, m.drawnUnverifiedBps)
        assertEquals(FULL_BPS, m.drawnVerifiedBps + m.drawnUnverifiedBps)
    }

    @Test
    fun `an unverified share larger than the whole track is trimmed too`() {
        assertEquals(FULL_BPS - 2_000, model(verified = 2_000, unverified = Int.MAX_VALUE).drawnUnverifiedBps)
    }

    @Test
    fun `a full verified fill leaves no room for an unverified segment`() {
        assertEquals(0, model(verified = FULL_BPS, unverified = 500).drawnUnverifiedBps)
        assertEquals(0, model(verified = 12_500, unverified = 500).drawnUnverifiedBps)
    }

    @Test
    fun `an unverified segment alone starts at zero and is drawn as given`() {
        assertEquals(2_500, model(verified = 0, unverified = 2_500).drawnUnverifiedBps)
    }

    @Test
    fun `a meter with no threshold has no tick position`() {
        assertEquals(null, model(verified = 3_000, threshold = null).drawnThresholdBps)
    }

    @Test
    fun `the threshold is clamped to the track`() {
        assertEquals(0, model(0, threshold = -1).drawnThresholdBps)
        assertEquals(0, model(0, threshold = 0).drawnThresholdBps)
        assertEquals(FULL_BPS, model(0, threshold = FULL_BPS).drawnThresholdBps)
        assertEquals(FULL_BPS, model(0, threshold = 10_001).drawnThresholdBps)
    }

    @Test
    fun `the raw shares are kept as given, so the consumer can still compare them`() {
        val m = model(verified = 12_500, unverified = -3, threshold = 20_000)
        assertEquals(12_500, m.verifiedBps)
        assertEquals(-3, m.unverifiedBps)
        assertEquals(20_000, m.thresholdBps)
    }

    @Test
    fun `a blank label is refused, because the bar itself is not read aloud`() {
        listOf("", " ", "\n\t").forEach { blank ->
            assertThrows(IllegalArgumentException::class.java) {
                ProgressMeterModel(0, 0, 0, MoneyTone.Neutral, blank)
            }
        }
    }
}
