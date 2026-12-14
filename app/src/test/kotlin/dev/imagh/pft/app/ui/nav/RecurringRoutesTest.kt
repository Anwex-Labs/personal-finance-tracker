package dev.imagh.pft.app.ui.nav

import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The recurring routes (slice E E4b, plan ED15): the list takes no argument, and the detail and the form take only a
 * rule's id, encoded, because the id arrives at the other end as untrusted text. The form and the detail
 * are registered by E4c and E4d.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringRoutesTest {
    @Test
    fun `the list is a route of its own with no argument`() {
        Routes.RECURRING shouldBe "recurring"
    }

    @Test
    fun `the detail carries only the rule's id`() {
        Routes.recurringDetail("r-1") shouldBe "recurring/detail?id=r-1"
        Routes.RECURRING_DETAIL shouldBe "recurring/detail?id={id}"
    }

    @Test
    fun `the form is for a new rule with no id and for a rule with its id`() {
        Routes.recurringEdit() shouldBe "recurring/edit"
        Routes.recurringEdit("r-1") shouldBe "recurring/edit?id=r-1"
        Routes.RECURRING_EDIT shouldBe "recurring/edit?id={id}"
    }

    @Test
    fun `an id is encoded, so nothing in it can add or end an argument`() {
        Routes.recurringDetail("a b&id=x#y") shouldBe "recurring/detail?id=a%20b%26id%3Dx%23y"
        Routes.recurringEdit("a b&id=x#y") shouldBe "recurring/edit?id=a%20b%26id%3Dx%23y"
    }
}
