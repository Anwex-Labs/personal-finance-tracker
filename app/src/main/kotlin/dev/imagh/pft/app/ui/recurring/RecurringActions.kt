package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.recurring.DueItem

/**
 * What the Recurring list and its confirm sheet can do; [RecurringRoute] wires these to the ViewModel and to
 * navigation.
 *
 * @property openDue opens the confirm sheet for a waiting date (a "Needs you" row was tapped).
 * @property changeSheet applies an edit of the open sheet's amount or day.
 * @property dismissSheet closes the open sheet without writing anything.
 * @property confirm accepts the open sheet's date as a verified transaction.
 * @property skip declines the open sheet's date.
 * @property add opens the create form: the add button (and the empty state's), or null to draw neither.
 * @property open opens a rule's detail when its row under "Active" or "Paused and cancelled" is tapped, or null for
 *   rows that are not tappable (a control that does nothing is never drawn).
 * @property editRule opens a rule's editor (the loan form for an EMI rule) from a blocked date's sheet ("Edit rule"),
 *   or null to offer none.
 * @property back leaves the screen: the header's Back arrow, or null to draw none.
 */
internal class RecurringActions(
    val openDue: (DueItem) -> Unit,
    val changeSheet: (SheetChange) -> Unit,
    val dismissSheet: () -> Unit,
    val confirm: () -> Unit,
    val skip: () -> Unit,
    val add: (() -> Unit)? = null,
    val open: ((RecurringRuleId) -> Unit)? = null,
    val editRule: ((RuleEditTarget) -> Unit)? = null,
    val back: (() -> Unit)? = null,
)

/**
 * Where the Recurring list can go; the route wires these to the navigation host: the create form, a rule's detail
 * ([RecurringDetailScreen]) and its edit form.
 *
 * @property back pops to where the list was opened from (More, or Home's "See all").
 * @property add opens the create form.
 * @property open opens a rule's detail.
 * @property editRule opens a rule's editor: the rule form, or the loan form for an EMI rule.
 */
internal class RecurringNavigation(
    val back: () -> Unit,
    val add: () -> Unit,
    val open: (RecurringRuleId) -> Unit,
    val editRule: (RuleEditTarget) -> Unit,
)
