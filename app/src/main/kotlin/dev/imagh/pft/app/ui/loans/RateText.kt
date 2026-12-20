package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.ledger.loan.LoanLimits
import dev.imagh.pft.money.PaiseParser

private const val RUPEE_SIGN = '₹'
private const val GROUPING_COMMA = ','
private const val UNITS_PER_PERCENT = 100
private const val TENTH = 10

/**
 * A loan's yearly interest rate as the user types it, in percent, and as core stores it, in basis points
 * (hundredths of a percent; never a float, INT-1).
 *
 * **Why `PaiseParser`.** A rate is a number with up to two decimals, which is exactly the shape of an amount in
 * rupees (digits, an optional point and one or two decimals), so [PaiseParser.parse] reads it and its `value` is
 * the rate in basis points: `8.55` is 855 paise and 855 basis points. Reusing it keeps one grammar for every
 * decimal the user types. Two of its extras are not a rate, so [parseBps] refuses them first: it strips a leading
 * rupee sign (`₹8`) and accepts grouping commas, so `0,008` would read as 8%.
 */
internal object RateText {
    /**
     * [text] as basis points, or null.
     *
     * Trimmed, then refused if it holds a rupee sign or a comma anywhere; otherwise read by [PaiseParser.parse]
     * (digits, an optional point, at most two decimals) and refused above [LoanLimits.MAX_RATE_BPS] (100%). Zero is
     * a rate (a no-cost EMI). Nothing is rounded: a third decimal is refused. Blank text is null; a caller that
     * tells "blank" from "wrong" checks for blank itself.
     */
    fun parseBps(text: String): Int? {
        val trimmed = text.trim()
        return if (RUPEE_SIGN in trimmed || GROUPING_COMMA in trimmed) {
            null
        } else {
            PaiseParser
                .parse(trimmed)
                ?.value
                ?.takeIf { it <= LoanLimits.MAX_RATE_BPS }
                ?.toInt()
        }
    }

    /**
     * The text of a stored rate [bps], with the fewest decimals: `800` is "8", `850` is "8.5", `855` is "8.55", `5`
     * is "0.05". [parseBps] reads it back as the same number.
     */
    fun format(bps: Int): String {
        val whole = bps / UNITS_PER_PERCENT
        val hundredths = bps % UNITS_PER_PERCENT
        return when {
            hundredths == 0 -> "$whole"
            hundredths % TENTH == 0 -> "$whole.${hundredths / TENTH}"
            else -> "$whole.${hundredths.toString().padStart(2, '0')}"
        }
    }
}
