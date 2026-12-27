package dev.imagh.pft.ledger.query

import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.fakes.LedgerTestKit
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

class RecordNamesTest :
    FunSpec({
        suspend fun world(): Pair<LedgerTestKit, RecordNames> {
            val kit = LedgerTestKit()
            kit.initialise()
            return Pair(
                kit,
                RecordNames(
                    kit.accountRepository,
                    kit.categoryRepository,
                    kit.tagRepository,
                    kit.loanRepository,
                    kit.goalRepository,
                ),
            )
        }

        test("a live record's name resolves") {
            val (kit, names) = world()
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            val category =
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.CORAL),
                )
            val tag = kit.tags.create("Trip")

            names.account(account.meta.id) shouldBe "HDFC"
            names.category(category.meta.id) shouldBe "Groceries"
            names.tag(tag.meta.id) shouldBe "Trip"
        }

        test("an archived record's name still resolves") {
            val (kit, names) = world()
            val tag = kit.tags.create("Trip")
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            kit.tags.archive(tag.meta.id)
            kit.accounts.archive(account.meta.id)

            names.tag(tag.meta.id) shouldBe "Trip"
            names.account(account.meta.id) shouldBe "HDFC"
        }

        test("a deleted record's name still resolves, because history names what it once pointed at") {
            val (kit, names) = world()
            val category =
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.CORAL),
                )
            val tag = kit.tags.create("Trip")
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            kit.categories.delete(category.meta.id)
            kit.tags.delete(tag.meta.id)
            kit.accounts.delete(account.meta.id)

            names.category(category.meta.id) shouldBe "Groceries"
            names.tag(tag.meta.id) shouldBe "Trip"
            names.account(account.meta.id) shouldBe "HDFC"
        }

        fun draft(name: String?) = LoanDraft("HDFC Bank", name, null, Paise(2_500_000), LocalDate.of(2026, 1, 5))

        test("a loan's name resolves, its lender when it has none, closed and deleted ones included") {
            val (kit, names) = world()
            val named = kit.loans.create(draft("Home loan"))
            val unnamed = kit.loans.create(draft(null))
            val closed = kit.loans.create(draft("Car loan"))
            val deleted = kit.loans.create(draft("Old loan"))
            kit.loans.close(closed.meta.id, LocalDate.of(2026, 6, 1))
            kit.loans.delete(deleted.meta.id)

            names.loan(named.meta.id) shouldBe "Home loan"
            names.loan(unnamed.meta.id) shouldBe "HDFC Bank"
            names.loan(closed.meta.id) shouldBe "Car loan"
            names.loan(deleted.meta.id) shouldBe "Old loan"
        }

        test("a goal's name resolves, archived and deleted ones included") {
            val (kit, names) = world()
            val live = kit.goals.create(GoalDraft("Emergency fund", Paise(10_000_000)))
            val archived = kit.goals.create(GoalDraft("Car", Paise(10_000_000)))
            val deleted = kit.goals.create(GoalDraft("Trip", Paise(10_000_000)))
            kit.goals.archive(archived.meta.id)
            kit.goals.delete(deleted.meta.id)

            names.goal(live.meta.id) shouldBe "Emergency fund"
            names.goal(archived.meta.id) shouldBe "Car"
            names.goal(deleted.meta.id) shouldBe "Trip"
        }

        test("an unknown id has no name, for each kind of record") {
            val (_, names) = world()

            names.account(AccountId("nope")) shouldBe null
            names.category(CategoryId("nope")) shouldBe null
            names.tag(TagId("nope")) shouldBe null
            names.loan(LoanId("nope")) shouldBe null
            names.goal(GoalId("nope")) shouldBe null
        }
    })
