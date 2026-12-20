package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.Instant
import java.time.LocalDate

/** Hand-built rules and categories for the recurring row tests: fake data only, no repositories. */
internal object RecurringFixtures {
    private val created = Instant.parse("2026-11-01T00:00:00Z")

    /** 8 Dec 2026: the day the fixtures' rows are read on. */
    val today: LocalDate = LocalDate.of(2026, 12, 8)

    /** A rule with the pieces a test cares about; the rest is a monthly expense that asks first, from 1 Nov 2026. */
    @Suppress("LongParameterList")
    fun rule(
        name: String = "Rent",
        kind: RuleKind = RuleKind.RECURRING,
        type: TransactionType = TransactionType.EXPENSE,
        rupees: Long = 25_000,
        frequency: Frequency = Frequency.MONTHLY,
        every: Int = 1,
        mode: RuleMode = RuleMode.CONFIRM,
        status: RuleStatus = RuleStatus.ACTIVE,
        since: LocalDate? = null,
        categoryId: String? = "c-food",
    ): RecurringRule =
        RecurringRule(
            meta = EntityMeta(RecurringRuleId("r-$name"), created, created, UserId("u"), DeviceId("d")),
            name = name,
            kind = kind,
            type = type,
            amount = Paise(rupees * 100),
            accountId = AccountId("a1"),
            toAccountId = if (type == TransactionType.TRANSFER) AccountId("a2") else null,
            categoryId = categoryId?.takeIf { type != TransactionType.TRANSFER }?.let { CategoryId(it) },
            tagIds = emptySet(),
            frequency = frequency,
            repeatEvery = every,
            startDate = LocalDate.of(2026, 11, 1),
            endDate = null,
            maxCount = null,
            mode = mode,
            status = status,
            statusSince = since,
            loanId = if (kind == RuleKind.EMI) LoanId("loan-1") else null,
        )

    /** The kind words standing in for the string resources: "Subscription", "EMI", and none for a repeating rule. */
    fun kindBadge(kind: RuleKind): String? =
        when (kind) {
            RuleKind.SUBSCRIPTION -> "Subscription"
            RuleKind.EMI -> "EMI"
            RuleKind.RECURRING -> null
        }

    /** A category with a stored icon key, so its glyph is the category's own. */
    fun category(
        id: String = "c-food",
        name: String = "Food",
        colour: CategoryColour = CategoryColour.CORAL,
        icon: String = "sym:restaurant",
    ): Category =
        Category(
            meta = EntityMeta(CategoryId(id), created, created, UserId("u"), DeviceId("d")),
            parentId = null,
            kind = CategoryKind.EXPENSE,
            name = name,
            colour = colour,
            iconKey = CategoryIcon.parse(icon),
            sortOrder = 0,
            systemKey = null,
        )
}
