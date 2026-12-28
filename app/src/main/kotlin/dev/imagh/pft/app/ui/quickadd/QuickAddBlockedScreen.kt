package dev.imagh.pft.app.ui.quickadd

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.BottomActionBar
import dev.imagh.pft.app.ui.common.BottomBarAction
import dev.imagh.pft.app.ui.common.EmptyState

/**
 * What quick add shows when it cannot offer the form: a fixed line saying why, and Close in the thumb zone. It holds
 * no app data. The line scrolls, so large text never pushes the button off the screen.
 *
 * @param message what to do before quick add works.
 * @param onClose called when Close is tapped.
 */
@Composable
internal fun QuickAddBlockedScreen(
    @StringRes message: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            EmptyState(stringResource(message))
        }
        BottomActionBar(primary = BottomBarAction(stringResource(R.string.quick_add_close), onClick = onClose))
    }
}
