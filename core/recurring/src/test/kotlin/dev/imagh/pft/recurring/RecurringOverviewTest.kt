package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

private fun RecurringFixture.overview() =
    RecurringOverview(kit.store, RecurringStores(ruleRepository, occurrenceRepository), templateCheck)

/** A monthly rule from [start]; the name and mode are what a test is about. */
private suspend fun RecurringFixture.rule(
    name: String,
    start: LocalDate = day(2026, 11, 1),
    mode: RuleMode = RuleMode.CONFIRM,
    schedule: RecurrenceSchedule = monthly(start),
) = create(draft(name = name, mode = mode, schedule = schedule))

/** Stores a row for [rule]'s [date] straight in the store, as catch-up or the user would have left it. */
private suspend fun RecurringFixture.row(
    rule: RecurringRule,
    date: LocalDate,
    state: OccurrenceState = OccurrenceState.PENDING,
) = occurrenceRepository.insert(
    anOccurrence(
        id = RecurringIds.occurrence(rule.meta.id, date).value,
        ruleId = rule.meta.id.value,
        dueDate = date,
        state = state,
        transactionId = if (state == OccurrenceState.CREATED) "t-$date" else null,
    ),
)

/** The next due date of each active rule, in list order. */
private suspend fun RecurringFixture.nextDues() = overview().lists(TODAY).active.map { it.nextDue }

private fun due(
    rule: RecurringRule,
    date: LocalDate,
    overdue: Boolean = false,
    blocked: Boolean = false,
) = DueItem(rule, date, overdue, blocked)

private fun RecurringFixture.names(items: List<DueItem>) = items.map { it.rule.name to it.dueDate }

/** The lists, the Home reminder and the rule detail: read-only views over rules and occurrences (plan ED13). */
class RecurringOverviewTest :
    FunSpec({
        context("needs you") {
            test("lists waiting dates oldest first, then by name without case, then by rule id, with their flags") {
                val f = RecurringFixture.ready()
                val zed = f.rule("Zed")
                val bravo = f.rule("Bravo", mode = RuleMode.AUTO)
                val alpha = f.rule("alpha")
                val rentOlder = f.rule("Rent")
                val rentNewer = f.rule("Rent")
                val gym = f.rule("Gym")
                f.row(zed, day(2026, 10, 15))
                f.row(bravo, day(2026, 11, 1))
                f.row(alpha, day(2026, 11, 1))
                f.row(rentOlder, day(2026, 11, 1))
                f.row(rentNewer, day(2026, 11, 1))
                f.row(gym, TODAY)

                val needsYou = f.overview().lists(TODAY).needsYou

                needsYou shouldContainExactly
                    listOf(
                        due(zed, day(2026, 10, 15), overdue = true),
                        due(alpha, day(2026, 11, 1), overdue = true),
                        due(bravo, day(2026, 11, 1), overdue = true, blocked = true),
                        due(rentOlder, day(2026, 11, 1), overdue = true),
                        due(rentNewer, day(2026, 11, 1), overdue = true),
                        due(gym, TODAY),
                    )
            }

            test("a date due today is not overdue and the day after is") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                f.row(rule, TODAY)

                f
                    .overview()
                    .lists(TODAY)
                    .needsYou
                    .map { it.overdue } shouldBe listOf(false)
                f
                    .overview()
                    .lists(TODAY.plusDays(1))
                    .needsYou
                    .map { it.overdue } shouldBe listOf(true)
            }

            test("includes waiting dates of paused and cancelled rules, not settled dates or deleted rules") {
                val f = RecurringFixture.ready()
                val paused = f.rule("Paused")
                val cancelled = f.rule("Cancelled")
                val deleted = f.rule("Deleted")
                val settled = f.rule("Settled")
                f.row(paused, day(2026, 11, 1))
                f.row(cancelled, day(2026, 11, 1))
                f.row(deleted, day(2026, 11, 1))
                f.row(settled, day(2026, 11, 1), OccurrenceState.SKIPPED)
                f.row(settled, day(2026, 12, 1), OccurrenceState.CREATED)
                f.withStatus(paused, RuleStatus.PAUSED, day(2026, 11, 20))
                f.withStatus(cancelled, RuleStatus.CANCELLED, day(2026, 11, 20))
                f.service.delete(deleted.meta.id)

                f.names(f.overview().lists(TODAY).needsYou) shouldContainExactly
                    listOf("Cancelled" to day(2026, 11, 1), "Paused" to day(2026, 11, 1))
            }
        }

        context("active and inactive rules") {
            test("active rules are ordered by next due date, then name, then id, with the ended ones last") {
                val f = RecurringFixture.ready()
                val gym = f.rule("Gym", start = day(2026, 12, 1)) // next 1 Jan
                val rent = f.rule("Rent", start = day(2026, 11, 15)) // next 15 Dec
                val netflix = f.rule("Netflix", start = day(2026, 11, 9)) // next 9 Dec
                val alpha = f.rule("alpha", start = day(2026, 11, 9)) // next 9 Dec, before Netflix by name
                val twinA = f.rule("Twin", start = day(2026, 11, 20)) // next 20 Dec
                val twinB = f.rule("Twin", start = day(2026, 11, 20))
                val ended = f.rule("Ended", schedule = monthlyEnding(endDate = day(2026, 11, 30)))
                val capped = f.rule("Capped", schedule = monthlyEnding(maxCount = 2))
                f.rule("Stopped").let { f.withStatus(it, RuleStatus.PAUSED, day(2026, 12, 2)) }

                val active = f.overview().lists(TODAY).active

                active.map { it.rule.meta.id } shouldContainExactly
                    listOf(alpha, netflix, rent, twinA, twinB, gym, capped, ended).map { it.meta.id }
                active.map { it.nextDue } shouldContainExactly
                    listOf(
                        day(2026, 12, 9),
                        day(2026, 12, 9),
                        day(2026, 12, 15),
                        day(2026, 12, 20),
                        day(2026, 12, 20),
                        day(2027, 1, 1),
                        null,
                        null,
                    )
            }

            test("inactive rules are the paused and cancelled ones by name without case, then id, with no next date") {
                val f = RecurringFixture.ready()
                val beta = f.rule("beta")
                val alpha = f.rule("Alpha")
                val twinA = f.rule("Twin")
                val twinB = f.rule("Twin")
                val live = f.rule("Live")
                f.withStatus(beta, RuleStatus.PAUSED, day(2026, 12, 2))
                f.withStatus(alpha, RuleStatus.CANCELLED, day(2026, 12, 2))
                f.withStatus(twinA, RuleStatus.CANCELLED, day(2026, 12, 2))
                f.withStatus(twinB, RuleStatus.PAUSED, day(2026, 12, 2))

                val lists = f.overview().lists(TODAY)

                lists.inactive.map { it.rule.meta.id } shouldContainExactly
                    listOf(alpha, beta, twinA, twinB).map { it.meta.id }
                lists.inactive.map { it.nextDue }.toSet() shouldBe setOf<LocalDate?>(null)
                lists.active.map { it.rule.meta.id } shouldContainExactly listOf(live.meta.id)
            }

            test("next due skips a date that was confirmed early") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                f.catchUp.catchUp(TODAY, KOLKATA)
                f.nextDues() shouldBe listOf(day(2027, 1, 1))

                f.catchUp.confirm(rule.meta.id, day(2027, 1, 1), ConfirmAdjust(), TODAY, KOLKATA)

                f.nextDues() shouldBe listOf(day(2027, 2, 1))
            }

            test("a deleted rule is on no list, and is back when restored") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                f.service.delete(rule.meta.id)

                f.overview().lists(TODAY) shouldBe RecurringLists(emptyList(), emptyList(), emptyList())

                f.service.restore(rule.meta.id)
                f
                    .overview()
                    .lists(TODAY)
                    .active
                    .map { it.rule.meta.id } shouldContainExactly listOf(rule.meta.id)
            }
        }

        context("upcoming") {
            test("a date seven days away is in, one eight days away is out, and today is in") {
                val f = RecurringFixture.ready()
                val today = f.rule("Today", start = day(2026, 11, 7))
                val day7 = f.rule("Day seven", start = day(2026, 11, 14))
                f.rule("Day eight", start = day(2026, 11, 15))

                val upcoming = f.overview().upcoming(TODAY, RecurringLimits.LOOKAHEAD_DAYS)

                upcoming shouldContainExactly listOf(due(today, day(2026, 12, 7)), due(day7, day(2026, 12, 14)))
            }

            test("a rule due twice in the window appears twice, soonest first, ties by name then id") {
                val f = RecurringFixture.ready()
                val weekly = f.rule("Weekly", schedule = weeklyFrom(day(2026, 11, 30)))
                val beta = f.rule("beta", start = day(2026, 11, 14))
                val alpha = f.rule("Alpha", start = day(2026, 11, 14))
                val twinA = f.rule("Twin", start = day(2026, 11, 10))
                val twinB = f.rule("Twin", start = day(2026, 11, 10))

                f.overview().upcoming(TODAY, 7) shouldContainExactly
                    listOf(
                        due(weekly, day(2026, 12, 7)),
                        due(twinA, day(2026, 12, 10)),
                        due(twinB, day(2026, 12, 10)),
                        due(alpha, day(2026, 12, 14)),
                        due(beta, day(2026, 12, 14)),
                        due(weekly, day(2026, 12, 14)),
                    )
            }

            test("leaves out dates that have a row, paused and cancelled rules and deleted rules") {
                val f = RecurringFixture.ready()
                val handled = f.rule("Handled", start = day(2026, 11, 8))
                val early = f.rule("Early", start = day(2026, 11, 9))
                val paused = f.rule("Paused", start = day(2026, 11, 10))
                val deleted = f.rule("Deleted", start = day(2026, 11, 11))
                val shown = f.rule("Shown", start = day(2026, 11, 12))
                f.row(handled, day(2026, 12, 8))
                f.row(early, day(2026, 12, 9), OccurrenceState.CREATED)
                f.withStatus(paused, RuleStatus.PAUSED, day(2026, 12, 2))
                f.service.delete(deleted.meta.id)

                f.overview().upcoming(TODAY, 7) shouldContainExactly listOf(due(shown, day(2026, 12, 12)))
            }

            test("zero days is today only, and a window below zero or above the limit is refused") {
                val f = RecurringFixture.ready()
                val today = f.rule("Today", start = day(2026, 11, 7))
                f.rule("Tomorrow", start = day(2026, 11, 8))

                f.overview().upcoming(TODAY, 0) shouldContainExactly listOf(due(today, day(2026, 12, 7)))
                shouldThrow<LedgerError.InvalidRange> { f.overview().upcoming(TODAY, -1) }
                shouldThrow<LedgerError.InvalidRange> {
                    f.overview().upcoming(TODAY, RecurringLimits.MAX_LOOKAHEAD_DAYS + 1)
                }
                // A year of two monthly rules: 7 Dec 2026 to 7 Dec 2027 and 8 Dec 2026 to 8 Dec 2027, 13 dates each.
                f.overview().upcoming(TODAY, RecurringLimits.MAX_LOOKAHEAD_DAYS) shouldHaveSize 26
            }
        }

        context("home") {
            test("shows at most three rows with the waiting ones first, and counts every row for See all") {
                val f = RecurringFixture.ready()
                val overdue = f.rule("Rent")
                val today = f.rule("Gym", start = day(2026, 11, 7))
                val soon = f.rule("Soon", start = day(2026, 11, 8))
                f.rule("Later", start = day(2026, 11, 9))
                f.rule("Far", start = day(2026, 11, 20)) // 20 Dec: outside the week
                f.row(today, TODAY)
                f.row(overdue, day(2026, 11, 1))

                val home = f.overview().home(TODAY)

                home.needsYou shouldContainExactly
                    listOf(due(overdue, day(2026, 11, 1), overdue = true), due(today, TODAY))
                home.upcoming shouldContainExactly listOf(due(soon, day(2026, 12, 8)))
                // 2 waiting + Soon (8 Dec) + Later (9 Dec); Gym's own 7 Dec has a row, Far is out of the week.
                home.total shouldBe 4
            }

            test("waiting rows fill the three and push the upcoming ones out, still counted") {
                val f = RecurringFixture.ready()
                val a = f.rule("A")
                val b = f.rule("B")
                val c = f.rule("C")
                val d = f.rule("D")
                f.rule("Soon", start = day(2026, 11, 8))
                listOf(d, c, b, a).forEachIndexed { i, rule -> f.row(rule, day(2026, 11, 1 + i)) }

                val home = f.overview().home(TODAY)

                home.needsYou.map { it.rule.name } shouldContainExactly listOf("D", "C", "B")
                home.upcoming.shouldBeEmpty()
                home.total shouldBe 5
            }

            test("with nothing waiting it is the first three upcoming dates") {
                val f = RecurringFixture.ready()
                (8..12).forEach { f.rule("Rule $it", start = day(2026, 11, it)) }

                val home = f.overview().home(TODAY)

                home.needsYou.shouldBeEmpty()
                home.upcoming.map { it.dueDate } shouldContainExactly
                    listOf(day(2026, 12, 8), day(2026, 12, 9), day(2026, 12, 10))
                home.total shouldBe 5
            }

            test("with no rules it is empty") {
                val f = RecurringFixture.ready()

                f.overview().home(TODAY) shouldBe HomeUpcoming(emptyList(), emptyList(), 0)
            }
        }

        context("detail") {
            test("returns the newest 24 occurrences of the rule, newest first, and none of another rule's") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent", schedule = dailyFrom(day(2026, 10, 1)))
                val other = f.rule("Other")
                // 30 dates, stored in a scrambled order.
                (0 until 30).map { (it * 7) % 30 }.forEach { f.row(rule, day(2026, 10, 1).plusDays(it.toLong())) }
                f.row(other, day(2026, 12, 1))

                val detail = f.overview().detail(rule.meta.id, TODAY)!!

                detail.rule shouldBe rule
                detail.recent shouldHaveSize RecurringLimits.DETAIL_DATES
                detail.recent.map { it.dueDate } shouldContainExactly
                    (6..29).reversed().map { day(2026, 10, 1).plusDays(it.toLong()) }
                detail.nextDue shouldBe TODAY // a daily rule: today has no row
            }

            test("reports the references that can no longer be used") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                val fine = f.create(f.draft(name = "Fine", accountId = f.other.meta.id.value))
                f.kit.accounts.archive(f.account.meta.id)

                f.overview().detail(rule.meta.id, TODAY)!!.problems shouldBe
                    setOf(TemplateProblem(TemplateRecord.ACCOUNT, f.account.meta.id.value, ProblemState.ARCHIVED))
                f
                    .overview()
                    .detail(fine.meta.id, TODAY)!!
                    .problems
                    .shouldBeEmpty()
            }

            test("a paused rule has no next date but keeps its occurrences") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                f.row(rule, day(2026, 11, 1))
                f.withStatus(rule, RuleStatus.PAUSED, day(2026, 11, 20))

                val detail = f.overview().detail(rule.meta.id, TODAY)!!

                detail.nextDue shouldBe null
                detail.recent.map { it.dueDate } shouldContainExactly listOf(day(2026, 11, 1))
            }

            test("an unknown or a deleted rule has no detail") {
                val f = RecurringFixture.ready()
                val rule = f.rule("Rent")
                f.service.delete(rule.meta.id)

                f.overview().detail(rule.meta.id, TODAY) shouldBe null
                f.overview().detail(RecurringRuleId("nope"), TODAY) shouldBe null
            }
        }

        test("no read writes a row or an audit entry, and none generates a date that catch-up has not") {
            val f = RecurringFixture.ready()
            val rule = f.rule("Rent", start = day(2026, 9, 1))
            f.row(rule, day(2026, 10, 1))
            f.withStatus(f.rule("Paused"), RuleStatus.PAUSED, day(2026, 10, 5))
            val rules = f.stored()
            val occurrences = f.storedOccurrences()
            val trail = f.trail.size

            f.overview().lists(TODAY)
            f.overview().upcoming(TODAY, 7)
            f.overview().home(TODAY)
            f.overview().detail(rule.meta.id, TODAY)

            f.stored() shouldBe rules
            f.storedOccurrences() shouldBe occurrences
            f.trail shouldHaveSize trail
        }
    })

private fun monthlyEnding(
    endDate: LocalDate? = null,
    maxCount: Int? = null,
) = RecurrenceSchedule(Frequency.MONTHLY, 1, day(2026, 10, 1), endDate, maxCount)

private fun weeklyFrom(start: LocalDate) = RecurrenceSchedule(Frequency.WEEKLY, 1, start, null, null)

private fun dailyFrom(start: LocalDate) = RecurrenceSchedule(Frequency.DAILY, 1, start, null, null)
