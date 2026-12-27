package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.TransactionRowModel
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.RowTexts
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.app.ui.transactions.occurredAt
import dev.imagh.pft.app.ui.transactions.routeId
import dev.imagh.pft.ledger.goal.GoalDetail
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate
import java.time.ZoneId

/**
 * Everything the goal detail draws, in words.
 *
 * @property title the goal's name.
 * @property subtitle "Archived" for an archived goal, else null.
 * @property archived whether the overflow offers Unarchive rather than Archive.
 * @property saved the hero: what is saved, unverified contributions included.
 * @property reached whether the target is met: the hero and the meter are then positive.
 * @property ofTarget "of ₹1,00,000.00", under the hero.
 * @property meter the goal's meter, as on its list row.
 * @property progress "55% · ₹45,000.00 to go · by 31 Mar 2027 · ₹11,250.00 a month", or "Reached".
 * @property note "Includes ₹40,000.00 saved before tracking · ₹4,000.00 unverified", each part only when non-zero;
 *   null when both are zero.
 * @property contributions the newest contributions as ledger entries, newest first, for the screen to draw as rows.
 * @property empty what to say in place of the rows when the goal has no contributions, else null.
 * @property earlier "and 2 earlier" when the goal has more contributions than are listed, else null.
 */
internal data class GoalDetailModel(
    val title: String,
    val subtitle: String?,
    val archived: Boolean,
    val saved: Paise,
    val reached: Boolean,
    val ofTarget: String,
    val meter: ProgressMeterModel,
    val progress: String,
    val note: String?,
    val contributions: List<LedgerEntry>,
    val empty: String?,
    val earlier: String?,
)

/**
 * How a contribution's row is written.
 *
 * @property rowTexts the words every transaction row needs.
 * @property words the Contributions section's words.
 * @property zone the user's zone, for the day a contribution happened on.
 * @property today the user's day, which says whether a date needs its year.
 */
internal class ContributionStyle(
    val rowTexts: RowTexts,
    val words: ContributionWords,
    val zone: ZoneId,
    val today: LocalDate,
)

/**
 * The words of the goal detail (plan GD6, GD12). Pure: it chooses words for what core read. **It does no arithmetic
 * on money**: what is saved and left, the monthly pace and the meter's shares are core's `GoalProgress`, drawn as
 * they are.
 *
 * **Each thing is said once** (TalkBack): the name is the title only; the target is under the hero; the line says
 * how far, how much is left and by when; the note says what of the saved amount is not a confirmed contribution;
 * the meter's words repeat none of these.
 */
internal object GoalDetailMapper {
    /** The detail screen's model for [read]. */
    fun model(
        read: GoalDetailRead,
        texts: GoalTexts,
        words: GoalDetailWords,
    ): GoalDetailModel {
        val detail = read.detail
        val goal = detail.goal
        val progress = detail.progress
        val archived = goal.meta.isArchived
        return GoalDetailModel(
            title = goal.name,
            subtitle = words.archived.takeIf { archived },
            archived = archived,
            saved = progress.saved,
            reached = progress.reached,
            ofTarget = words.ofTarget(PaiseFormat.format(goal.targetAmount)),
            meter = GoalRowMapper.meter(progress, texts),
            progress = progressLine(detail, texts, words.line),
            note = note(detail, texts, words),
            contributions = read.contributions,
            empty = words.contributions.empty.takeIf { detail.contributionCount == 0 },
            earlier =
                (detail.contributionCount - read.contributions.size).takeIf { it > 0 }?.let(
                    words.contributions.earlier,
                ),
        )
    }

    /** A [row] for each listed contribution of [read], in the order read; [open] gets the id its detail opens with. */
    fun rows(
        read: GoalDetailRead,
        style: ContributionStyle,
        open: (String) -> Unit,
    ): List<TransactionRowModel> =
        read.contributions.map { entry -> row(entry, read.names, style) { open(entry.routeId()) } }

    /**
     * A contribution's row (plan GD12): the standard transaction row (a transfer is one row), with its day in the
     * user's zone first in the meta line, as the list has no day headings. The year is shown only when it is not
     * this one.
     *
     * @param onClick opens the transaction's detail.
     */
    fun row(
        entry: LedgerEntry,
        names: NameLookups,
        style: ContributionStyle,
        onClick: () -> Unit,
    ): TransactionRowModel =
        TransactionRowMapper
            .toModel(entry, names, style.rowTexts, onClick = onClick)
            .copy(date = style.words.day(entry.occurredAt().atZone(style.zone).toLocalDate(), style.today))

    /** "Reached" alone; else how far, what is left, the date (or that it has passed) and the monthly pace. */
    private fun progressLine(
        detail: GoalDetail,
        texts: GoalTexts,
        words: GoalLineWords,
    ): String {
        val progress = detail.progress
        if (progress.reached) return texts.row.reached
        return listOfNotNull(
            texts.row.percent(GoalRowMapper.percent(progress)),
            words.toGo(PaiseFormat.format(progress.left)),
            if (progress.targetPassed) words.datePassed else detail.goal.targetDate?.let(words.by),
            progress.perMonth?.let { words.aMonth(PaiseFormat.format(it)) },
        ).joinToString(RecurringRowMapper.SEPARATOR)
    }

    private fun note(
        detail: GoalDetail,
        texts: GoalTexts,
        words: GoalDetailWords,
    ): String? =
        listOfNotNull(
            detail.goal.savedBeforeTracking
                .takeIf { it > Paise.ZERO }
                ?.let { words.savedBefore(PaiseFormat.format(it)) },
            detail.progress.savedUnverified
                .takeIf { it > Paise.ZERO }
                ?.let { texts.row.unverified(PaiseFormat.format(it)) },
        ).takeIf { it.isNotEmpty() }?.joinToString(RecurringRowMapper.SEPARATOR)
}
