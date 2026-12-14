package dev.imagh.pft.app.ui.home

import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper.SEPARATOR
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.recurring.DueItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Draws [UpcomingState] as rows (plan ED15, ED16). Each row is the Recurring screen's "Needs you" row
 * ([RecurringRowMapper.needsYouRow]: glyph, name, "Due 1 Dec", an Overdue or Today chip, the rule's amount with its
 * type's meaning), so the same date reads the same on both screens; a date not yet due also says how far off it is
 * ("Due 11 Dec · in 3 days").
 */
internal object UpcomingRowMapper {
    /**
     * The section's rows, in [state]'s order.
     *
     * @param today the current day, which decides the chip and "in n days".
     * @param words the words of the section, the Recurring row's included.
     * @param categories the categories by id, for the glyphs; a rule whose category is not in it gets the generic one.
     * @param onOpen opens the confirm sheet for the tapped date.
     */
    fun rows(
        state: UpcomingState,
        today: LocalDate,
        words: UpcomingWords,
        categories: Map<CategoryId, Category>,
        onOpen: (DueItem) -> Unit,
    ): List<EntityRow> =
        state.items.map { item ->
            val row =
                RecurringRowMapper.needsYouRow(
                    item,
                    today,
                    words.row,
                    item.rule.categoryId?.let { categories[it] },
                    onClick = { onOpen(item) },
                )
            val days = ChronoUnit.DAYS.between(today, item.dueDate).toInt()
            if (days > 0) {
                row.copy(supporting = listOfNotNull(row.supporting, words.inDays(days)).joinToString(SEPARATOR))
            } else {
                row
            }
        }

    /** The "See all" link: "See all (4)" when more dates wait than rows are shown, else plain "See all". */
    fun seeAll(
        state: UpcomingState,
        words: UpcomingWords,
    ): String = if (state.total > state.items.size) words.seeAllCount(state.total) else words.seeAll
}
