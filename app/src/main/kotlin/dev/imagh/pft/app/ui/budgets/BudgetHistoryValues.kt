package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.ids
import dev.imagh.pft.app.ui.common.inNameOrder
import dev.imagh.pft.app.ui.common.moneyText
import dev.imagh.pft.budget.period.PeriodType
import java.math.BigDecimal

/** Basis points are hundredths of a percent. */
private const val BPS_SCALE = 2

/**
 * Turns a stored budget value into words; nothing unreadable is ever shown raw (an amount, a number, a type or an id
 * that does not read is the unknown word). Pure: it reads only the [names] and [texts] it is given.
 */
internal class BudgetValueRendering(
    private val names: HistoryNames,
    private val texts: BudgetHistoryTexts,
) {
    private val unknown get() = texts.values.unknown

    /** A name the user typed, or unknown when there is none. */
    fun text(raw: String?): String = raw ?: unknown

    /** An amount of paise as money, or unknown. */
    fun money(raw: String?): String = moneyText(raw, unknown)

    /** A period type by its name, or unknown. */
    fun period(raw: String?): String =
        PeriodType.entries.firstOrNull { it.name == raw }?.let(texts.values.period) ?: unknown

    /** An alert level from basis points: "80%", "80.5%"; unknown when it is not a whole number. */
    fun alert(raw: String?): String =
        raw
            ?.toIntOrNull()
            ?.let { BigDecimal.valueOf(it.toLong(), BPS_SCALE).stripTrailingZeros().toPlainString() }
            ?.let(texts.values.alert)
            ?: unknown

    /**
     * What a budget covers, from its stored columns [state]: "all spending" for an overall budget, else the
     * categories' names then the tags' names, each sorted by name without regard to case (a record with no name
     * last, read as unknown). A scope that names nothing reads as unknown.
     */
    fun scope(state: Map<String, String?>): String {
        if (state[SCOPE_KIND] == OVERALL) return texts.values.allSpending
        val categories = ids(state[CATEGORY_IDS]).map { names.categories[it] }
        val tags = ids(state[TAG_IDS]).map { names.tags[it] }
        return (categories.inNameOrder(unknown) + tags.inNameOrder(unknown))
            .ifEmpty { listOf(unknown) }
            .joinToString(", ")
    }
}

/** The audit column that says whether a budget covers all spending or chosen records. */
internal const val SCOPE_KIND = "scope_kind"

/** The audit column of a budget's category ids. */
internal const val CATEGORY_IDS = "category_ids"

/** The audit column of a budget's tag ids. */
internal const val TAG_IDS = "tag_ids"

/** The stored value of an overall scope. */
private const val OVERALL = "OVERALL"
