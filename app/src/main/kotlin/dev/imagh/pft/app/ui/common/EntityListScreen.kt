package dev.imagh.pft.app.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme

/** The drawn size of the overflow icon (the Material Symbols optical size; the button is 48dp). */
private val ROW_ICON_SIZE = 24.dp

/**
 * The one screen every entity list is (plan D11): a `CollapsingHeaderScaffold` with a Back button, the
 * **active** rows in a [GroupedSection], a collapsed **"Archived (n)"** section under them, an
 * [EmptyState] when there is nothing at all, an add button, and a snackbar host. Named consumers:
 * the accounts, categories and tags lists in slice B, and later loans and goals.
 *
 * It knows nothing about what the rows are: a consumer maps its entities to [EntityRow]s (its
 * ViewModel's state, through a mapper such as `AccountRowMapper`) and decides what each row's
 * [RowAction]s do. There is no generic list ViewModel or base class on purpose.
 *
 * - **Rows.** Each row is an M3 `ListItem` with an optional leading badge ([RowGlyph]), a title, an
 *   optional supporting line, an optional money figure ([EntityRow.trailing], the accounts' balance) or short text
 *   that is not money ([EntityRow.trailingText], a goal's percentage, placed and stacked as the figure is) and, when
 *   it has [EntityRow.actions], a trailing overflow button that opens a menu of exactly those actions. The figure
 *   ends the title's line, and from a font scale of `STACK_FONT_SCALE` (1.5) sits under the supporting line, so a
 *   large amount never squeezes the title away. An optional [EntityRow.progress] meter is the last thing in the text
 *   column, under the supporting line and the stacked figure, with an optional [EntityRow.progressNote] under it. An
 *   optional [EntityRow.badge] pill follows the title when both fit beside the figure, and sits under the title when
 *   they do not, so it never squeezes the title. An [EntityRow.indent] row is inset by one spacing step.
 *   A row is tappable only when it has an [EntityRow.onClick].
 * - **Archived.** Shown only when there are archived rows, collapsed until the user taps the header
 *   (which says "Expanded" or "Collapsed" to TalkBack). The expanded state survives rotation.
 * - **Empty.** Once [loaded], with no active and no archived rows the [emptyMessage] shows, with the add action as
 *   a button when there is one.
 * - **Add.** [add] is both the floating action button (a labelled `+`) and the empty state's button.
 *   Null hides both, for a list whose add form does not exist yet.
 * - **Tab bar.** Under the floating tab bar, `LocalTabBarClearance` lifts the add button (and so the
 *   snackbar, which the scaffold keeps above it; with no add button the snackbar is lifted directly) and adds the
 *   same space below the last row, so the bar covers neither. It is zero wherever the bar is not drawn.
 *
 * @param title the screen name.
 * @param active the rows to offer, in display order.
 * @param archived the archived rows, in display order.
 * @param emptyMessage what the empty state says ("No accounts yet").
 * @param emptyDetail an optional second paragraph under [emptyMessage] (the Loans list explains what to add); null
 *   (the default) draws none.
 * @param onBack called when the header's Back is tapped, or null for no Back button: a tab-root list (the
 *   accounts tab) is reached from the tab bar, so it has nothing to go back to.
 * @param add the add action (its label is the spoken label of the `+` and the empty state's button
 *   text), or null for none.
 * @param snackbarHost where snackbars show; pass a `SnackbarHost` over the state the consumer's
 *   `UndoDeleteSnackbar` and messages use. Nothing by default.
 * @param loaded false until the consumer's first read has finished. While false, neither the rows nor
 *   the empty state are drawn (the header, Back and the add button stay), so an empty list never
 *   flashes "No accounts yet" before its rows arrive. True by default, for a list that is always known.
 * @param header an optional block drawn above the rows, such as the categories' Expense/Income switch;
 *   it shows before the first load and above the empty state. Null (the default) adds nothing.
 * @param subtitle an optional one-line caption under the title (the Recurring list's "3 active"); null (the default)
 *   draws none.
 * @param archivedLabel the string resource of the second section's toggle row, given the number of rows in it
 *   (`%1$d`); "Archived (n)" by default, "Paused and cancelled (n)" on the Recurring list.
 */
@Composable
fun EntityListScreen(
    title: String,
    active: List<EntityRow>,
    archived: List<EntityRow>,
    emptyMessage: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    add: RowAction? = null,
    snackbarHost: @Composable () -> Unit = {},
    loaded: Boolean = true,
    header: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    @StringRes archivedLabel: Int = R.string.entity_list_archived,
    emptyDetail: String? = null,
) {
    val spacing = PftTheme.spacing
    val backLabel = stringResource(R.string.form_back)
    val barClearance = LocalTabBarClearance.current
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }
    CollapsingHeaderScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        actions = { if (onBack != null) HeaderIconButton(PftSymbol.BACK, backLabel, onBack) },
        floatingActionButton = {
            if (add != null) {
                FloatingActionButton(onClick = add.onClick, modifier = Modifier.padding(bottom = barClearance)) {
                    Icon(painterResource(PftSymbol.ADD.res), contentDescription = add.label)
                }
            }
        },
        // With an add button the scaffold keeps the snackbar above it, and the button is lifted over the tab bar; with
        // none there is nothing to lift it, so make the room here (Budgets, until its form exists).
        snackbarHost = { Box(Modifier.padding(bottom = if (add == null) barClearance else 0.dp)) { snackbarHost() } },
    ) {
        if (header != null) item(key = HEADER_KEY) { header() }
        if (!loaded) return@CollapsingHeaderScaffold
        if (active.isEmpty() && archived.isEmpty()) {
            item { EmptyState(emptyMessage, actionLabel = add?.label, onAction = add?.onClick, detail = emptyDetail) }
        }
        if (active.isNotEmpty()) {
            item(key = ACTIVE_KEY) { EntitySection(active, Modifier.padding(top = spacing.sm)) }
        }
        if (archived.isNotEmpty()) {
            item(key = ARCHIVED_HEADER_KEY) {
                ArchivedHeader(archived.size, archivedLabel, archivedExpanded) { archivedExpanded = !archivedExpanded }
            }
            if (archivedExpanded) {
                item(key = ARCHIVED_KEY) { EntitySection(archived) }
            }
        }
        // Room below the last row, so neither the floating button nor the tab bar covers it.
        val roomBelow = (if (add != null) spacing.huge + spacing.huge else 0.dp) + barClearance
        if (roomBelow > 0.dp) item(key = FAB_CLEARANCE_KEY) { Spacer(Modifier.height(roomBelow)) }
    }
}

private const val HEADER_KEY = "entity-list-header"
private const val ACTIVE_KEY = "entity-list-active"
private const val ARCHIVED_HEADER_KEY = "entity-list-archived-header"
private const val ARCHIVED_KEY = "entity-list-archived"
private const val FAB_CLEARANCE_KEY = "entity-list-fab-clearance"

/** One [GroupedSection] island of [rows]. Internal so the progress-meter samples and goldens draw the real section. */
@Composable
internal fun EntitySection(
    rows: List<EntityRow>,
    modifier: Modifier = Modifier,
) {
    GroupedSection(modifier) {
        rows.forEach { entity ->
            row(onClick = entity.onClick) { key(entity.key) { EntityRowContent(entity) } }
        }
    }
}

@Composable
private fun EntityRowContent(entity: EntityRow) {
    val inset = if (entity.indent) PftTheme.spacing.xl else 0.dp
    // Beside the title the figure takes width the text needs: from STACK_FONT_SCALE it goes under it.
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    val figureBelow = stacked && (entity.trailing != null || entity.trailingText != null)
    ListItem(
        headlineContent = { RowHeadline(entity, showFigure = !figureBelow) },
        modifier = Modifier.padding(start = inset),
        supportingContent =
            if (entity.hasSupportingContent(figureBelow)) {
                { RowSupporting(entity, figureBelow) }
            } else {
                null
            },
        leadingContent =
            entity.glyph?.let { glyph -> { CategoryGlyph(glyph.source, glyph.label, glyph.colourKey) } },
        trailingContent = if (entity.actions.isEmpty()) null else ({ RowMenu(entity) }),
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** Whether the row has anything for the column under its title: words, a stacked figure, a meter or a note. */
private fun EntityRow.hasSupportingContent(figureBelow: Boolean): Boolean =
    supporting != null || figureBelow || progress != null || progressNote != null

/**
 * The title with its status pill ([TitleWithBadge]: beside it when both fit, under it when not) and, when
 * [showFigure], the row's money figure or [EntityRow.trailingText] at the end of the same line. The figure is a
 * [MoneyText], one merged node that speaks the direction and the amount once; the row's own text does not repeat it.
 * The title takes the rest of the line and wraps, so neither the pill nor the figure is ever squeezed into it.
 */
@Composable
private fun RowHeadline(
    entity: EntityRow,
    showFigure: Boolean,
) {
    val figure = entity.trailing.takeIf { showFigure }
    val words = entity.trailingText.takeIf { showFigure }
    val badge = entity.badge
    if (figure == null && words == null && badge == null) {
        Text(entity.title)
        return
    }
    val gap = Arrangement.spacedBy(PftTheme.spacing.sm)
    // A captioned figure is two lines tall: the title stays on its first line instead of centring against it.
    val align = if (figure?.caption != null) Alignment.Top else Alignment.CenterVertically
    Row(verticalAlignment = align, horizontalArrangement = gap) {
        val titleModifier = Modifier.weight(1f)
        if (badge == null) Text(entity.title, titleModifier) else TitleWithBadge(entity.title, badge, titleModifier)
        if (figure != null) RowFigure(figure, Alignment.End)
        words?.let { RowTrailingText(it) }
    }
}

/**
 * The supporting line, then, when [figureBelow], the money figure or trailing text under it, then the row's
 * [ProgressMeter] and the [EntityRow.progressNote] under it (the last things in the column, so they sit under
 * everything else the row says in words).
 */
@Composable
private fun RowSupporting(
    entity: EntityRow,
    figureBelow: Boolean,
) {
    val spacing = PftTheme.spacing
    Column {
        entity.supporting?.let { Text(it) }
        if (figureBelow) {
            entity.trailing?.let { RowFigure(it, Alignment.Start) }
            entity.trailingText?.let { RowTrailingText(it) }
        }
        entity.progress?.let { ProgressMeter(it, Modifier.padding(top = spacing.xs)) }
        entity.progressNote?.let {
            Text(
                it,
                Modifier.padding(top = spacing.xs),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * [EntityRow.trailingText] in the row amount's style and the strong text colour, so it matches the money figures of
 * other lists. The colour is stated because, stacked at large text, it would otherwise take the muted colour of the
 * supporting slot.
 */
@Composable
private fun RowTrailingText(words: String) =
    Text(words, color = MaterialTheme.colorScheme.onSurface, style = PftTheme.type.amountRow)

/** The overflow button of [entity] and the menu of exactly its actions. */
@Composable
private fun RowMenu(entity: EntityRow) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(PftSymbol.OVERFLOW.res),
                contentDescription = stringResource(R.string.entity_row_actions, entity.title),
                modifier = Modifier.size(ROW_ICON_SIZE),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entity.actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** The "Archived (n)" toggle row: at least 48dp tall, a button that announces whether it is open. */
@Composable
private fun ArchivedHeader(
    count: Int,
    @StringRes label: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val spacing = PftTheme.spacing
    val state =
        stringResource(if (expanded) R.string.entity_list_expanded else R.string.entity_list_collapsed)
    Row(
        Modifier
            .padding(top = spacing.lg)
            .fillMaxWidth()
            .heightIn(min = spacing.huge)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(horizontal = spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label, count),
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        Icon(
            painterResource((if (expanded) PftSymbol.EXPAND_LESS else PftSymbol.EXPAND_MORE).res),
            contentDescription = null,
            modifier = Modifier.size(ROW_ICON_SIZE),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
