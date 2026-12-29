package dev.imagh.pft.app.ui.settings

import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.GroupedSectionDefaults
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.SectionHeading

private val CHEVRON_SIZE = 24.dp

/** The "Lock after" choices as the sheet lists them: the shortest time first. */
private val LOCK_CHOICES = AutoLockTimeout.entries.sortedBy { it.millis }

/** The words for one "Lock after" choice, on Settings and on Diagnostics. */
internal fun lockLabelRes(option: AutoLockTimeout): Int =
    when (option) {
        AutoLockTimeout.IMMEDIATELY -> R.string.settings_lock_immediately
        AutoLockTimeout.S30 -> R.string.settings_lock_30_seconds
        AutoLockTimeout.M1 -> R.string.settings_lock_1_minute
        AutoLockTimeout.M5 -> R.string.settings_lock_5_minutes
        AutoLockTimeout.M15 -> R.string.settings_lock_15_minutes
    }

/**
 * The Settings screen (slice H1c, plan HD7), a pushed screen with a Back arrow, in two sections.
 *
 * - **Security**: "Lock after" and its saved choice. A tap opens a sheet of the five choices; picking one reports it
 *   and closes the sheet. Until the choice has been read the row shows no value and cannot be tapped. A failed save is
 *   said in a fixed message under the section.
 * - **About**: "Diagnostics" (only when [onOpenDiagnostics] is given) and the app's version.
 *
 * Each row is one node for a screen reader: its name and value, spoken once, and a button where it can be tapped.
 * Whether the sheet is open is saved with the screen, so it is still open after the screen is restored (a rotation,
 * or an unlock after a relock).
 *
 * @param state the "Lock after" choice and how saving it went.
 * @param versionName the installed app's version name.
 * @param versionCode the installed app's version code.
 * @param back pops to where Settings was opened from (More).
 * @param onLockAfterChosen called with the choice picked in the sheet.
 * @param onOpenDiagnostics opens the diagnostics screen; null draws no such row.
 */
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    versionName: String,
    versionCode: Long,
    back: () -> Unit,
    onLockAfterChosen: (AutoLockTimeout) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val backLabel = stringResource(R.string.form_back)
    CollapsingHeaderScaffold(
        title = stringResource(R.string.settings_title),
        modifier = modifier,
        actions = { HeaderIconButton(PftSymbol.BACK, backLabel, back) },
    ) {
        item {
            SectionHeading(stringResource(R.string.settings_security))
            GroupedSection {
                row { LockAfterRow(state.lockAfter) { choosing = true } }
            }
            if (state.saveFailed) SaveFailedMessage()
        }
        item {
            SectionHeading(stringResource(R.string.settings_about))
            GroupedSection {
                if (onOpenDiagnostics != null) row { DiagnosticsRow(onOpenDiagnostics) }
                row { VersionRow(versionName, versionCode) }
            }
        }
    }
    val lockAfter = state.lockAfter
    if (choosing && lockAfter != null) {
        LockAfterSheet(lockAfter, onPick = onLockAfterChosen, onDismiss = { choosing = false })
    }
}

/**
 * Settings wired to its [SettingsViewModel]: the only place that touches the ViewModel and the package manager.
 *
 * @param services the open object graph the setting is read and saved through.
 * @param lock the process's app lock, which takes a saved choice at once.
 * @param back pops to where Settings was opened from.
 * @param onOpenDiagnostics opens the diagnostics screen; null (the default) draws no Diagnostics row.
 */
@Composable
internal fun SettingsRoute(
    services: AppServices,
    lock: AppLock,
    back: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    val factory = remember(services, lock) { SettingsViewModel.factory(services.settings, lock) }
    val viewModel: SettingsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val installed =
        remember(context) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        }
    SettingsScreen(
        state,
        versionName = installed.versionName.orEmpty(),
        versionCode = installed.longVersionCode,
        back = back,
        onLockAfterChosen = viewModel::onLockAfterChosen,
        modifier = modifier,
        onOpenDiagnostics = onOpenDiagnostics,
    )
}

/**
 * "Lock after" and the saved choice; tappable once it is known. The click is on the `ListItem` itself, not on the
 * section's row, so a screen reader is given one button that says both, rather than an unnamed button around the text.
 */
@Composable
private fun LockAfterRow(
    lockAfter: AutoLockTimeout?,
    open: () -> Unit,
) {
    val value = lockAfter?.let { stringResource(lockLabelRes(it)) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_lock_after)) },
        modifier = if (value == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open),
        trailingContent = value?.let { { Text(it, style = MaterialTheme.typography.bodyLarge) } },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** "Diagnostics" with a chevron: one button. */
@Composable
private fun DiagnosticsRow(open: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_diagnostics)) },
        modifier = Modifier.clickable(role = Role.Button, onClick = open),
        trailingContent = {
            Icon(
                painterResource(PftSymbol.CHEVRON_RIGHT.res),
                contentDescription = null,
                modifier = Modifier.size(CHEVRON_SIZE),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** "Version 0.1.0 (1)": information only. */
@Composable
private fun VersionRow(
    name: String,
    code: Long,
) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_version)) },
        trailingContent = {
            Text(
                stringResource(R.string.settings_version_value, name, code),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** The fixed words for a choice that could not be saved, announced when they appear. */
@Composable
private fun SaveFailedMessage() {
    Text(
        stringResource(R.string.form_save_failed),
        modifier =
            Modifier
                .padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm)
                .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * The sheet that asks how long after leaving the app it locks: [LOCK_CHOICES] as single-choice radio rows in one
 * `selectableGroup`, each a 48dp target that speaks its words and whether it is selected. A tap reports the choice
 * once (a later tap while the sheet slides out is ignored) and closes the sheet; dismissing reports nothing. It
 * scrolls, so every choice can be reached in a short window.
 */
@Composable
private fun LockAfterSheet(
    selected: AutoLockTimeout,
    onPick: (AutoLockTimeout) -> Unit,
    onDismiss: () -> Unit,
) {
    PftBottomSheet(title = stringResource(R.string.settings_lock_after), onDismiss = onDismiss) { close ->
        var picked by remember { mutableStateOf(false) }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PftTheme.spacing.gutter)
                .padding(bottom = PftTheme.spacing.lg),
        ) {
            Text(
                stringResource(R.string.settings_lock_after_explanation),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Column(Modifier.selectableGroup()) {
                LOCK_CHOICES.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = PftTheme.spacing.huge)
                            .selectable(
                                selected = option == selected,
                                role = Role.RadioButton,
                                onClick = {
                                    if (!picked) {
                                        picked = true
                                        onPick(option)
                                        close()
                                    }
                                },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PftTheme.spacing.sm),
                    ) {
                        // The row is the control and speaks its words once; the button only draws the state.
                        RadioButton(selected = option == selected, onClick = null)
                        Text(stringResource(lockLabelRes(option)), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
