package dev.imagh.pft.app.recurring

import java.time.Duration
import java.time.Instant

/**
 * How one foreground catch-up run ended, kept in memory for the diagnostics screen (slice H, plan HD9, HD10). Counts,
 * a time and a duration only: no name, amount, id or error text, so showing it leaks nothing.
 *
 * @property at when the run ended, completed or failed; null only for a failed run whose clock could not be read.
 * @property created transactions written.
 * @property pending dates left waiting for the user.
 * @property blocked dates that could not be logged because something they use was removed.
 * @property failedRules rules that failed inside the run and wrote nothing.
 * @property took how long it took.
 * @property failed true when the run as a whole failed, so the four counts are zero and say nothing.
 */
data class CatchUpRun(
    val at: Instant?,
    val created: Int,
    val pending: Int,
    val blocked: Int,
    val failedRules: Int,
    val took: Duration,
    val failed: Boolean = false,
)
