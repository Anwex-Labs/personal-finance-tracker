package dev.imagh.pft.app.ui.recurring

/**
 * What the recurring rule form can do; the route wires these to the ViewModel.
 *
 * @property onChange applies one edit of a field (see [RecurringEditChange]).
 * @property save Save was tapped.
 */
internal class RecurringEditActions(
    val onChange: (RecurringEditChange) -> Unit,
    val save: () -> Unit,
)

/**
 * Where the recurring rule form can go; the route wires these to the navigation host.
 *
 * @property done called once when the rule is saved.
 * @property notFound called once when the rule asked for does not exist (or vanished while the form was open).
 * @property back called when Back is tapped.
 */
internal class RecurringEditNavigation(
    val done: () -> Unit,
    val notFound: () -> Unit,
    val back: () -> Unit,
)
