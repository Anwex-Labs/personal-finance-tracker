package dev.imagh.pft.recurring

/** Which of a rule's references a [TemplateProblem] is about. */
enum class TemplateRecord { ACCOUNT, DESTINATION, CATEGORY, TAG }

/** Why a referenced record cannot be used to generate a transaction. */
enum class ProblemState {
    /** There is no such record (stored data is inconsistent). */
    MISSING,

    /** The record is deleted (reported even if it is also archived). */
    DELETED,

    /** The record is archived: hidden from new use. */
    ARCHIVED,
}

/**
 * One reference of a rule that can no longer be used (plan ED11): the rule detail shows these as "Needs
 * attention", and a confirm or an automatic date for the rule is refused until they are fixed. Carries an id,
 * never a name: the screen looks the name up.
 *
 * @param record which reference of the rule it is.
 * @param recordId the id of the account, category or tag.
 * @param state why it is unusable.
 */
data class TemplateProblem(
    val record: TemplateRecord,
    val recordId: String,
    val state: ProblemState,
)
