package dev.imagh.pft.app.data.loan

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import dev.imagh.pft.app.data.common.MetaColumns

/**
 * Table `loan` (schema v9, slice F plan §4): one row per loan, the Room twin of core's `Loan`. Nothing about what
 * has been **paid** is stored (INT-6): each EMI is an ordinary `ledger_transaction` that links to the loan
 * (`ledger_transaction.loan_id`), and the progress is counted when asked.
 *
 * - Money is positive integer paise (`emi_amount`, `principal`). Dates (`first_emi_date`, `closed_on`) are ISO
 *   `yyyy-MM-dd` text, as core holds them: an EMI date is a calendar day, not an instant. `interest_rate_bps`
 *   is the yearly rate in basis points, an integer (never a float, INT-1).
 * - `closed_on` is null while the loan is open; a loan is closed, never archived (`archived_at` is unused).
 * - `account_fragment` is sensitive (the last four digits of the loan account): never logged.
 * - There is deliberately no `CHECK` constraint: Room cannot declare one on an entity, so these rules live in
 *   core and in [LoanMapper], which fails closed naming the column.
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` because Room does not count a key inside
 * an embedded class. `loan` has no foreign key of its own; the tables that point at it declare theirs.
 */
@Entity(tableName = "loan", primaryKeys = ["id"])
data class LoanEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "lender") val lender: String,
    @ColumnInfo(name = "name") val name: String?,
    @ColumnInfo(name = "account_fragment") val accountFragment: String?,
    /** The monthly instalment, positive paise. */
    @ColumnInfo(name = "emi_amount") val emiAmount: Long,
    /** The date of the loan's first EMI ever, ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "first_emi_date") val firstEmiDate: String,
    /** How many EMIs there are in all, 1 to 600, or null if unknown. */
    @ColumnInfo(name = "tenure_months") val tenureMonths: Int?,
    /** How many EMIs were paid before tracking began; fewer than the tenure. */
    @ColumnInfo(name = "emis_before_tracking") val emisBeforeTracking: Int,
    /** The amount borrowed, positive paise, or null. */
    @ColumnInfo(name = "principal") val principal: Long?,
    /** The yearly rate in basis points, 0 to 10 000, or null. */
    @ColumnInfo(name = "interest_rate_bps") val interestRateBps: Int?,
    /** The day the loan was closed, ISO `yyyy-MM-dd`; null while open. */
    @ColumnInfo(name = "closed_on") val closedOn: String?,
)
