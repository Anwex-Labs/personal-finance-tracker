package dev.imagh.pft.app.ui.common

import androidx.compose.runtime.Immutable

/** One whole track, in basis points (hundredths of a percent). */
internal const val FULL_BPS = 10_000

/**
 * Everything a `ProgressMeter` draws, as plain data: no entity, no money and no period logic. A consumer's
 * mapper (a budget row, later a loan or a goal) turns its core figures into basis points and words.
 *
 * Each share is in **basis points of the track**: 10,000 is the whole bar. The model never throws for a number
 * that is out of range, because a share is derived data and a drawing must not crash a list; instead the
 * `drawn…` properties are what the bar actually paints:
 * - a negative share draws as 0;
 * - [verifiedBps] above 10,000 (an over-limit budget) draws a full track;
 * - [unverifiedBps] is trimmed to what is left of the track after the verified fill, so the two together never
 *   paint past the track's end;
 * - [thresholdBps] is clamped to 0..10,000 (the tick stays on the track), and null means no tick at all.
 *
 * @property verifiedBps the share used by verified items.
 * @property unverifiedBps the share used by unverified items, drawn **hatched** after the verified fill, so it is
 *   never told apart by colour alone (B-3).
 * @property thresholdBps where the threshold tick sits (a budget's alert level, a goal's target), or null for a plain
 *   bar with no tick (a loan's progress has no threshold).
 * @property tone the colour family of the fill, from the consumer's own state (`moneyTone` of the budget state).
 *   It is never the only cue: the label and the row's own words say the state too.
 * @property label what TalkBack says about the meter ("64% used, 7% unverified, alert at 80%"), already formatted
 *   by the caller. It is the only thing a screen reader says about the bar, and is not drawn.
 * @throws IllegalArgumentException if [label] is blank: a meter nobody can hear is a colour-only cue.
 */
@Immutable
data class ProgressMeterModel(
    val verifiedBps: Int,
    val unverifiedBps: Int,
    val thresholdBps: Int?,
    val tone: MoneyTone,
    val label: String,
) {
    init {
        require(label.isNotBlank()) { "a progress meter needs a label: the bar is not read aloud" }
    }

    /** The verified fill's share of the track as drawn: [verifiedBps] clamped to 0..10,000. */
    val drawnVerifiedBps: Int get() = verifiedBps.coerceIn(0, FULL_BPS)

    /** The hatched segment's share as drawn: [unverifiedBps] from 0 to what the verified fill leaves of the track. */
    val drawnUnverifiedBps: Int get() = unverifiedBps.coerceIn(0, FULL_BPS - drawnVerifiedBps)

    /** The tick's position as drawn: [thresholdBps] clamped to 0..10,000, or null when no tick is drawn. */
    val drawnThresholdBps: Int? get() = thresholdBps?.coerceIn(0, FULL_BPS)
}
