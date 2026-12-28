package dev.imagh.pft.app.ui.lock

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.imagh.pft.app.QuickAddActivity
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.DeviceAuthenticator
import dev.imagh.pft.app.security.LockState

/** The key the content's saved state is kept under while the app is locked. */
private const val CONTENT_KEY = "lock-gate-content"

/**
 * The gate in front of the app (plan HD4). [content] is composed **only** while [lock] says [LockState.Unlocked];
 * in every other state it is not in the composition, so it has no semantics tree for an accessibility service to read
 * and its dialogs, sheets and menus (windows of their own) are dismissed with it. [LockScreen] is drawn instead.
 *
 * **Coming back.** The content sits in a saveable-state holder, so what it keeps in `rememberSaveable` (an open
 * sheet or menu, an expanded section, the saved state of each navigation entry) returns at the next unlock, also
 * across an activity recreation while locked. ViewModels live in the activity's store and are not touched. The
 * navigation back stack is not the holder's: the caller keeps its navigation controller above the gate.
 *
 * **Quick add.** The lock screen's "Add transaction" starts [QuickAddActivity] by name, with nothing in the intent,
 * and leaves [lock] as it is (plan HD17). It is offered only once a prompt has ended, so no prompt is due or showing
 * when it is tapped, and coming back from it asks for none.
 *
 * **Prompting.** Each time the app becomes locked ([LockState.Locked] with no result) the prompt is asked for, once,
 * when the screen is resumed. After a prompt ends without unlocking, only the "Unlock" button asks again.
 *
 * The state is collected without regard to the lifecycle, so a relock at the return from the background is seen at
 * once. It must be drawn inside an activity, which the platform prompt needs.
 *
 * @param lock the process's one app lock.
 * @param authenticator shows the phone's prompt.
 * @param modifier applied to the lock screen only; [content] takes its own.
 */
@Composable
fun LockGate(
    lock: AppLock,
    authenticator: DeviceAuthenticator,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state by lock.state.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { checkNotNull(context.activity()) { "the lock gate needs an activity" } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val saved = rememberSaveableStateHolder()

    LaunchedEffect(lock, authenticator, activity, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            lock.state.collect { if (it == LockState.Locked()) prompt(lock, authenticator, activity) }
        }
    }

    if (state == LockState.Unlocked) {
        saved.SaveableStateProvider(CONTENT_KEY) { content() }
    } else {
        LockScreen(
            state,
            onUnlock = { prompt(lock, authenticator, activity) },
            onOpenSecuritySettings = { activity.openSecuritySettings() },
            onAddTransaction = { activity.openQuickAdd(lock) },
            modifier = modifier,
        )
    }
}

/**
 * Shows one prompt, if [lock] lets one start, and reports how it ended. The callback holds [lock] only, never
 * anything of the activity, so a result that arrives after a recreation still reaches the process's lock. A prompt
 * that throws is reported as failed, which leaves the app locked with "Unlock" to try again.
 */
private fun prompt(
    lock: AppLock,
    authenticator: DeviceAuthenticator,
    activity: Activity,
) {
    if (!lock.beginAuth()) return
    runCatching { authenticator.authenticate(activity, reportTo(lock)) }
        .onFailure { lock.authEnded(AuthResult.FAILED) }
}

/** What the authenticator is given to report to. */
private fun reportTo(lock: AppLock): (AuthResult) -> Unit =
    { result -> if (result == AuthResult.SUCCESS) lock.authSucceeded() else lock.authEnded(result) }

/** The activity this context belongs to, or null. */
private fun Context.activity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/**
 * Starts quick add. Nothing while a prompt is showing: a tap on "Add transaction" that lands before the screen has
 * redrawn after "Unlock" must not open a screen over the prompt.
 */
private fun Context.openQuickAdd(lock: AppLock) {
    if (lock.state.value !is LockState.Locked) return
    startActivity(Intent(this, QuickAddActivity::class.java))
}

/**
 * Opens the phone's security settings, where a screen lock is set. An implicit system intent with no data and no
 * extras. A phone with nothing to handle it stays on the lock screen, whose text already says what to do.
 */
private fun Context.openSecuritySettings() {
    try {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        // Nothing to open: stay locked.
    }
}
