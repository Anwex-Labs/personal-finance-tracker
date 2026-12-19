package dev.imagh.pft.app.ui.common

/**
 * The one reading of a whole number typed in a form: ASCII digits only, inside a range. Shared by the budget alert
 * level, the recurring "Every" and count, and the loan's tenure and EMIs already paid (CLAUDE.md §3.4), so no form
 * carries its own copy.
 */
internal object DigitsText {
    /**
     * [text] as a whole number in [range], or null.
     *
     * The text is trimmed and read character by character (`'0'..'9'`, never `isDigit`, which also takes
     * Arabic-Indic and full-width digits), and `toIntOrNull` refuses what overflows, so no hidden character or sign
     * survives. Blank text is null: a caller that tells "blank" from "wrong" checks for blank itself. The text is
     * never altered.
     *
     * @return the number, or null when [text] is blank, has anything but ASCII digits, overflows an `Int` or is
     *   outside [range].
     */
    fun parseBounded(
        text: String,
        range: IntRange,
    ): Int? =
        text
            .trim()
            .takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
            ?.toIntOrNull()
            ?.takeIf { it in range }
}
