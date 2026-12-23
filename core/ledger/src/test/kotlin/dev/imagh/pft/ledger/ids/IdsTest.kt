package dev.imagh.pft.ledger.ids

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class IdsTest :
    FunSpec({
        test("typed ids keep the text they were given") {
            UserId("u-1").value shouldBe "u-1"
            DeviceId("d-1").value shouldBe "d-1"
            AuditEntryId("a-1").value shouldBe "a-1"
            CategoryId("c-1").value shouldBe "c-1"
            TagId("t-1").value shouldBe "t-1"
        }

        test("a blank id is rejected, whatever the type") {
            shouldThrow<IllegalArgumentException> { UserId(" ") }
            shouldThrow<IllegalArgumentException> { DeviceId("") }
            shouldThrow<IllegalArgumentException> { AuditEntryId("\t") }
            shouldThrow<IllegalArgumentException> { CategoryId(" ") }
            shouldThrow<IllegalArgumentException> { TagId("") }
        }

        test("transaction and line ids keep their text and reject a blank one") {
            TransactionId("x-1").value shouldBe "x-1"
            TransactionLineId("l-1").value shouldBe "l-1"
            shouldThrow<IllegalArgumentException> { TransactionId(" ") }
            shouldThrow<IllegalArgumentException> { TransactionLineId("") }
        }

        test("budget and budget revision ids keep their text and reject a blank one") {
            BudgetId("b-1").value shouldBe "b-1"
            BudgetRevisionId("r-1").value shouldBe "r-1"
            shouldThrow<IllegalArgumentException> { BudgetId(" ") }
            shouldThrow<IllegalArgumentException> { BudgetRevisionId("") }
        }

        test("recurring rule and occurrence ids keep their text and reject a blank one") {
            RecurringRuleId("r-1").value shouldBe "r-1"
            OccurrenceId("o-1").value shouldBe "o-1"
            shouldThrow<IllegalArgumentException> { RecurringRuleId(" ") }
            shouldThrow<IllegalArgumentException> { OccurrenceId("") }
        }

        test("a loan id keeps its text and rejects a blank one") {
            LoanId("l-1").value shouldBe "l-1"
            shouldThrow<IllegalArgumentException> { LoanId(" ") }
            shouldThrow<IllegalArgumentException> { LoanId("") }
        }

        test("a GoalId holds its value and refuses a blank one") {
            GoalId("g-1").value shouldBe "g-1"
            shouldThrow<IllegalArgumentException> { GoalId(" ") }
            shouldThrow<IllegalArgumentException> { GoalId("") }
        }

        test("ids of different entities are distinct types with equal text") {
            (UserId("same") as EntityId).value shouldBe (DeviceId("same") as EntityId).value
            (UserId("same") as Any == DeviceId("same") as Any) shouldBe false
        }
    })
