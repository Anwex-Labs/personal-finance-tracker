package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun refs(
    account: AccountId,
    to: AccountId? = null,
    category: CategoryId? = null,
    tags: Set<TagId> = emptySet(),
) = RuleReferences(account, to, category, tags)

/** What a rule may point at (plan ED12, ED11): new references must be live; kept ones may have gone stale. */
class RecurringTemplateCheckTest :
    FunSpec({
        context("requireNew on a new rule") {
            test("live references pass") {
                val f = RecurringFixture.ready()
                val tag = f.newTag()

                f.templateCheck.requireNew(
                    TransactionType.EXPENSE,
                    refs(f.account.meta.id, category = f.expenseCategory.meta.id, tags = setOf(tag.meta.id)),
                )
                f.templateCheck.requireNew(
                    TransactionType.TRANSFER,
                    refs(f.account.meta.id, to = f.other.meta.id),
                )
            }

            test("an unknown, archived or deleted account is refused with the matching error") {
                val f = RecurringFixture.ready()
                val archived = f.newAccount("Old")
                val deleted = f.newAccount("Gone")
                f.kit.accounts.archive(archived.meta.id)
                f.kit.accounts.delete(deleted.meta.id)

                shouldThrow<LedgerError.NotFound> {
                    f.templateCheck.requireNew(TransactionType.EXPENSE, refs(AccountId("nope")))
                }
                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(TransactionType.EXPENSE, refs(archived.meta.id))
                }
                shouldThrow<LedgerError.Deleted> {
                    f.templateCheck.requireNew(TransactionType.EXPENSE, refs(deleted.meta.id))
                }
            }

            test("an unknown, archived or deleted destination account is refused") {
                val f = RecurringFixture.ready()
                val archived = f.newAccount("Old")
                val deleted = f.newAccount("Gone")
                f.kit.accounts.archive(archived.meta.id)
                f.kit.accounts.delete(deleted.meta.id)

                shouldThrow<LedgerError.NotFound> {
                    f.templateCheck.requireNew(
                        TransactionType.TRANSFER,
                        refs(f.account.meta.id, to = AccountId("nope")),
                    )
                }
                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(TransactionType.TRANSFER, refs(f.account.meta.id, to = archived.meta.id))
                }
                shouldThrow<LedgerError.Deleted> {
                    f.templateCheck.requireNew(TransactionType.TRANSFER, refs(f.account.meta.id, to = deleted.meta.id))
                }
            }

            test("an unknown, archived or deleted category is refused") {
                val f = RecurringFixture.ready()
                val archived = f.newCategory("Old")
                val deleted = f.newCategory("Gone")
                f.kit.categories.archive(archived.meta.id)
                f.kit.categories.delete(deleted.meta.id)

                shouldThrow<LedgerError.NotFound> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, category = CategoryId("nope")),
                    )
                }
                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, category = archived.meta.id),
                    )
                }
                shouldThrow<LedgerError.Deleted> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, category = deleted.meta.id),
                    )
                }
            }

            test("a category of the wrong kind is refused, whichever way round") {
                val f = RecurringFixture.ready()

                shouldThrow<LedgerError.KindMismatch> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, category = f.incomeCategory.meta.id),
                    )
                }
                shouldThrow<LedgerError.KindMismatch> {
                    f.templateCheck.requireNew(
                        TransactionType.INCOME,
                        refs(f.account.meta.id, category = f.expenseCategory.meta.id),
                    )
                }
                f.templateCheck.requireNew(
                    TransactionType.INCOME,
                    refs(f.account.meta.id, category = f.incomeCategory.meta.id),
                )
            }

            test("any category on a transfer is of the wrong kind") {
                val f = RecurringFixture.ready()

                shouldThrow<LedgerError.KindMismatch> {
                    f.templateCheck.requireNew(
                        TransactionType.TRANSFER,
                        refs(f.account.meta.id, to = f.other.meta.id, category = f.expenseCategory.meta.id),
                    )
                }
            }

            test("an unknown, archived or deleted tag is refused") {
                val f = RecurringFixture.ready()
                val archived = f.newTag("Old")
                val deleted = f.newTag("Gone")
                f.kit.tags.archive(archived.meta.id)
                f.kit.tags.delete(deleted.meta.id)

                shouldThrow<LedgerError.NotFound> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, tags = setOf(TagId("nope"))),
                    )
                }
                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, tags = setOf(archived.meta.id)),
                    )
                }
                shouldThrow<LedgerError.Deleted> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        refs(f.account.meta.id, tags = setOf(deleted.meta.id)),
                    )
                }
            }

            test("which tag error is reported does not depend on the order of the set") {
                val f = RecurringFixture.ready()
                val archived = f.newTag("Old")
                val deleted = f.newTag("Gone")
                f.kit.tags.archive(archived.meta.id)
                f.kit.tags.delete(deleted.meta.id)
                val sorted = listOf(archived, deleted).sortedBy { it.meta.id.value }

                for (order in listOf(sorted, sorted.reversed())) {
                    val error =
                        shouldThrow<LedgerError> {
                            f.templateCheck.requireNew(
                                TransactionType.EXPENSE,
                                refs(f.account.meta.id, tags = order.map { it.meta.id }.toCollection(LinkedHashSet())),
                            )
                        }
                    (error is LedgerError.Archived) shouldBe (sorted.first() == archived)
                }
            }
        }

        context("requireNew on a change: only what changes is checked") {
            test("a stale account, destination, category and tag that stay are accepted") {
                val f = RecurringFixture.ready()
                val category = f.newCategory("Old")
                val tag = f.newTag("Old")
                f.kit.accounts.archive(f.account.meta.id)
                f.kit.accounts.delete(f.other.meta.id)
                f.kit.categories.archive(category.meta.id)
                f.kit.tags.archive(tag.meta.id)
                val kept = refs(f.account.meta.id, f.other.meta.id, category.meta.id, setOf(tag.meta.id))

                f.templateCheck.requireNew(TransactionType.EXPENSE, kept, current = kept)
            }

            test("a newly chosen archived account is refused while the others stay") {
                val f = RecurringFixture.ready()
                val archived = f.newAccount("Old")
                f.kit.accounts.archive(archived.meta.id)
                val current = refs(f.account.meta.id, category = f.expenseCategory.meta.id)

                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        current.copy(accountId = archived.meta.id),
                        current,
                    )
                }
            }

            test("a newly chosen archived destination is refused") {
                val f = RecurringFixture.ready()
                val archived = f.newAccount("Old")
                f.kit.accounts.archive(archived.meta.id)
                val current = refs(f.account.meta.id, to = f.other.meta.id)

                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(
                        TransactionType.TRANSFER,
                        current.copy(toAccountId = archived.meta.id),
                        current,
                    )
                }
            }

            test("a newly chosen archived category is refused") {
                val f = RecurringFixture.ready()
                val archived = f.newCategory("Old")
                f.kit.categories.archive(archived.meta.id)
                val current = refs(f.account.meta.id, category = f.expenseCategory.meta.id)

                shouldThrow<LedgerError.Archived> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        current.copy(categoryId = archived.meta.id),
                        current,
                    )
                }
            }

            test("a newly added deleted tag is refused while a stale kept tag is not") {
                val f = RecurringFixture.ready()
                val kept = f.newTag("Kept")
                val added = f.newTag("Added")
                f.kit.tags.archive(kept.meta.id)
                f.kit.tags.delete(added.meta.id)
                val current = refs(f.account.meta.id, tags = setOf(kept.meta.id))

                shouldThrow<LedgerError.Deleted> {
                    f.templateCheck.requireNew(
                        TransactionType.EXPENSE,
                        current.copy(tagIds = setOf(kept.meta.id, added.meta.id)),
                        current,
                    )
                }
            }

            test("a kept category of the wrong kind or no longer there is still refused") {
                val f = RecurringFixture.ready()
                val wrong = refs(f.account.meta.id, category = f.incomeCategory.meta.id)
                val missing = refs(f.account.meta.id, category = CategoryId("nope"))

                shouldThrow<LedgerError.KindMismatch> {
                    f.templateCheck.requireNew(TransactionType.EXPENSE, wrong, current = wrong)
                }
                shouldThrow<LedgerError.NotFound> {
                    f.templateCheck.requireNew(TransactionType.EXPENSE, missing, current = missing)
                }
            }
        }

        context("problems lists exactly the unusable references") {
            test("a healthy rule has none") {
                val f = RecurringFixture.ready()
                val tag = f.newTag()
                val rule =
                    aRule(
                        accountId = f.account.meta.id.value,
                        categoryId = f.expenseCategory.meta.id.value,
                        tagIds = setOf(tag.meta.id.value),
                    )

                f.templateCheck.problems(rule) shouldBe emptySet()
            }

            test("each kind of record and state is reported once, with the record's id") {
                val f = RecurringFixture.ready()
                val source = f.newAccount("Source")
                val target = f.newAccount("Target")
                val category = f.newCategory("Old")
                val archivedTag = f.newTag("Archived")
                val deletedTag = f.newTag("Deleted")
                val fineTag = f.newTag("Fine")
                f.kit.accounts.archive(source.meta.id)
                f.kit.accounts.delete(target.meta.id)
                f.kit.categories.archive(category.meta.id)
                f.kit.tags.archive(archivedTag.meta.id)
                f.kit.tags.delete(deletedTag.meta.id)
                val rule =
                    aRule(
                        accountId = source.meta.id.value,
                        categoryId = category.meta.id.value,
                        tagIds = setOf(archivedTag.meta.id.value, deletedTag.meta.id.value, fineTag.meta.id.value),
                    )
                val transfer =
                    aRule(
                        type = TransactionType.TRANSFER,
                        accountId = source.meta.id.value,
                        toAccountId = target.meta.id.value,
                        categoryId = null,
                    )

                f.templateCheck.problems(rule) shouldBe
                    setOf(
                        TemplateProblem(TemplateRecord.ACCOUNT, source.meta.id.value, ProblemState.ARCHIVED),
                        TemplateProblem(TemplateRecord.CATEGORY, category.meta.id.value, ProblemState.ARCHIVED),
                        TemplateProblem(TemplateRecord.TAG, archivedTag.meta.id.value, ProblemState.ARCHIVED),
                        TemplateProblem(TemplateRecord.TAG, deletedTag.meta.id.value, ProblemState.DELETED),
                    )
                f.templateCheck.problems(transfer) shouldBe
                    setOf(
                        TemplateProblem(TemplateRecord.ACCOUNT, source.meta.id.value, ProblemState.ARCHIVED),
                        TemplateProblem(TemplateRecord.DESTINATION, target.meta.id.value, ProblemState.DELETED),
                    )
            }

            test("a record that is both archived and deleted reads as deleted") {
                val f = RecurringFixture.ready()
                val account = f.newAccount("Both")
                f.kit.accounts.archive(account.meta.id)
                f.kit.accounts.delete(account.meta.id)

                f.templateCheck.problems(aRule(accountId = account.meta.id.value, categoryId = null)) shouldBe
                    setOf(TemplateProblem(TemplateRecord.ACCOUNT, account.meta.id.value, ProblemState.DELETED))
            }

            test("a record that is not there reads as missing") {
                val f = RecurringFixture.ready()

                f.templateCheck.problems(aRule(accountId = "ghost", categoryId = null)) shouldBe
                    setOf(TemplateProblem(TemplateRecord.ACCOUNT, "ghost", ProblemState.MISSING))
            }

            test("a rule whose records are restored or unarchived has none again") {
                val f = RecurringFixture.ready()
                val account = f.newAccount("Back")
                f.kit.accounts.archive(account.meta.id)
                f.kit.accounts.unarchive(account.meta.id)

                f.templateCheck.problems(aRule(accountId = account.meta.id.value, categoryId = null)) shouldBe
                    emptySet()
            }
        }
    })
