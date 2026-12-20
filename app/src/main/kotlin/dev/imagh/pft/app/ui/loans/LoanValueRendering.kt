package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.moneyText
import dev.imagh.pft.app.ui.common.storedDayOrNull
import dev.imagh.pft.ledger.loan.LoanLimits

/**
 * Turns a stored loan value into words; nothing unreadable is ever shown raw. A value that is not set (null) is the
 * none word, and one that is set but does not read (an amount, a number, a rate, a date or a digit string) is the
 * unknown word. Pure: it reads only the [texts] it is given.
 */
internal class LoanValueRendering(
    private val texts: LoanHistoryTexts,
) {
    /** The word for a value that cannot be read. */
    val unknown get() = texts.values.unknown

    private val none get() = texts.values.none

    /** A name or lender the user typed, or none when there is none. */
    fun text(raw: String?): String = raw ?: none

    /** An amount of paise as money, none when not set, unknown when it is not a whole number. */
    fun money(raw: String?): String = raw?.let { moneyText(it, unknown) } ?: none

    /** A tenure as a bare number ("240"), none when not set, unknown unless it is a plausible number of months. */
    fun tenureNumber(raw: String?): String = raw?.let { months(it)?.toString() ?: unknown } ?: none

    /** A tenure with its unit ("240 months"), none when not set, unknown unless it is a plausible number of months. */
    fun tenure(raw: String?): String = raw?.let { months(it)?.let(texts.values.months) ?: unknown } ?: none

    /** A yearly rate from basis points ("8.55%"), none when not set, unknown unless it is a rate a loan can have. */
    fun rate(raw: String?): String =
        raw?.let { bps ->
            bps
                .toIntOrNull()
                ?.takeIf { it in 0..LoanLimits.MAX_RATE_BPS }
                ?.let { texts.values.percent(RateText.format(it)) }
                ?: unknown
        } ?: none

    /** A day with its year, none when not set, unknown when it does not read. */
    fun day(raw: String?): String = raw?.let { day -> storedDayOrNull(day)?.let(texts.values.day) ?: unknown } ?: none

    /** The loan account's last four digits ("··1234"), none when not set, unknown unless they are four digits. */
    fun fragment(raw: String?): String =
        raw?.let { if (it.length == FRAGMENT_DIGITS && it.all(::isAsciiDigit)) texts.values.fragment(it) else unknown }
            ?: none

    /** A count of EMIs, none when not set, unknown unless it is a whole number of zero or more. */
    fun count(raw: String?): String =
        raw?.let { it.toIntOrNull()?.takeIf { count -> count >= 0 }?.toString() ?: unknown } ?: none

    private fun months(raw: String): Int? = raw.toIntOrNull()?.takeIf { it in 1..LoanLimits.MAX_TENURE_MONTHS }
}

private const val FRAGMENT_DIGITS = 4

private fun isAsciiDigit(char: Char): Boolean = char in '0'..'9'
