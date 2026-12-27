package dev.imagh.pft.app.ui.lock

import androidx.annotation.StringRes
import dev.imagh.pft.R
import dev.imagh.pft.app.security.AuthResult
import dev.imagh.pft.app.security.LockState

/*
 * The words of the lock screen: a fixed string for each state and each way a prompt can end. Every one is a resource
 * with no argument, so no name, amount or platform error text can reach the screen.
 */

/** The lock screen's title: a phone with no screen lock is asked to set one, every other closed state is "locked". */
@StringRes
internal fun lockTitle(state: LockState): Int =
    when (state) {
        LockState.Unavailable -> R.string.lock_title_no_screen_lock
        is LockState.Locked, LockState.Authenticating, LockState.Unlocked -> R.string.lock_title
    }

/** The line under the title, or null while there is nothing to say (no prompt has ended yet). */
@StringRes
internal fun lockMessage(state: LockState): Int? =
    when (state) {
        LockState.Unavailable -> R.string.lock_no_screen_lock
        is LockState.Locked -> state.lastResult?.let(::outcomeMessage)
        LockState.Authenticating, LockState.Unlocked -> null
    }

/** How a prompt that did not unlock ended. */
@StringRes
private fun outcomeMessage(result: AuthResult): Int =
    when (result) {
        AuthResult.CANCELLED -> R.string.lock_cancelled
        AuthResult.LOCKED_OUT -> R.string.lock_locked_out
        AuthResult.UNAVAILABLE -> R.string.lock_unavailable
        // The lock records a success reported as an ending as FAILED, so SUCCESS does not arrive here.
        AuthResult.FAILED, AuthResult.SUCCESS -> R.string.lock_failed
    }
