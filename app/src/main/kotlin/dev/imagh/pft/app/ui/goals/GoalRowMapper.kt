package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.common.RowGlyph
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.goal.GoalLists
import dev.imagh.pft.ledger.goal.GoalProgress
import dev.imagh.pft.ledger.goal.GoalSummary
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat

private const val BPS_PER_PERCENT = 100

/**
 * Everything goal-specific about drawing a goal in the shared list (plan GD12, GD13): which words, which pill and
 * which meter. `EntityListScreen` stays ignorant of goals. It does no arithmetic on money: what is saved, the two
 * shares of the target and whether it is reached are core's `GoalProgress`, drawn as they are.
 *
 * **Each thing is said once** (TalkBack speaks a row as one unit): the name is the title only; saved of target and
 * the month due are the second line; the percentage is the figure; "Reached" is the pill; the unverified amount is
 * the line under the meter; the meter's words repeat none of these; the glyph is silent.
 *
 * Order is not decided here: core's `GoalOverview.lists` already sorts each section by name ignoring case, then id.
 */
internal object GoalRowMapper {
    /** Keys a goal's row apart from every other row. */
    private const val KEY = "goal:"

    /** The silent tile before a goal, on the Goals list and in the goal picker (the name beside it is spoken). */
    val GLYPH = RowGlyph(GlyphSource.Symbol(PftSymbol.SAVINGS), CategoryColour.BLUE.key, label = null)

    /**
     * A goal, active or archived (both sections draw the same row): its name, "₹10,000.00 of ₹1,00,000.00 · by Mar
     * 2027" (no date part without a target date), the percentage saved, a meter with the unverified share hatched,
     * the unverified amount under it when there is any, and a "Reached" pill when the target is met.
     *
     * @param onClick opens the goal's detail, or null for a row that is not tappable.
     */
    fun row(
        summary: GoalSummary,
        texts: GoalTexts,
        onClick: (() -> Unit)?,
    ): EntityRow {
        val (goal, progress) = summary
        val savedOf = texts.row.savedOf(PaiseFormat.format(progress.saved), PaiseFormat.format(goal.targetAmount))
        return EntityRow(
            key = KEY + goal.meta.id.value,
            title = goal.name,
            supporting =
                listOfNotNull(savedOf, goal.targetDate?.let(texts.row.by))
                    .joinToString(RecurringRowMapper.SEPARATOR),
            glyph = GLYPH,
            onClick = onClick,
            trailingText = texts.row.percent(percent(progress)),
            progress = meter(progress, texts),
            badge = RowBadge(texts.row.reached, MoneyTone.Positive).takeIf { progress.reached },
            progressNote =
                progress.savedUnverified
                    .takeIf { it > Paise.ZERO }
                    ?.let { texts.row.unverified(PaiseFormat.format(it)) },
        )
    }

    /**
     * The screen's subtitle: "4 active" (a reached goal is still active), "0 active" when every goal is archived,
     * and "None yet" only when there are no goals at all.
     */
    fun subtitle(
        lists: GoalLists,
        texts: GoalTexts,
    ): String =
        if (lists.active.isEmpty() && lists.archived.isEmpty()) texts.noneYet else texts.activeCount(lists.active.size)

    /** The whole percentage saved, rounded down, at most 100: the row's figure and the detail's line. */
    fun percent(progress: GoalProgress): Int = (progress.verifiedBps + progress.unverifiedBps) / BPS_PER_PERCENT

    /**
     * A goal's meter, on its row and its detail: a plain bar (no tick), neutral while saving, positive once reached,
     * the unverified share hatched and named in words. The words say which, never colour alone.
     */
    fun meter(
        progress: GoalProgress,
        texts: GoalTexts,
    ): ProgressMeterModel =
        ProgressMeterModel(
            verifiedBps = progress.verifiedBps,
            unverifiedBps = progress.unverifiedBps,
            thresholdBps = null,
            tone = if (progress.reached) MoneyTone.Positive else MoneyTone.Neutral,
            label = if (progress.unverifiedBps > 0) texts.meter.withUnverified else texts.meter.plain,
        )
}
