package dev.imagh.pft.app.ui.common

import androidx.annotation.StringRes
import dev.imagh.pft.R
import dev.imagh.pft.app.log.EntityAction

/**
 * The fixed "Couldn't ... Try again." message a list shows in a snackbar when this action fails
 * unexpectedly. It names the action and nothing else: never a record's name and never exception
 * text (SEC-5). Shared by the accounts and categories lists (and tags, B5b).
 */
@StringRes
internal fun EntityAction.failureRes(): Int =
    when (this) {
        EntityAction.ARCHIVE -> R.string.entity_failed_archive
        EntityAction.UNARCHIVE -> R.string.entity_failed_unarchive
        EntityAction.DELETE -> R.string.entity_failed_delete
        EntityAction.RESTORE -> R.string.entity_failed_restore
        EntityAction.REORDER -> R.string.entity_failed_reorder
        EntityAction.VERIFY -> R.string.entity_failed_verify
        EntityAction.PIN_TO_HOME -> R.string.entity_failed_pin_home
        EntityAction.CONFIRM -> R.string.entity_failed_confirm
        EntityAction.SKIP -> R.string.entity_failed_skip
        EntityAction.PAUSE -> R.string.entity_failed_pause
        EntityAction.RESUME -> R.string.entity_failed_resume
        EntityAction.CANCEL -> R.string.entity_failed_cancel
        EntityAction.CLOSE,
        EntityAction.REOPEN,
        EntityAction.LINK_LOAN,
        EntityAction.UNLINK_LOAN,
        EntityAction.CONVERT,
        EntityAction.LINK_GOAL,
        EntityAction.UNLINK_GOAL,
        -> linkFailureRes()
    }

/** The text of a loan or goal action failing (its own function so [failureRes] stays within detekt's limit). */
@StringRes
private fun EntityAction.linkFailureRes(): Int =
    when (this) {
        EntityAction.CLOSE -> R.string.entity_failed_close
        EntityAction.LINK_LOAN -> R.string.entity_failed_link_loan
        EntityAction.UNLINK_LOAN -> R.string.entity_failed_unlink_loan
        EntityAction.CONVERT -> R.string.entity_failed_convert
        EntityAction.LINK_GOAL -> R.string.entity_failed_link_goal
        EntityAction.UNLINK_GOAL -> R.string.entity_failed_unlink_goal
        else -> R.string.entity_failed_reopen
    }
