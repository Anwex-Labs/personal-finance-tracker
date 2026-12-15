package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/** Creating and editing a loan: what is stored, what is audited and what is refused (plan FD3). */
class LoanServiceTest :
    FunSpec({
        context("create") {
            test("stores the loan as one audited CREATE, attributed to who and where") {
                val f = LoanFixture()
                val me = f.kit.initialise()

                val loan =
                    f.created(
                        aDraft(
                            lender = "  HDFC Bank ",
                            name = " Home loan ",
                            accountFragment = " 4321 ",
                            emiAmount = Paise(2_500_000),
                            firstEmiDate = day(2026, 1, 5),
                            tenureMonths = 240,
                            emisBeforeTracking = 36,
                            principal = Paise(500_000_000),
                            interestRateBps = 850,
                        ),
                    )

                f.stored() shouldBe listOf(loan)
                loan.lender shouldBe "HDFC Bank"
                loan.name shouldBe "Home loan"
                loan.accountFragment shouldBe "4321"
                loan.closedOn shouldBe null
                loan.meta.isActive shouldBe true
                loan.meta.createdByUserId shouldBe me.user.id
                loan.meta.createdOnDeviceId shouldBe me.device.id
                f.loanTrail() shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "lender" to FieldChange(null, "HDFC Bank"),
                            "name" to FieldChange(null, "Home loan"),
                            "account_fragment" to FieldChange(null, "4321"),
                            "emi_amount" to FieldChange(null, "2500000"),
                            "first_emi_date" to FieldChange(null, "2026-01-05"),
                            "tenure_months" to FieldChange(null, "240"),
                            "emis_before_tracking" to FieldChange(null, "36"),
                            "principal" to FieldChange(null, "500000000"),
                            "interest_rate_bps" to FieldChange(null, "850"),
                        ),
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("two loans may share a lender and a name") {
                val f = LoanFixture()
                f.kit.initialise()

                val first = f.created(aDraft(name = "Home loan"))
                val second = f.created(aDraft(name = "Home loan"))

                f.stored() shouldBe listOf(first, second)
                (first.meta.id == second.meta.id) shouldBe false
            }

            context("refusals write no row and no audit entry") {
                test("a blank lender") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.shouldRefuse<LedgerError.BlankName> { f.service.create(aDraft(lender = " ")) }
                }
                test("a fragment that is not four digits") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.shouldRefuse<LedgerError.InvalidMaskedIdentifier> {
                        f.service.create(aDraft(accountFragment = "123"))
                    }
                }
                test("an EMI of zero") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.shouldRefuse<LedgerError.AmountNotPositive> { f.service.create(aDraft(emiAmount = Paise.ZERO)) }
                }
                test("a tenure past the longest") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.shouldRefuse<LedgerError.InvalidRange> { f.service.create(aDraft(tenureMonths = 601)) }
                }
                test("EMIs already paid equal to the tenure") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.shouldRefuse<LedgerError.InvalidRange> {
                        f.service.create(aDraft(tenureMonths = 12, emisBeforeTracking = 12))
                    }
                }
                test("before first-run setup") {
                    val f = LoanFixture()
                    f.shouldRefuse<LedgerError.NotInitialised> { f.service.create(aDraft()) }
                }
            }

            test("a failing audit append leaves no loan behind (INT-4)") {
                val f = LoanFixture()
                f.kit.initialise()
                val trailSize = f.trail.size
                val failing =
                    object : AuditLog {
                        override suspend fun append(entry: AuditEntry) = error("audit store unavailable")
                    }
                val broken = LoanService(f.kit.writerWith(failing), f.kit.loanRepository, f.kit.ids)

                shouldThrow<IllegalStateException> { broken.create(aDraft()) }

                f.stored().shouldBeEmpty()
                f.trail shouldHaveSize trailSize
            }
        }

        context("edit") {
            val unchanged = LoanEdit("HDFC Bank", null, "1234", Paise(2_500_000), 240, null, null)

            test("audits an UPDATE listing only the fields that changed") {
                val f = LoanFixture()
                val me = f.kit.initialise()
                val loan = f.created(aDraft(name = "Home loan", interestRateBps = 850))
                f.kit.clock.advance(Duration.ofMinutes(5))

                val edited =
                    f.service.edit(
                        loan.meta.id,
                        unchanged.copy(name = "Flat", emiAmount = Paise(2_600_000), interestRateBps = null),
                    )

                edited.name shouldBe "Flat"
                edited.emiAmount shouldBe Paise(2_600_000)
                edited.interestRateBps shouldBe null
                edited.lender shouldBe "HDFC Bank"
                edited.meta.createdAt shouldBe loan.meta.createdAt
                (edited.meta.updatedAt > loan.meta.updatedAt) shouldBe true
                f.stored() shouldBe listOf(edited)
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "name" to FieldChange("Home loan", "Flat"),
                            "emi_amount" to FieldChange("2500000", "2600000"),
                            "interest_rate_bps" to FieldChange("850", null),
                        ),
                    userId = me.user.id,
                )
            }

            test("can fill in and clear every editable part") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created(aDraft(name = "Home loan", principal = Paise(5_000_000), interestRateBps = 850))

                val cleared = f.service.edit(loan.meta.id, LoanEdit("Axis", null, null, Paise(1_000), null, null, null))
                cleared.name shouldBe null
                cleared.accountFragment shouldBe null
                cleared.tenureMonths shouldBe null
                cleared.principal shouldBe null
                cleared.interestRateBps shouldBe null

                val filled =
                    f.service.edit(
                        loan.meta.id,
                        LoanEdit("Axis", "Car", "9876", Paise(1_000), 60, Paise(7_000_000), 1_050),
                    )
                filled.accountFragment shouldBe "9876"
                filled.tenureMonths shouldBe 60
                filled.principal shouldBe Paise(7_000_000)
                filled.interestRateBps shouldBe 1_050
            }

            test("an identical edit writes nothing and audits nothing") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                val trailSize = f.trail.size
                f.kit.clock.advance(Duration.ofMinutes(5))

                val same = f.service.edit(loan.meta.id, unchanged)

                same shouldBe loan
                f.stored() shouldBe listOf(loan)
                f.trail shouldHaveSize trailSize
            }

            test("the first EMI date and the EMIs paid before tracking cannot be edited") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created(aDraft(firstEmiDate = day(2026, 1, 31), emisBeforeTracking = 36))
                f.kit.clock.advance(Duration.ofMinutes(5))

                val edited =
                    f.service.edit(
                        loan.meta.id,
                        LoanEdit("Axis", "Car", "9876", Paise(1_000), 60, Paise(7_000_000), 1_050),
                    )

                edited.firstEmiDate shouldBe day(2026, 1, 31)
                edited.emisBeforeTracking shouldBe 36
                f.stored().single().firstEmiDate shouldBe day(2026, 1, 31)
                f.stored().single().emisBeforeTracking shouldBe 36
                val changed =
                    f.trail
                        .last()
                        .changes.keys
                changed.contains("first_emi_date") shouldBe false
                changed.contains("emis_before_tracking") shouldBe false
                // The edit carries exactly the seven editable parts, so nothing can reach the two fixed ones.
                LoanEdit::class.java.declaredFields
                    .map { it.name }
                    .toSet() shouldBe
                    setOf(
                        "lender",
                        "name",
                        "accountFragment",
                        "emiAmount",
                        "tenureMonths",
                        "principal",
                        "interestRateBps",
                    )
            }

            test("a closed loan can still be edited and stays closed") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.close(loan.meta.id, day(2026, 6, 1))

                val edited = f.service.edit(loan.meta.id, unchanged.copy(name = "Old home loan"))

                edited.name shouldBe "Old home loan"
                edited.closedOn shouldBe day(2026, 6, 1)
            }

            context("refusals write no row and no audit entry") {
                test("an invalid edit") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    val loan = f.created()
                    f.shouldRefuse<LedgerError.BlankName> {
                        f.service.edit(loan.meta.id, unchanged.copy(name = "New", lender = "  "))
                    }
                }
                test("a tenure that would not exceed the EMIs already paid") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    val loan = f.created(aDraft(tenureMonths = 240, emisBeforeTracking = 36))
                    f.shouldRefuse<LedgerError.InvalidRange> {
                        f.service.edit(loan.meta.id, unchanged.copy(tenureMonths = 36))
                    }
                }
                test("a deleted loan") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    val loan = f.created()
                    f.service.delete(loan.meta.id)
                    f
                        .shouldRefuse<LedgerError.Deleted> {
                            f.service.edit(loan.meta.id, unchanged.copy(name = "Other"))
                        }.what shouldBe "loan"
                }
                test("an unknown id") {
                    val f = LoanFixture()
                    f.kit.initialise()
                    f.created()
                    f
                        .shouldRefuse<LedgerError.NotFound> { f.service.edit(LoanId("missing"), unchanged) }
                        .what shouldBe "loan"
                }
            }
        }
    })
