package dev.imagh.pft.recurring.fakes

import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleRepository

/**
 * A [RecurringRuleRepository] that works as [inner] does until [armed] is set, after which every [insert] and
 * [update] throws an unexpected store failure (a fixed message). It lets a test fail a rule write that comes
 * **after** other real writes in one service call, to prove the call is all or nothing.
 */
internal class FailingRuleWrites(
    private val inner: RecurringRuleRepository,
) : RecurringRuleRepository by inner {
    /** Set once the setup is done; from then on a rule write fails. */
    var armed = false

    override suspend fun insert(entity: RecurringRule) {
        check(!armed) { "The store failed" }
        inner.insert(entity)
    }

    override suspend fun update(entity: RecurringRule) {
        check(!armed) { "The store failed" }
        inner.update(entity)
    }
}
