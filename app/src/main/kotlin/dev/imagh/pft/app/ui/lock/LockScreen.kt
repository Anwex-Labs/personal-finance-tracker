package dev.imagh.pft.app.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.LockState
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs

/** The side of the tile that holds the lock symbol, and of the symbol on it (the approved mockup). */
private val TILE_SIZE = 88.dp
private val SYMBOL_SIZE = 40.dp

/**
 * What is drawn instead of the app while it is locked: a lock tile, the title, a fixed line about how the last prompt
 * ended, and at the bottom (the thumb zone) what the state offers. It holds **no app data**: every word is a fixed
 * resource ([lockTitle], [lockMessage]).
 *
 * - [LockState.Locked] with no result and [LockState.Authenticating]: title only; the phone's own prompt is over it, or
 *   about to be.
 * - [LockState.Locked] with a result: the outcome, "Unlock" and, below it, "Add transaction" (quick add, plan HD17).
 * - [LockState.Unavailable]: what to do and "Open security settings".
 *
 * The middle scrolls, so large text never pushes the buttons off the screen.
 *
 * @param state why the app is closed; [LockState.Unlocked] is never drawn here (the gate draws the app).
 * @param onUnlock asks for a new prompt.
 * @param onOpenSecuritySettings opens the phone's security settings.
 * @param onAddTransaction opens quick add, which adds a transaction and leaves the app locked.
 */
@Composable
internal fun LockScreen(
    state: LockState,
    onUnlock: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onAddTransaction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PftTheme.spacing
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xxl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LockTile()
            Spacer(Modifier.height(spacing.xl))
            Text(
                stringResource(lockTitle(state)),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            lockMessage(state)?.let { message ->
                Spacer(Modifier.height(spacing.md))
                Text(
                    stringResource(message),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        LockActions(state, onUnlock, onOpenSecuritySettings, onAddTransaction)
    }
}

/** The lock symbol on its tile. Decorative: the title beside it says what is shown. */
@Composable
private fun LockTile() {
    Surface(
        Modifier.size(TILE_SIZE),
        shape = PftTheme.shapes.glyph,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(PftSymbol.LOCK.res),
                contentDescription = null,
                Modifier.size(SYMBOL_SIZE),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** The bottom of the screen: what [state] offers, or nothing while a prompt is due or showing. */
@Composable
private fun LockActions(
    state: LockState,
    onUnlock: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onAddTransaction: () -> Unit,
) {
    val spacing = PftTheme.spacing
    val button = Modifier.fillMaxWidth().heightIn(min = spacing.huge + spacing.sm)
    Column(
        Modifier.fillMaxWidth().padding(start = spacing.gutter, end = spacing.gutter, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (state == LockState.Unavailable) {
            Button(onOpenSecuritySettings, button) { Text(stringResource(R.string.lock_security_settings)) }
        } else if (state is LockState.Locked && state.lastResult != null) {
            Button(onUnlock, button) { Text(stringResource(R.string.lock_unlock)) }
            OutlinedButton(onAddTransaction, button) { Text(stringResource(R.string.quick_add_title)) }
        }
    }
}

@PreviewLightDark
@Composable
internal fun LockScreenPreview() {
    PftTheme(ThemePrefs(dynamicColor = false)) {
        Surface(color = PftTheme.surfaces.canvas) {
            LockScreen(
                LockState.Locked(AuthResult.CANCELLED),
                onUnlock = {},
                onOpenSecuritySettings = {},
                onAddTransaction = {},
            )
        }
    }
}
