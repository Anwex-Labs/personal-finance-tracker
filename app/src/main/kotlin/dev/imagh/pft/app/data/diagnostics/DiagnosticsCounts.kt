package dev.imagh.pft.app.data.diagnostics

/**
 * How many rows each kind of record has, as the diagnostics screen shows them (slice H, plan HD9, HD10): numbers
 * only, so no name, amount, id or date can leave through it.
 *
 * "Live" means not deleted. A deleted transaction keeps its items, and a deleted recurring rule keeps its dates, so
 * an item or a date counts only while both it and its parent are live. Archived records are live. The audit trail,
 * users and devices are never deleted, so every row counts.
 *
 * @property accounts live accounts.
 * @property categories live categories, the default ones included.
 * @property tags live tags.
 * @property transactions live transaction rows (a transfer is two).
 * @property deletedTransactions deleted transaction rows, the only kind counted apart.
 * @property transactionLines live items of live transactions.
 * @property budgets live budgets.
 * @property recurringRules live recurring rules.
 * @property recurringDates live dates of live recurring rules.
 * @property loans live loans.
 * @property goals live goals.
 * @property auditEntries audit trail entries.
 * @property users people recorded on this phone.
 * @property devices devices recorded on this phone.
 */
data class DiagnosticsCounts(
    val accounts: Int,
    val categories: Int,
    val tags: Int,
    val transactions: Int,
    val deletedTransactions: Int,
    val transactionLines: Int,
    val budgets: Int,
    val recurringRules: Int,
    val recurringDates: Int,
    val loans: Int,
    val goals: Int,
    val auditEntries: Int,
    val users: Int,
    val devices: Int,
)
