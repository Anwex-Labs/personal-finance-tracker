package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** Creating rules: the stored shape, the audit, validation and references (plan ED4, ED11, ED12). */
class RecurringServiceCreateTest :
    FunSpec({
        context("what is stored") {
            test("one audited, attributed CREATE, ACTIVE with no status date") {
                val f = RecurringFixture.ready()
                val tags = listOf(f.newTag("B"), f.newTag("A")).sortedBy { it.meta.id.value }
                val before = f.trail.size

                val rule =
                    f.service.create(
                        f.draft(name = "  Rent ", tagIds = tags.map { it.meta.id.value }.reversed().toSet()),
                        RecurringFixture.TODAY,
                    )

                f.stored() shouldBe listOf(rule)
                rule.name shouldBe "Rent"
                rule.status shouldBe RuleStatus.ACTIVE
                rule.statusSince shouldBe null
                rule.meta.createdByUserId shouldBe f.me.user.id
                f.trail.size shouldBe before + 1
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "name" to FieldChange(null, "Rent"),
                            "kind" to FieldChange(null, "RECURRING"),
                            "type" to FieldChange(null, "EXPENSE"),
                            "amount" to FieldChange(null, "100000"),
                            "account_id" to FieldChange(null, f.account.meta.id.value),
                            "category_id" to FieldChange(null, f.expenseCategory.meta.id.value),
                            "tag_ids" to FieldChange(null, tags.joinToString(",") { it.meta.id.value }),
                            "frequency" to FieldChange(null, "MONTHLY"),
                            "repeat_every" to FieldChange(null, "1"),
                            "start_date" to FieldChange(null, "2026-12-01"),
                            "mode" to FieldChange(null, "CONFIRM"),
                            "status" to FieldChange(null, "ACTIVE"),
                        ),
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.MANUAL,
                )
            }

            test("every part of the draft is stored") {
                val f = RecurringFixture.ready()
                val tag = f.newTag()
                val schedule =
                    RecurrenceSchedule(Frequency.WEEKLY, 2, day(2026, 12, 14), null, 10)

                val rule =
                    f.service.create(
                        f.draft(
                            kind = RuleKind.SUBSCRIPTION,
                            amount = 649_00,
                            tagIds = setOf(tag.meta.id.value),
                            schedule = schedule,
                            mode = RuleMode.AUTO,
                        ),
                        RecurringFixture.TODAY,
                    )

                rule.kind shouldBe RuleKind.SUBSCRIPTION
                rule.type shouldBe TransactionType.EXPENSE
                rule.amount.value shouldBe 649_00
                rule.tagIds shouldBe setOf(tag.meta.id)
                rule.schedule shouldBe schedule
                rule.mode shouldBe RuleMode.AUTO
            }

            test("an income rule and a transfer rule are stored with their own shape") {
                val f = RecurringFixture.ready()

                val income =
                    f.service.create(
                        f.draft(name = "Salary", type = TransactionType.INCOME),
                        RecurringFixture.TODAY,
                    )
                val transfer =
                    f.service.create(
                        f.draft(
                            name = "Savings",
                            type = TransactionType.TRANSFER,
                            toAccountId = f.other.meta.id.value,
                        ),
                        RecurringFixture.TODAY,
                    )

                income.categoryId shouldBe f.incomeCategory.meta.id
                transfer.toAccountId shouldBe f.other.meta.id
                transfer.categoryId shouldBe null
            }

            test("names are not unique: two rules called Rent are both created") {
                val f = RecurringFixture.ready()

                f.service.create(f.draft(name = "Rent"), RecurringFixture.TODAY)
                f.service.create(f.draft(name = "rent"), RecurringFixture.TODAY)

                f.stored().size shouldBe 2
            }

            test("a start exactly 366 days ago is created, one more day is refused") {
                val f = RecurringFixture.ready()
                val today = RecurringFixture.TODAY

                f.service.create(f.draft(schedule = f.monthly(today.minusDays(366))), today)
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.create(f.draft(schedule = f.monthly(today.minusDays(367))), today)
                }
            }
        }

        context("a refusal writes no row and no audit entry") {
            test("a blank or too long name") {
                val f = RecurringFixture.ready()

                f.shouldRefuse<LedgerError.BlankName> { f.service.create(f.draft(name = " "), RecurringFixture.TODAY) }
                f.shouldRefuse<LedgerError.NameTooLong> {
                    f.service.create(
                        f.draft(name = "x".repeat(LedgerLimits.MAX_NAME_LENGTH + 1)),
                        RecurringFixture.TODAY,
                    )
                }
            }

            test("a zero or over-limit amount") {
                val f = RecurringFixture.ready()

                f.shouldRefuse<LedgerError.AmountNotPositive> {
                    f.service.create(f.draft(amount = 0), RecurringFixture.TODAY)
                }
                f.shouldRefuse<LedgerError.AmountTooLarge> {
                    f.service.create(f.draft(amount = LedgerLimits.MAX_AMOUNT.value + 1), RecurringFixture.TODAY)
                }
            }

            test("a subscription that is income") {
                val f = RecurringFixture.ready()

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.create(
                        f.draft(kind = RuleKind.SUBSCRIPTION, type = TransactionType.INCOME),
                        RecurringFixture.TODAY,
                    )
                }
            }

            test("a transfer to the same account, a transfer with a category and an expense with a destination") {
                val f = RecurringFixture.ready()
                val own = f.account.meta.id.value

                f.shouldRefuse<LedgerError.SameAccount> {
                    f.service.create(
                        f.draft(type = TransactionType.TRANSFER, toAccountId = own),
                        RecurringFixture.TODAY,
                    )
                }
                f.shouldRefuse<LedgerError.TransferCannotBeItemised> {
                    f.service.create(
                        f.draft(
                            type = TransactionType.TRANSFER,
                            toAccountId = f.other.meta.id.value,
                            categoryId = f.expenseCategory.meta.id.value,
                        ),
                        RecurringFixture.TODAY,
                    )
                }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.create(f.draft(toAccountId = f.other.meta.id.value), RecurringFixture.TODAY)
                }
            }

            test("an archived account, a deleted destination, an archived category and a deleted tag") {
                val f = RecurringFixture.ready()
                val archivedAccount = f.newAccount("Old")
                val deletedAccount = f.newAccount("Gone")
                val archivedCategory = f.newCategory("Old")
                val deletedTag = f.newTag("Gone")
                f.kit.accounts.archive(archivedAccount.meta.id)
                f.kit.accounts.delete(deletedAccount.meta.id)
                f.kit.categories.archive(archivedCategory.meta.id)
                f.kit.tags.delete(deletedTag.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.service.create(f.draft(accountId = archivedAccount.meta.id.value), RecurringFixture.TODAY)
                }
                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.create(
                        f.draft(type = TransactionType.TRANSFER, toAccountId = deletedAccount.meta.id.value),
                        RecurringFixture.TODAY,
                    )
                }
                f.shouldRefuse<LedgerError.Archived> {
                    f.service.create(f.draft(categoryId = archivedCategory.meta.id.value), RecurringFixture.TODAY)
                }
                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.create(f.draft(tagIds = setOf(deletedTag.meta.id.value)), RecurringFixture.TODAY)
                }
            }

            test("a category of the wrong kind") {
                val f = RecurringFixture.ready()
                val income = f.newCategory("Refunds", CategoryKind.INCOME)

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.create(f.draft(categoryId = income.meta.id.value), RecurringFixture.TODAY)
                }
            }
        }

        test("a failed audit append leaves no rule behind") {
            val f = RecurringFixture.ready()
            val failing =
                object : AuditLog {
                    override suspend fun append(entry: AuditEntry) = error("disk full")
                }
            val service = f.serviceWith(f.ruleRepository, f.kit.writerWith(failing))

            shouldThrow<IllegalStateException> { service.create(f.draft(), RecurringFixture.TODAY) }

            f.stored() shouldBe emptyList()
        }
    })
