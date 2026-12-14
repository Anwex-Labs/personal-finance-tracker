package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** Editing rules: only editable fields, only changes audited, references checked only where they change (ED4, ED11). */
class RecurringServiceEditTest :
    FunSpec({
        test("an edit changes the editable fields, audits only what changed and attributes it") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val before = f.trail.size

            val edited =
                f.service.edit(
                    rule.meta.id,
                    anEdit(rule, name = " Flat rent ", amount = 1_200_00, mode = RuleMode.AUTO),
                )

            f.stored() shouldBe listOf(edited)
            edited.name shouldBe "Flat rent"
            edited.amount shouldBe Paise(1_200_00)
            edited.mode shouldBe RuleMode.AUTO
            f.trail.size shouldBe before + 1
            f.trail.shouldHaveAudited(
                "recurring_rule",
                rule.meta.id.value,
                AuditAction.UPDATE,
                changes =
                    mapOf(
                        "name" to FieldChange("Rent", "Flat rent"),
                        "amount" to FieldChange("100000", "120000"),
                        "mode" to FieldChange("CONFIRM", "AUTO"),
                    ),
                userId = f.me.user.id,
            )
        }

        test("kind, type, frequency, every, start date, status and who created it never change") {
            val f = RecurringFixture.ready()
            val rule = f.create(f.draft(kind = RuleKind.SUBSCRIPTION))
            val newAccount = f.newAccount("Wallet")

            val edited =
                f.service.edit(
                    rule.meta.id,
                    anEdit(rule, accountId = newAccount.meta.id, endDate = day(2027, 12, 1)),
                )

            edited shouldBe rule.copy(accountId = newAccount.meta.id, endDate = day(2027, 12, 1), meta = edited.meta)
            edited.meta.createdAt shouldBe rule.meta.createdAt
            edited.meta.createdByUserId shouldBe rule.meta.createdByUserId
        }

        test("the destination, category, tags and count can be changed") {
            val f = RecurringFixture.ready()
            val transfer =
                f.create(f.draft(type = TransactionType.TRANSFER, toAccountId = f.other.meta.id.value))
            val third = f.newAccount("Wallet")
            val tag = f.newTag()

            val edited =
                f.service.edit(
                    transfer.meta.id,
                    anEdit(transfer, toAccountId = third.meta.id, tagIds = setOf(tag.meta.id), maxCount = 5),
                )

            edited.toAccountId shouldBe third.meta.id
            edited.tagIds shouldBe setOf(tag.meta.id)
            edited.maxCount shouldBe 5
            f.trail.last().changes["tag_ids"] shouldBe FieldChange(null, tag.meta.id.value)
        }

        test("an edit that changes nothing writes nothing: no row change and no audit entry") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val trailSize = f.trail.size

            val same = f.service.edit(rule.meta.id, anEdit(rule))
            val trimmed = f.service.edit(rule.meta.id, anEdit(rule, name = "  Rent "))

            same shouldBe rule
            trimmed shouldBe rule
            f.stored() shouldBe listOf(rule)
            f.trail.size shouldBe trailSize
        }

        test("a paused rule can be edited and stays paused") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val paused = rule.copy(status = RuleStatus.PAUSED, statusSince = day(2026, 12, 5))
            f.ruleRepository.update(paused)

            val edited = f.service.edit(rule.meta.id, anEdit(paused, name = "Rent (paused)"))

            edited.status shouldBe RuleStatus.PAUSED
            edited.statusSince shouldBe day(2026, 12, 5)
        }

        context("references are checked only where they change") {
            test("an archived account, category and tag that stay do not block an edit of the amount") {
                val f = RecurringFixture.ready()
                val tag = f.newTag()
                val rule = f.create(f.draft(tagIds = setOf(tag.meta.id.value)))
                f.kit.accounts.archive(f.account.meta.id)
                f.kit.categories.archive(f.expenseCategory.meta.id)
                f.kit.tags.archive(tag.meta.id)

                val edited = f.service.edit(rule.meta.id, anEdit(rule, amount = 1_500_00))

                edited.amount shouldBe Paise(1_500_00)
            }

            test("a deleted destination that stays does not block an edit") {
                val f = RecurringFixture.ready()
                val transfer =
                    f.create(f.draft(type = TransactionType.TRANSFER, toAccountId = f.other.meta.id.value))
                f.kit.accounts.delete(f.other.meta.id)

                f.service.edit(transfer.meta.id, anEdit(transfer, name = "Move")).name shouldBe "Move"
            }

            test("a newly chosen archived account is refused, and changing it to a live one fixes the rule") {
                val f = RecurringFixture.ready()
                val rule = f.create()
                val archived = f.newAccount("Old")
                f.kit.accounts.archive(archived.meta.id)
                f.kit.accounts.archive(f.account.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.service.edit(rule.meta.id, anEdit(rule, accountId = archived.meta.id))
                }
                f.service.edit(rule.meta.id, anEdit(rule, accountId = f.other.meta.id)).accountId shouldBe
                    f.other.meta.id
            }

            test("a newly chosen archived category, deleted tag and archived destination are refused") {
                val f = RecurringFixture.ready()
                val rule = f.create()
                val transfer =
                    f.create(
                        f.draft(name = "Move", type = TransactionType.TRANSFER, toAccountId = f.other.meta.id.value),
                    )
                val category = f.newCategory("Old")
                val tag = f.newTag("Gone")
                val destination = f.newAccount("Old")
                f.kit.categories.archive(category.meta.id)
                f.kit.tags.delete(tag.meta.id)
                f.kit.accounts.archive(destination.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.service.edit(rule.meta.id, anEdit(rule, categoryId = category.meta.id))
                }
                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.edit(rule.meta.id, anEdit(rule, tagIds = setOf(tag.meta.id)))
                }
                f.shouldRefuse<LedgerError.Archived> {
                    f.service.edit(transfer.meta.id, anEdit(transfer, toAccountId = destination.meta.id))
                }
            }

            test("a category of the wrong kind is refused") {
                val f = RecurringFixture.ready()
                val rule = f.create()

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.edit(rule.meta.id, anEdit(rule, categoryId = f.incomeCategory.meta.id))
                }
            }
        }

        context("a refusal writes no row and no audit entry") {
            test("an invalid name, amount, shape or end") {
                val f = RecurringFixture.ready()
                val rule = f.create()
                val transfer =
                    f.create(
                        f.draft(name = "Move", type = TransactionType.TRANSFER, toAccountId = f.other.meta.id.value),
                    )

                f.shouldRefuse<LedgerError.BlankName> { f.service.edit(rule.meta.id, anEdit(rule, name = " ")) }
                f.shouldRefuse<LedgerError.AmountNotPositive> { f.service.edit(rule.meta.id, anEdit(rule, amount = 0)) }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(rule.meta.id, anEdit(rule, toAccountId = f.other.meta.id))
                }
                f.shouldRefuse<LedgerError.SameAccount> {
                    f.service.edit(transfer.meta.id, anEdit(transfer, toAccountId = transfer.accountId))
                }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(rule.meta.id, anEdit(rule, endDate = day(2026, 11, 30)))
                }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(rule.meta.id, anEdit(rule, endDate = day(2027, 1, 1), maxCount = 3))
                }
            }

            test("a deleted rule and an unknown one") {
                val f = RecurringFixture.ready()
                val rule = f.create()
                f.service.delete(rule.meta.id)

                f.shouldRefuse<LedgerError.Deleted> { f.service.edit(rule.meta.id, anEdit(rule, name = "Back")) }
                f.shouldRefuse<LedgerError.NotFound> {
                    f.service.edit(RecurringRuleId("nope"), anEdit(rule, name = "Nope"))
                }
            }
        }
    })
