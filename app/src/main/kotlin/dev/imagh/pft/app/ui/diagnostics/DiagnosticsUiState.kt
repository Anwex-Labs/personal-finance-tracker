package dev.imagh.pft.app.ui.diagnostics

import androidx.annotation.StringRes
import java.time.Instant

/** What the diagnostics screen is showing (slice H, plan HD9). */
sealed interface DiagnosticsUiState {
    /** The first read is not done yet, so there is nothing to show. */
    data object Loading : DiagnosticsUiState

    /**
     * The latest read.
     *
     * @property groups the screen's sections, in the order they are drawn.
     */
    data class Shown(
        val groups: List<DiagnosticsGroup>,
    ) : DiagnosticsUiState

    /** The read failed: say so in fixed words and keep Refresh. It carries nothing about the failure (SEC-5). */
    data object Failed : DiagnosticsUiState
}

/**
 * One titled section of the screen.
 *
 * @property title the section's heading.
 * @property rows its rows, in the order they are drawn.
 */
data class DiagnosticsGroup(
    @param:StringRes val title: Int,
    val rows: List<DiagnosticsRow>,
)

/**
 * One label and its value.
 *
 * @property label what the value is.
 * @property value the value, put into words by [text].
 * @property warning true when the value says something is wrong; the screen must mark it with more than colour.
 */
data class DiagnosticsRow(
    @param:StringRes val label: Int,
    val value: DiagnosticsValue,
    val warning: Boolean = false,
)

/**
 * A value before it is put into words, so that nothing here needs the phone's resources or locale. **Numbers,
 * versions, times of the app's own checks and fixed words only** (SEC-5).
 */
sealed interface DiagnosticsValue {
    /** A version, shown as it is. Never use it for anything a user typed. */
    data class Version(
        val version: String,
    ) : DiagnosticsValue

    /**
     * Fixed words from the app's strings.
     *
     * @property id the string.
     * @property first what its first placeholder takes: a number, or another value, which is put into words first.
     * @property second what its second placeholder takes; no string here has more than two.
     */
    data class Words(
        @param:StringRes val id: Int,
        val first: Any? = null,
        val second: Any? = null,
    ) : DiagnosticsValue

    /** A count, written with the locale's digit grouping. */
    data class Count(
        val count: Int,
    ) : DiagnosticsValue

    /** A file size, written in megabytes of a million bytes with one decimal. */
    data class Megabytes(
        val bytes: Long,
    ) : DiagnosticsValue

    /** When something the app did happened, written as a time of day. */
    data class TimeOfDay(
        val at: Instant,
    ) : DiagnosticsValue
}
