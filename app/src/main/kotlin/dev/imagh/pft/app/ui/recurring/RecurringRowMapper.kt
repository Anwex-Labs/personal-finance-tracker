package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.common.RowGlyph
import dev.imagh.pft.app.ui.common.toGlyphSource
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.RuleSummary
import dev.imagh.pft.recurring.TemplateRecord
import java.time.LocalDate

/**
 * Everything recurring-specific about drawing a rule or a waiting date in the shared list (plan ED16): which
 * words, which chip, which glyph and which money meaning. `EntityListScreen` stays ignorant of rules; this is the
 * only place that knows (the same split as `BudgetRowMapper`). It does no arithmetic and no formatting of money:
 * the amount is the rule's own magnitude, drawn by `MoneyText` with the sign of its type.
 *
 * **Each thing is said once** (TalkBack speaks a row as one unit): the name is the title only; a chip says the
 * status and the second line never repeats it; the glyph is silent.
 */
internal object RecurringRowMapper {
    /** What joins the parts of a row's second line; Home's Upcoming rows join "in 3 days" with it too. */
    internal const val SEPARATOR = " · "

    /** Keys keep a rule's several rows apart: its waiting dates, and its row in a list, never share one. */
    private const val DUE_KEY = "due:"
    private const val RULE_KEY = "rule:"

    /**
     * A waiting date under "Needs you": the name, "Due 1 Dec" (with "· Couldn't add automatically" for an automatic
     * date the ledger refused), an "Overdue" or "Today" chip, and the rule's amount.
     *
     * @param today the current day, which decides the chip.
     * @param category the rule's category, for the glyph, or null.
     * @param onClick opens the confirm sheet.
     */
    fun needsYouRow(
        item: DueItem,
        today: LocalDate,
        texts: RecurringTexts,
        category: Category?,
        onClick: (() -> Unit)?,
    ): EntityRow {
        val rule = item.rule
        val due = texts.schedule.due(texts.schedule.date(item.dueDate, today))
        return EntityRow(
            key = DUE_KEY + rule.meta.id.value + ":" + item.dueDate,
            title = rule.name,
            supporting = if (item.blocked) due + SEPARATOR + texts.status.couldntAdd else due,
            glyph = glyph(rule, category),
            onClick = onClick,
            trailing = amount(rule),
            badge = dueChip(item, today, texts),
        )
    }

    /**
     * An active rule: "Every month · next 1 Jan · adds automatically" (or "asks you"), a "Subscription" badge for
     * a subscription, and the rule's amount. A rule with no date left says "no more dates" and leaves the mode out.
     *
     * @param onClick opens the rule's detail.
     */
    fun activeRow(
        summary: RuleSummary,
        today: LocalDate,
        texts: RecurringTexts,
        category: Category?,
        onClick: (() -> Unit)?,
    ): EntityRow {
        val rule = summary.rule
        val schedule = texts.schedule
        val next = summary.nextDue
        val parts =
            if (next == null) {
                listOf(frequency(rule, texts), schedule.noMoreDates)
            } else {
                listOf(frequency(rule, texts), schedule.next(schedule.date(next, today)), schedule.mode(rule.mode))
            }
        return EntityRow(
            key = RULE_KEY + rule.meta.id.value,
            title = rule.name,
            supporting = parts.joinToString(SEPARATOR),
            glyph = glyph(rule, category),
            onClick = onClick,
            trailing = amount(rule),
            badge =
                RowBadge(
                    texts.status.subscription,
                    MoneyTone.Neutral,
                ).takeIf { rule.kind == RuleKind.SUBSCRIPTION },
        )
    }

    /**
     * A paused or cancelled rule (the collapsed section): "Every month" (and "Subscription" in words, because the
     * chip slot is taken by the status), a "Paused since 3 Nov" or "Cancelled" chip, and the rule's amount.
     *
     * @param onClick opens the rule's detail.
     */
    fun inactiveRow(
        summary: RuleSummary,
        today: LocalDate,
        texts: RecurringTexts,
        category: Category?,
        onClick: (() -> Unit)?,
    ): EntityRow {
        val rule = summary.rule
        val kind = if (rule.kind == RuleKind.SUBSCRIPTION) texts.status.subscription else null
        return EntityRow(
            key = RULE_KEY + rule.meta.id.value,
            title = rule.name,
            supporting = listOfNotNull(frequency(rule, texts), kind).joinToString(SEPARATOR),
            glyph = glyph(rule, category),
            onClick = onClick,
            trailing = amount(rule),
            badge = RowBadge(stoppedChip(rule, today, texts), MoneyTone.Neutral),
        )
    }

    /** "Every month" / "Every 2 weeks": the rule's own frequency and step. */
    fun frequency(
        rule: RecurringRule,
        texts: RecurringTexts,
    ): String = texts.schedule.every(rule.frequency, rule.repeatEvery)

    /** The rule's amount: its magnitude with the meaning of its type (the sign is drawn by `MoneyText`). */
    fun amount(rule: RecurringRule): RowAmount = RowAmount(rule.amount, TransactionRowMapper.semanticOf(rule.type))

    /**
     * The silent badge at the start of the row: a transfer's symbol, else the rule's category's own glyph, else a
     * repeat symbol. [category] is what the lookup found for the rule's category; a mismatch or none (the category is
     * gone) is the repeat symbol too, so a wrong glyph is never drawn.
     */
    fun glyph(
        rule: RecurringRule,
        category: Category?,
    ): RowGlyph =
        when {
            rule.type == TransactionType.TRANSFER ->
                RowGlyph(GlyphSource.Symbol(PftSymbol.TRANSFER), CategoryColour.SLATE.key, label = null)
            category != null && category.meta.id == rule.categoryId ->
                RowGlyph(category.iconKey.toGlyphSource(category.name), category.colour.key, label = null)
            else -> RowGlyph(GlyphSource.Symbol(PftSymbol.REPEAT), CategoryColour.SLATE.key, label = null)
        }

    /**
     * "Couldn't add automatically: the account is archived; a tag was deleted": every unusable reference once, in
     * a fixed order (account, destination, category, tag; then archived, deleted, missing), whatever order [reasons]
     * arrives in.
     */
    fun blockedMessage(
        reasons: Collection<BlockedReason>,
        texts: RecurringTexts,
    ): String {
        val sorted =
            reasons.sortedWith(
                compareBy({ RECORD_ORDER.indexOf(it.record) }, { STATE_ORDER.indexOf(it.state) }),
            )
        val words = sorted.joinToString("; ") { texts.sheet.record(it.record) + " " + texts.sheet.state(it.state) }
        return texts.sheet.couldntAddBecause(words)
    }

    /** The screen's subtitle: "3 active". */
    fun subtitle(
        activeRules: Int,
        texts: RecurringTexts,
    ): String = texts.activeCount(activeRules)

    private fun dueChip(
        item: DueItem,
        today: LocalDate,
        texts: RecurringTexts,
    ): RowBadge? =
        when {
            item.dueDate < today -> RowBadge(texts.status.overdue, MoneyTone.Warning)
            item.dueDate == today -> RowBadge(texts.status.today, MoneyTone.Neutral)
            else -> null
        }

    private fun stoppedChip(
        rule: RecurringRule,
        today: LocalDate,
        texts: RecurringTexts,
    ): String =
        when (rule.status) {
            RuleStatus.CANCELLED -> texts.status.cancelled
            // An inactive rule always says since when (core's RecurringRule checks it); an active one has no row here.
            RuleStatus.PAUSED, RuleStatus.ACTIVE ->
                texts.status.pausedSince(
                    texts.schedule.date(checkNotNull(rule.statusSince) { "A paused rule says since when" }, today),
                )
        }
}

/**
 * The order a rule's unusable records are read in, stated here: the account first, the tags last (the blocked date's
 * reasons and the detail's "Needs attention" line share it).
 */
internal val RECORD_ORDER =
    listOf(TemplateRecord.ACCOUNT, TemplateRecord.DESTINATION, TemplateRecord.CATEGORY, TemplateRecord.TAG)

/** The order of what is wrong with a record, shared likewise: archived, deleted, then missing. */
internal val STATE_ORDER = listOf(ProblemState.ARCHIVED, ProblemState.DELETED, ProblemState.MISSING)
