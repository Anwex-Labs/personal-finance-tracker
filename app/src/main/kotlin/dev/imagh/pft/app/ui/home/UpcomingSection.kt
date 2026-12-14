package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.imagh.pft.app.ui.common.EntitySection
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.recurring.DueItem

/**
 * Home's Upcoming section (slice E E4f, plan ED15): the [HomeSectionHeader] "Upcoming" with its "See all" link, over
 * one island of the rows from [UpcomingRowMapper] (the Recurring screen's "Needs you" row: glyph, name, due date,
 * chip, amount). The caller draws it only when [UpcomingState.shown]; it is stateless, drawn from [state] alone.
 *
 * The link reads "See all (4)" when more dates wait than rows are shown ([UpcomingRowMapper.seeAll]). A row's tap
 * asks the caller to open the confirm sheet; the rows are the shared `EntitySection` ones, so each is a merged,
 * clickable row of at least 56dp that speaks its title, due date, chip and amount.
 *
 * @param state the section's rows and total, with the day, the category names and the glyphs' categories it needs.
 * @param onOpenDue opens the confirm sheet for the tapped date.
 * @param onSeeAll opens the Recurring screen.
 */
@Composable
internal fun UpcomingSection(
    state: HomeUiState,
    onOpenDue: (DueItem) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val words = rememberUpcomingWords()
    val categories = state.names.categories
    val rows =
        remember(state.upcoming, state.today, words, categories, onOpenDue) {
            UpcomingRowMapper.rows(state.upcoming, state.today, words, categories, onOpenDue)
        }
    Column(modifier) {
        HomeSectionHeader(words.title, UpcomingRowMapper.seeAll(state.upcoming, words), onSeeAll)
        EntitySection(rows, Modifier.padding(top = PftTheme.spacing.xs))
    }
}
