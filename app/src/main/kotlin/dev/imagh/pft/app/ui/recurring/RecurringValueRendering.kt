package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.ids
import dev.imagh.pft.app.ui.common.inNameOrder
import dev.imagh.pft.app.ui.common.moneyText
import dev.imagh.pft.recurring.RuleMode
import java.time.DateTimeException
import java.time.LocalDate

/**
 * Turns a stored recurring-rule value into words; nothing unreadable is ever shown raw (an amount, a number, a date,
 * a mode or an id that does not read is the unknown word, a value that is not set is the none word). Pure: it reads
 * only the [names] and [texts] it is given.
 */
internal class RecurringValueRendering(
    private val names: HistoryNames,
    private val texts: RecurringHistoryTexts,
) {
    /** The word for a value that cannot be read. */
    val unknown get() = texts.values.unknown

    private val none get() = texts.values.none

    /** A name the user typed, or unknown when there is none. */
    fun text(raw: String?): String = raw ?: unknown

    /** An amount of paise as money, or unknown. */
    fun money(raw: String?): String = moneyText(raw, unknown)

    /** An account by its name (archived and deleted ones included), none when not set, unknown when it has no name. */
    fun account(raw: String?): String = raw?.let { names.accounts[it] ?: unknown } ?: none

    /** A category by its name, none when not set, unknown when it has no name. */
    fun category(raw: String?): String = raw?.let { names.categories[it] ?: unknown } ?: none

    /** The tags' names sorted without regard to case (one with no name last, as unknown); none when no tags. */
    fun tags(raw: String?): String =
        ids(raw)
            .map { names.tags[it] }
            .inNameOrder(unknown)
            .ifEmpty { listOf(none) }
            .joinToString(", ")

    /** An end date with its year, none when not set, unknown when it does not read. */
    fun endDate(raw: String?): String = raw?.let { day(it)?.let(texts.values.date) ?: unknown } ?: none

    /** The number of dates, none when not set, unknown unless it is a positive whole number. */
    fun count(raw: String?): String =
        raw?.let { it.toIntOrNull()?.takeIf { count -> count > 0 }?.toString() ?: unknown } ?: none

    /** A rule's mode by its name, or unknown. */
    fun mode(raw: String?): String = RuleMode.entries.firstOrNull { it.name == raw }?.let(texts.values.mode) ?: unknown

    /** A due date as an entry's title writes it ("1 Dec"), or unknown. */
    fun dueDay(raw: String?): String = day(raw)?.let(texts.values.day) ?: unknown
}

/** The day [raw] stores, or null when there is none or it does not read: stored text is untrusted like any input. */
private fun day(raw: String?): LocalDate? =
    try {
        raw?.let(LocalDate::parse)
    } catch (_: DateTimeException) {
        null
    }
