package dev.imagh.pft.recurring

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RecurringLimitsTest :
    FunSpec({
        // The values are part of the product's rules (plan ED19, PRD R-1), so a change must be deliberate.
        test("the limits are the ones the plan fixes") {
            RecurringLimits.MAX_EVERY shouldBe 99
            RecurringLimits.MAX_COUNT shouldBe 1_200
            RecurringLimits.MAX_PAST_START_DAYS shouldBe 366
            RecurringLimits.LOOKAHEAD_DAYS shouldBe 7
            RecurringLimits.MAX_LOOKAHEAD_DAYS shouldBe 366
            RecurringLimits.HOME_ROWS shouldBe 3
            RecurringLimits.DETAIL_DATES shouldBe 24
        }
    })
