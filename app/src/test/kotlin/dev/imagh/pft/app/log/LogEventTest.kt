package dev.imagh.pft.app.log

import dev.imagh.pft.app.security.DbKeyUnavailable.Reason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

/** How each [LogEvent] renders: the exact line is the contract the logcat check (plan §11) relies on. */
class LogEventTest {
    @Test
    fun `db_opened renders the schema version and whole milliseconds`() {
        val event = LogEvent.DbOpened(schemaVersion = 1, took = Duration.ofMillis(12))
        assertEquals("db_opened schema=1 ms=12", event.line())
    }

    @Test
    fun `db_key_unavailable renders the reason code`() {
        assertEquals("db_key_unavailable reason=KEK_MISSING", LogEvent.DbKeyUnavailable(Reason.KEK_MISSING).line())
    }

    @Test
    fun `identity_corrupt is only its name, with no fields`() {
        assertEquals("identity_corrupt", LogEvent.IdentityCorrupt.line())
    }

    @Test
    fun `setup_failed is only its name, with no exception, message, name or id`() {
        assertEquals("setup_failed", LogEvent.SetupFailed.line())
    }

    @Test
    fun `setup_completed is only its name, with no name, label or id`() {
        assertEquals("setup_completed", LogEvent.SetupCompleted.line())
    }

    @Test
    fun `entity_action_failed renders the kind and the action codes`() {
        assertEquals(
            "entity_action_failed kind=ACCOUNT action=ARCHIVE",
            LogEvent.EntityActionFailed(EntityKind.ACCOUNT, EntityAction.ARCHIVE).line(),
        )
    }

    @Test
    fun `entity_save_failed renders only the kind code`() {
        assertEquals("entity_save_failed kind=ACCOUNT", LogEvent.EntitySaveFailed(EntityKind.ACCOUNT).line())
    }

    @Test
    fun `entity_save_failed renders a loan by its kind code only`() {
        assertEquals("entity_save_failed kind=LOAN", LogEvent.EntitySaveFailed(EntityKind.LOAN).line())
    }

    @Test
    fun `entity_save_failed renders a setting by its kind code only`() {
        assertEquals("entity_save_failed kind=SETTING", LogEvent.EntitySaveFailed(EntityKind.SETTING).line())
    }

    @Test
    fun `entity_action_failed renders a category reorder`() {
        assertEquals(
            "entity_action_failed kind=CATEGORY action=REORDER",
            LogEvent.EntityActionFailed(EntityKind.CATEGORY, EntityAction.REORDER).line(),
        )
    }

    @Test
    fun `entity_action_failed renders a transaction verify`() {
        assertEquals(
            "entity_action_failed kind=TRANSACTION action=VERIFY",
            LogEvent.EntityActionFailed(EntityKind.TRANSACTION, EntityAction.VERIFY).line(),
        )
    }

    @Test
    fun `a transaction save failure renders only the kind code`() {
        assertEquals("entity_save_failed kind=TRANSACTION", LogEvent.EntitySaveFailed(EntityKind.TRANSACTION).line())
    }

    @Test
    fun `entity events render a tag by its kind code only`() {
        assertEquals("entity_save_failed kind=TAG", LogEvent.EntitySaveFailed(EntityKind.TAG).line())
        assertEquals(
            "entity_action_failed kind=TAG action=DELETE",
            LogEvent.EntityActionFailed(EntityKind.TAG, EntityAction.DELETE).line(),
        )
    }

    @Test
    fun `entity_action_failed renders a recurring rule pause, resume and cancel by their codes only`() {
        assertEquals(
            "entity_action_failed kind=RECURRING_RULE action=PAUSE",
            LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, EntityAction.PAUSE).line(),
        )
        assertEquals(
            "entity_action_failed kind=RECURRING_RULE action=RESUME",
            LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, EntityAction.RESUME).line(),
        )
        assertEquals(
            "entity_action_failed kind=RECURRING_RULE action=CANCEL",
            LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, EntityAction.CANCEL).line(),
        )
    }

    @Test
    fun `recurring_catch_up_ran renders four counts and whole milliseconds, nothing else`() {
        val event =
            LogEvent.RecurringCatchUpRan(
                created = 3,
                pending = 2,
                blocked = 1,
                failedRules = 4,
                took = Duration.ofNanos(12_999_999),
            )
        assertEquals("recurring_catch_up_ran created=3 pending=2 blocked=1 failed_rules=4 ms=12", event.line())
    }

    @Test
    fun `recurring_catch_up_failed is only its name, with no exception, rule, amount or date`() {
        assertEquals("recurring_catch_up_failed", LogEvent.RecurringCatchUpFailed.line())
    }

    @Test
    fun `a zero duration renders as 0 ms`() {
        assertEquals("db_opened schema=1 ms=0", LogEvent.DbOpened(1, Duration.ZERO).line())
    }

    @Test
    fun `a duration over a minute renders as integer milliseconds`() {
        assertEquals("db_opened schema=2 ms=61500", LogEvent.DbOpened(2, Duration.ofMillis(61_500)).line())
    }

    @Test
    fun `sub-millisecond precision is dropped, not rounded up or shown as a fraction`() {
        assertEquals("db_opened schema=1 ms=3", LogEvent.DbOpened(1, Duration.ofNanos(3_999_999)).line())
    }
}
