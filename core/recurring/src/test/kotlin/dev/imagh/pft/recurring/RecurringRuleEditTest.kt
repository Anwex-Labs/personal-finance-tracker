package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun transfer() = aRule(type = TransactionType.TRANSFER, toAccountId = "a2", categoryId = null)

/** What an edit must satisfy, judged against the rule it changes (plan ED4, §12 Q1); the check is pure. */
class RecurringRuleEditTest :
    FunSpec({
        test("an edit that changes nothing validates unchanged") {
            val rule = aRule()
            anEdit(rule).validated(rule) shouldBe anEdit(rule)
        }

        test("the name is trimmed, and blank or too long is refused") {
            val rule = aRule()
            anEdit(rule, name = "  Flat rent ").validated(rule).name shouldBe "Flat rent"
            shouldThrow<LedgerError.BlankName> { anEdit(rule, name = " ").validated(rule) }
            shouldThrow<LedgerError.NameTooLong> {
                anEdit(rule, name = "x".repeat(LedgerLimits.MAX_NAME_LENGTH + 1)).validated(rule)
            }
        }

        test("the amount must be positive and within the maximum") {
            val rule = aRule()
            shouldThrow<LedgerError.AmountNotPositive> { anEdit(rule, amount = 0).validated(rule) }
            shouldThrow<LedgerError.AmountTooLarge> {
                anEdit(rule, amount = LedgerLimits.MAX_AMOUNT.value + 1).validated(rule)
            }
        }

        test("an expense or income rule cannot gain a destination account") {
            val rule = aRule()
            shouldThrow<LedgerError.InvalidRange> { anEdit(rule, toAccountId = AccountId("a2")).validated(rule) }
        }

        test("a transfer cannot lose its destination, gain a category or go to its own source account") {
            val rule = transfer()
            shouldThrow<LedgerError.NotFound> { anEdit(rule, toAccountId = null).validated(rule) }
            shouldThrow<LedgerError.TransferCannotBeItemised> {
                anEdit(rule, categoryId = CategoryId("c1")).validated(rule)
            }
            shouldThrow<LedgerError.SameAccount> { anEdit(rule, toAccountId = rule.accountId).validated(rule) }
            shouldThrow<LedgerError.SameAccount> { anEdit(rule, accountId = AccountId("a2")).validated(rule) }
        }

        test("an end date before the start is refused, and a date and a count together are refused") {
            val rule = aRule()
            shouldThrow<LedgerError.InvalidRange> { anEdit(rule, endDate = day(2026, 10, 31)).validated(rule) }
            shouldThrow<LedgerError.InvalidRange> {
                anEdit(rule, endDate = day(2027, 1, 1), maxCount = 3).validated(rule)
            }
            anEdit(rule, endDate = day(2026, 11, 1)).validated(rule)
        }

        test("a count outside 1 to the maximum is refused") {
            val rule = aRule()
            shouldThrow<LedgerError.InvalidRange> { anEdit(rule, maxCount = 0).validated(rule) }
            shouldThrow<LedgerError.InvalidRange> {
                anEdit(rule, maxCount = RecurringLimits.MAX_COUNT + 1).validated(rule)
            }
            anEdit(rule, maxCount = RecurringLimits.MAX_COUNT).validated(rule)
        }

        test("an old start date is not refused: the 366-day limit is for new rules") {
            val rule = aRule(startDate = day(2020, 1, 1))
            anEdit(rule, name = "Old rent").validated(rule)
        }

        context("applying an edit") {
            test("changes exactly the editable fields and leaves kind, type, schedule, status and meta alone") {
                val rule =
                    aRule(kind = RuleKind.SUBSCRIPTION, status = RuleStatus.PAUSED, statusSince = day(2026, 12, 1))
                val edit =
                    RecurringRuleEdit(
                        "Netflix",
                        Paise(649_00),
                        AccountId("a3"),
                        null,
                        CategoryId("c9"),
                        setOf(TagId("t1")),
                        day(2027, 5, 1),
                        null,
                        RuleMode.AUTO,
                    )

                rule.applying(edit) shouldBe
                    rule.copy(
                        name = "Netflix",
                        amount = Paise(649_00),
                        accountId = AccountId("a3"),
                        categoryId = CategoryId("c9"),
                        tagIds = setOf(TagId("t1")),
                        endDate = day(2027, 5, 1),
                        mode = RuleMode.AUTO,
                    )
            }

            test("the end can move from a count to a date and back, changing only the end") {
                val counted = aRule(maxCount = 6)

                val dated = counted.applying(anEdit(counted, endDate = day(2027, 5, 1), maxCount = null))
                val recounted = dated.applying(anEdit(dated, endDate = null, maxCount = 12))

                dated shouldBe counted.copy(endDate = day(2027, 5, 1), maxCount = null)
                recounted shouldBe counted.copy(endDate = null, maxCount = 12)
            }
        }
    })
