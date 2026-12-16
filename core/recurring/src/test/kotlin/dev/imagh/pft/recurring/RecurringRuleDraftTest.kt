package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private val TODAY = day(2026, 12, 7)

private fun startingOn(start: java.time.LocalDate) = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null)

/** What a new rule must satisfy before anything is written (plan ED4); the check is pure. */
class RecurringRuleDraftTest :
    FunSpec({
        test("a valid draft comes back with its name trimmed") {
            aDraft(name = "  Rent  ").validated(TODAY) shouldBe aDraft(name = "Rent")
        }

        context("the name") {
            test("blank is refused") { shouldThrow<LedgerError.BlankName> { aDraft(name = "   ").validated(TODAY) } }

            test("one character over the limit is refused, the limit itself is fine") {
                aDraft(name = "x".repeat(LedgerLimits.MAX_NAME_LENGTH)).validated(TODAY)
                shouldThrow<LedgerError.NameTooLong> {
                    aDraft(name = "x".repeat(LedgerLimits.MAX_NAME_LENGTH + 1)).validated(TODAY)
                }
            }
        }

        context("the amount") {
            test(
                "zero is refused",
            ) { shouldThrow<LedgerError.AmountNotPositive> { aDraft(amount = 0).validated(TODAY) } }

            test("more than the ledger's maximum is refused") {
                shouldThrow<LedgerError.AmountTooLarge> {
                    aDraft(amount = LedgerLimits.MAX_AMOUNT.value + 1).validated(TODAY)
                }
                aDraft(amount = LedgerLimits.MAX_AMOUNT.value).validated(TODAY)
            }
        }

        context("kind, type and accounts") {
            test("a subscription that is income is refused") {
                shouldThrow<LedgerError.KindMismatch> {
                    aDraft(kind = RuleKind.SUBSCRIPTION, type = TransactionType.INCOME).validated(TODAY)
                }
            }

            test("an EMI draft is refused as managed by its loan, whatever its type, even an otherwise valid one") {
                shouldThrow<LedgerError.ManagedByLoan> { aDraft(kind = RuleKind.EMI).validated(TODAY) }
                shouldThrow<LedgerError.ManagedByLoan> {
                    aDraft(kind = RuleKind.EMI, type = TransactionType.INCOME).validated(TODAY)
                }
            }

            test("a subscription that is an expense is fine") {
                aDraft(kind = RuleKind.SUBSCRIPTION).validated(TODAY)
            }

            test("a transfer to the same account is refused") {
                shouldThrow<LedgerError.SameAccount> {
                    aDraft(type = TransactionType.TRANSFER, toAccountId = "a1", categoryId = null).validated(TODAY)
                }
            }

            test("a transfer with a category is refused") {
                shouldThrow<LedgerError.TransferCannotBeItemised> {
                    aDraft(type = TransactionType.TRANSFER, toAccountId = "a2", categoryId = "c1").validated(TODAY)
                }
            }

            test("a transfer with no destination is refused as an account that is not there") {
                shouldThrow<LedgerError.NotFound> {
                    aDraft(type = TransactionType.TRANSFER, toAccountId = null, categoryId = null).validated(TODAY)
                }
            }

            test("a valid transfer is fine") {
                aDraft(type = TransactionType.TRANSFER, toAccountId = "a2", categoryId = null).validated(TODAY)
            }

            test("an expense with a destination is refused") {
                shouldThrow<LedgerError.InvalidRange> { aDraft(toAccountId = "a2").validated(TODAY) }
            }

            test("an income with a destination is refused") {
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(type = TransactionType.INCOME, toAccountId = "a2").validated(TODAY)
                }
            }
        }

        context("the schedule") {
            test("a schedule with both an end date and a count is refused") {
                val both = RecurrenceSchedule(Frequency.MONTHLY, 1, TODAY, day(2027, 1, 1), 3)
                shouldThrow<LedgerError.InvalidRange> { aDraft(schedule = both).validated(TODAY) }
            }

            test("a start 366 days ago is accepted") {
                aDraft(schedule = startingOn(TODAY.minusDays(366))).validated(TODAY)
            }

            test("a start 367 days ago is refused") {
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(schedule = startingOn(TODAY.minusDays(367))).validated(TODAY)
                }
            }

            test("a start today and a start in the future are fine") {
                aDraft(schedule = startingOn(TODAY)).validated(TODAY)
                aDraft(schedule = startingOn(TODAY.plusYears(3))).validated(TODAY)
            }

            test("the limit moves with today") {
                val start = day(2026, 1, 1)
                aDraft(schedule = startingOn(start)).validated(start.plusDays(366))
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(schedule = startingOn(start)).validated(start.plusDays(367))
                }
            }
        }

        test("the ids are carried through unchanged") {
            aDraft(accountId = "a9").validated(TODAY).accountId shouldBe AccountId("a9")
        }
    })
