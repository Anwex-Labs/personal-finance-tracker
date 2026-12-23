package dev.imagh.pft.ledger.validation

import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.EntityId
import dev.imagh.pft.money.Paise
import java.util.Locale

/**
 * The validation helpers every service shares, so each rule is written once (plan §3.4).
 *
 * Each helper returns the validated value, so a service can write
 * `val name = Validation.requireName(cmd.name, LedgerLimits.MAX_NAME_LENGTH)`, and throws the
 * matching [LedgerError] when the value is not acceptable. Services call these at their boundary:
 * everything a user typed is untrusted until it has passed.
 */
object Validation {
    /**
     * [text] trimmed, if it is non-blank and at most [max] characters long once trimmed.
     *
     * @throws LedgerError.BlankName if the text is empty or whitespace.
     * @throws LedgerError.NameTooLong if it is longer than [max].
     */
    fun requireName(
        text: String,
        max: Int,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw LedgerError.BlankName()
        if (trimmed.length > max) throw LedgerError.NameTooLong(max)
        return trimmed
    }

    /**
     * [paise] if it is positive and at most [max] (inclusive).
     *
     * @throws LedgerError.AmountNotPositive for zero or a negative amount.
     * @throws LedgerError.AmountTooLarge above [max].
     */
    fun requireAmount(
        paise: Paise,
        max: Paise = LedgerLimits.MAX_AMOUNT,
    ): Paise {
        if (paise.value <= 0) throw LedgerError.AmountNotPositive()
        if (paise > max) throw LedgerError.AmountTooLarge(max)
        return paise
    }

    /**
     * [paise] if its size is at most [max] (inclusive), whatever its sign: a signed balance, where
     * zero is allowed and negative means "owed" or overdrawn. The signed twin of [requireAmount].
     *
     * @throws LedgerError.AmountTooLarge if it is more than [max] above zero or below zero.
     */
    fun requireBalance(
        paise: Paise,
        max: Paise = LedgerLimits.MAX_AMOUNT,
    ): Paise {
        // Compare, never negate [paise]: -Long.MIN_VALUE overflows.
        if (paise > max || paise.value < -max.value) throw LedgerError.AmountTooLarge(max)
        return paise
    }

    /**
     * The optional twin of [requireName]: null for null, empty or whitespace-only text (the field was
     * left empty), otherwise the trimmed text if it is at most [max] characters.
     *
     * @throws LedgerError.NameTooLong if the trimmed text is longer than [max].
     */
    fun requireOptionalName(
        text: String?,
        max: Int,
    ): String? = if (text.isNullOrBlank()) null else requireName(text, max)

    /**
     * The text two names are compared by to decide they are the same name (categories among their
     * siblings, tags, budgets and goals among the live ones): trimmed and lower-cased with Unicode
     * rules and no locale ([Locale.ROOT]), because SQLite's `NOCASE` folds ASCII only and a device
     * locale must not change the answer. One function so every "unique ignoring case" rule agrees.
     */
    fun nameKey(name: String): String = name.trim().lowercase(Locale.ROOT)

    /**
     * Refuses [name] if a record in [live] other than [except] (the one being edited or restored) has it,
     * compared by [nameKey]. The caller decides which records hold their names: pass the ones that are not
     * deleted (archived ones included). Call it in the same transaction as the write it guards.
     *
     * @param what the kind of record for the error (`"budget"`), never the name.
     * @param nameOf the name of a record in [live].
     * @throws LedgerError.DuplicateName if another record has the name.
     */
    fun <Id : EntityId, T : LedgerEntity<Id, T>> requireNameFree(
        live: List<T>,
        name: String,
        except: Id?,
        what: String,
        nameOf: (T) -> String,
    ) {
        val key = nameKey(name)
        if (live.any { it.meta.id != except && nameKey(nameOf(it)) == key }) throw LedgerError.DuplicateName(what)
    }

    /**
     * [entity] if it can be referenced from new data: it exists and is neither deleted nor
     * archived. [what] names the kind of record for the error (`"account"`), never its content.
     *
     * @throws LedgerError.NotFound if [entity] is null.
     * @throws LedgerError.Deleted if it is tombstoned (reported first when it is also archived).
     * @throws LedgerError.Archived if it is archived.
     */
    fun <T : LedgerEntity<*, *>> requireLive(
        entity: T?,
        what: String,
    ): T {
        val found = entity ?: throw LedgerError.NotFound(what)
        if (found.meta.isActive) return found
        throw if (found.meta.isDeleted) LedgerError.Deleted(what) else LedgerError.Archived(what)
    }

    /**
     * Returns [entity] if it exists and is not deleted; **archived is fine**. For a reference that
     * only has to still exist, such as what a deleted transaction points at when it is restored
     * (an archived account keeps its history), where [requireLive] would also refuse archived.
     *
     * @throws LedgerError.NotFound if [entity] is null.
     * @throws LedgerError.Deleted if it is tombstoned.
     */
    fun <T : LedgerEntity<*, *>> requireNotDeleted(
        entity: T?,
        what: String,
    ): T {
        val found = entity ?: throw LedgerError.NotFound(what)
        if (found.meta.isDeleted) throw LedgerError.Deleted(what)
        return found
    }
}
